package ru.domovoy.integrations.domonap

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** A model output: its shape and flat values. */
class Tensor(
    val shape: LongArray,
    val values: FloatArray,
)

data class DetectedFace(
    val score: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val landmarks: List<Pair<Float, Float>>,
) {
    val width: Float get() = right - left
}

private const val DETECTION_THRESHOLD = 0.5f
private const val NMS_THRESHOLD = 0.4f
private const val ANCHORS_PER_CELL = 2

/**
 * Decodes InsightFace SCRFD outputs (buffalo_l `det_10g.onnx`) into faces in source-image pixels,
 * best first. Each stride has score (n x 1), box distance (n x 4) and landmark (n x 10) outputs;
 * they are told apart by shape, not output order. [scale] is the letterbox scale of the input.
 */
fun decodeScrfd(
    outputs: List<Tensor>,
    inputSize: Int,
    scale: Float,
): List<DetectedFace> {
    fun output(
        anchors: Long,
        width: Long,
    ) = outputs.single { it.shape.takeLast(2) == listOf(anchors, width) }.values

    val faces = mutableListOf<DetectedFace>()
    outputs.filter { it.shape.last() == 1L }.forEach { scoresTensor ->
        val anchors = scoresTensor.shape.takeLast(2).first()
        val cells = sqrt((anchors / ANCHORS_PER_CELL).toDouble()).toInt()
        val stride = inputSize / cells
        val scores = scoresTensor.values
        val boxes = output(anchors, 4)
        val points = output(anchors, 10)
        for (i in 0 until anchors.toInt()) {
            if (scores[i] < DETECTION_THRESHOLD) continue
            val cell = i / ANCHORS_PER_CELL
            val cx = (cell % cells) * stride.toFloat()
            val cy = (cell / cells) * stride.toFloat()
            faces +=
                DetectedFace(
                    score = scores[i],
                    left = (cx - boxes[i * 4] * stride) / scale,
                    top = (cy - boxes[i * 4 + 1] * stride) / scale,
                    right = (cx + boxes[i * 4 + 2] * stride) / scale,
                    bottom = (cy + boxes[i * 4 + 3] * stride) / scale,
                    landmarks = List(5) { k -> (cx + points[i * 10 + 2 * k] * stride) / scale to (cy + points[i * 10 + 2 * k + 1] * stride) / scale },
                )
        }
    }
    return nonMaximumSuppression(faces.sortedByDescending { it.score })
}

private fun nonMaximumSuppression(sorted: List<DetectedFace>): List<DetectedFace> {
    val kept = mutableListOf<DetectedFace>()
    sorted.forEach { candidate -> if (kept.none { overlap(it, candidate) > NMS_THRESHOLD }) kept += candidate }
    return kept
}

private fun overlap(
    a: DetectedFace,
    b: DetectedFace,
): Float {
    val width = max(0f, min(a.right, b.right) - max(a.left, b.left))
    val height = max(0f, min(a.bottom, b.bottom) - max(a.top, b.top))
    val intersection = width * height
    val area = { f: DetectedFace -> (f.right - f.left) * (f.bottom - f.top) }
    return intersection / (area(a) + area(b) - intersection)
}
