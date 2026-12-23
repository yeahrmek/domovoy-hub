package ru.domovoy.integrations.domonap

import kotlin.math.max
import kotlin.math.sqrt

data class FaceMatch(
    val name: String,
    val score: Float,
)

/** Family reference embeddings; scores are cosine similarity, so embedding length is irrelevant. */
class FamilyGallery(
    people: Map<String, List<FloatArray>>,
) {
    private val people = people.mapValues { (_, embeddings) -> embeddings.map(::normalized) }

    val isEmpty: Boolean get() = people.values.all { it.isEmpty() }

    fun bestMatch(embedding: FloatArray): FaceMatch? {
        val probe = normalized(embedding)
        return people
            .flatMap { (name, references) -> references.map { FaceMatch(name, dot(probe, it)) } }
            .maxByOrNull { it.score }
    }

    /** Least similar pair of each person's photos: a low value means a bad reference photo. Null with one photo. */
    fun selfCheck(): Map<String, Float?> = people.mapValues { (_, references) ->
        references.indices.flatMap { i -> (i + 1 until references.size).map { j -> dot(references[i], references[j]) } }.minOrNull()
    }
}

private fun dot(
    a: FloatArray,
    b: FloatArray,
): Float = a.indices.sumOf { (a[it] * b[it]).toDouble() }.toFloat()

/** Cosine similarity of two embeddings. */
fun similarity(
    a: FloatArray,
    b: FloatArray,
): Float = dot(normalized(a), normalized(b))

private fun normalized(v: FloatArray): FloatArray {
    val norm = sqrt(dot(v, v))
    return if (norm == 0f) v else FloatArray(v.size) { v[it] / norm }
}

/** InsightFace's five-point template for 112x112 ArcFace input: eyes, nose, mouth corners. */
val ARCFACE_TEMPLATE: List<Pair<Float, Float>> = listOf(
    38.2946f to 51.6963f,
    73.5318f to 51.5014f,
    56.0252f to 71.7366f,
    41.5493f to 92.3655f,
    70.7299f to 92.2041f,
)

/** Rotation, uniform scale and shift: x' = a*x - b*y + tx, y' = b*x + a*y + ty. */
data class Similarity(
    val a: Float,
    val b: Float,
    val tx: Float,
    val ty: Float,
) {
    fun apply(point: Pair<Float, Float>): Pair<Float, Float> {
        val (x, y) = point
        return (a * x - b * y + tx) to (b * x + a * y + ty)
    }
}

/** Least-squares similarity from detected landmarks to the template, as InsightFace's norm_crop does. */
fun alignToTemplate(
    landmarks: List<Pair<Float, Float>>,
    template: List<Pair<Float, Float>> = ARCFACE_TEMPLATE,
): Similarity {
    val sx = landmarks.map { it.first }.average()
    val sy = landmarks.map { it.second }.average()
    val dx = template.map { it.first }.average()
    val dy = template.map { it.second }.average()
    var norm = 0.0
    var cosine = 0.0
    var sine = 0.0
    landmarks.zip(template).forEach { (source, target) ->
        val px = source.first - sx
        val py = source.second - sy
        val qx = target.first - dx
        val qy = target.second - dy
        norm += px * px + py * py
        cosine += px * qx + py * qy
        sine += px * qy - py * qx
    }
    val a = cosine / norm
    val b = sine / norm
    return Similarity(a.toFloat(), b.toFloat(), (dx - a * sx + b * sy).toFloat(), (dy - b * sx - a * sy).toFloat())
}

/** ARGB pixels to planar RGB floats, (value - mean) / std, the layout both ONNX models take. */
fun chwFloats(
    pixels: IntArray,
    mean: Float,
    std: Float,
): FloatArray {
    val plane = pixels.size
    val out = FloatArray(plane * 3)
    pixels.forEachIndexed { i, pixel ->
        out[i] = ((pixel shr 16 and 0xFF) - mean) / std
        out[plane + i] = ((pixel shr 8 and 0xFF) - mean) / std
        out[2 * plane + i] = ((pixel and 0xFF) - mean) / std
    }
    return out
}

/** Scale that fits the image into a size x size square, anchored top-left as InsightFace pads it. */
fun letterboxScale(
    width: Int,
    height: Int,
    size: Int,
): Float = size.toFloat() / max(width, height)
