package ru.domovoy.integrations.domonap

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.FloatBuffer
import java.time.Instant

private const val DETECTOR_INPUT = 640
private const val FACE_SIZE = 112
private val PHOTO_EXTENSIONS = setOf("jpg", "jpeg", "png")

/**
 * InsightFace buffalo_l: SCRFD-10G detector and ArcFace R50 trained on WebFace600K. The weights are
 * licensed for non-commercial use only and are never committed; they are pushed to models/ on the
 * tablet. Loaded per call and closed after it, so the always-on panel does not hold them in memory.
 */
class FaceModels private constructor(
    private val env: OrtEnvironment,
    private val detector: OrtSession,
    private val recogniser: OrtSession,
) : AutoCloseable {
    companion object {
        const val DETECTOR_FILE = "det_10g.onnx"
        const val RECOGNISER_FILE = "w600k_r50.onnx"

        /** Null when either model file is missing. */
        fun load(dir: File): FaceModels? {
            val detector = File(dir, DETECTOR_FILE)
            val recogniser = File(dir, RECOGNISER_FILE)
            if (!detector.isFile || !recogniser.isFile) return null
            val env = OrtEnvironment.getEnvironment()
            // Two threads leave the CPU to Domonap's call video and audio.
            val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(2) }
            val detectorSession = env.createSession(detector.path, options)
            return runCatching { FaceModels(env, detectorSession, env.createSession(recogniser.path, options)) }
                .onFailure { detectorSession.close() }
                .getOrThrow()
        }
    }

    /** Faces in [image] pixels, most confident first. */
    fun detect(image: Bitmap): List<DetectedFace> {
        val scale = letterboxScale(image.width, image.height, DETECTOR_INPUT)
        val input = Bitmap.createBitmap(DETECTOR_INPUT, DETECTOR_INPUT, Bitmap.Config.ARGB_8888)
        Canvas(input).apply {
            drawColor(Color.BLACK)
            scale(scale, scale)
            drawBitmap(image, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val outputs = run(detector, input, std = 128f)
        input.recycle()
        return decodeScrfd(outputs, DETECTOR_INPUT, scale)
    }

    /** The 112x112 crop ArcFace expects: the face rotated and scaled onto the landmark template. */
    fun align(
        image: Bitmap,
        face: DetectedFace,
    ): Bitmap {
        val t = alignToTemplate(face.landmarks)
        val matrix = Matrix().apply { setValues(floatArrayOf(t.a, -t.b, t.tx, t.b, t.a, t.ty, 0f, 0f, 1f)) }
        val crop = Bitmap.createBitmap(FACE_SIZE, FACE_SIZE, Bitmap.Config.ARGB_8888)
        Canvas(crop).drawBitmap(image, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        return crop
    }

    fun embed(aligned: Bitmap): FloatArray = run(recogniser, aligned, std = 127.5f).single().values

    /** Embedding of a reference photo: an aligned 112x112 crop as is, otherwise its largest face. */
    fun embedPhoto(photo: Bitmap): FloatArray? {
        if (photo.width == FACE_SIZE && photo.height == FACE_SIZE) return embed(photo)
        val face = detect(photo).maxByOrNull { it.width } ?: return null
        val aligned = align(photo, face)
        return embed(aligned).also { aligned.recycle() }
    }

    private fun run(
        session: OrtSession,
        image: Bitmap,
        std: Float,
    ): List<Tensor> {
        val pixels = IntArray(image.width * image.height)
        image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
        val shape = longArrayOf(1, 3, image.height.toLong(), image.width.toLong())
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(chwFloats(pixels, mean = 127.5f, std = std)), shape).use { input ->
            session.run(mapOf(session.inputNames.single() to input)).use { result ->
                result.map { (_, value) ->
                    val tensor = value as OnnxTensor
                    val buffer = tensor.floatBuffer
                    Tensor(tensor.info.shape, FloatArray(buffer.remaining()).also { buffer.get(it) })
                }
            }
        }
    }

    override fun close() {
        detector.close()
        recogniser.close()
    }
}

@Serializable
data class GalleryReport(
    val loadedAt: String,
    val people: Map<String, PersonReport>,
)

@Serializable
data class PersonReport(
    val photos: Int,
    val usable: Int,
    /** Least similar pair of this person's photos; well below the match threshold means a bad photo. */
    val minSelfSimilarity: Float?,
)

/**
 * Embeds the JPEG and PNG photos in family/<name>/ and reports the result to gallery.json. Embeddings are cached
 * until the folder changes, so a new photo takes effect on the next call without a restart.
 */
class FamilyPhotos(
    private val dir: File,
) {
    private val family = File(dir, "family")
    private var cached: Pair<List<String>, FamilyGallery>? = null

    fun gallery(models: FaceModels): FamilyGallery {
        val photos = family.listFiles().orEmpty().filter { it.isDirectory }.associate { person ->
            person.name to person.listFiles().orEmpty().filter { it.extension.lowercase() in PHOTO_EXTENSIONS }.sortedBy { it.name }
        }
        val signature = photos.values.flatten().map { "${it.path}:${it.length()}:${it.lastModified()}" }.sorted()
        cached?.takeIf { it.first == signature }?.let { return it.second }

        val embeddings = photos.mapValues { (_, files) ->
            files.mapNotNull { file ->
                val bitmap = BitmapFactory.decodeFile(file.path) ?: return@mapNotNull null
                runCatching { models.embedPhoto(bitmap) }.getOrNull().also { bitmap.recycle() }
            }
        }
        val gallery = FamilyGallery(embeddings)
        val selfCheck = gallery.selfCheck()
        val report = GalleryReport(
            loadedAt = Instant.now().toString(),
            people = photos.mapValues { (name, files) -> PersonReport(files.size, embeddings.getValue(name).size, selfCheck[name]) },
        )
        runCatching { File(dir, "gallery.json").writeText(Json.encodeToString(report)) }
        cached = signature to gallery
        return gallery
    }
}
