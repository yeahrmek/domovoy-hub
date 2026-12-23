package ru.domovoy.integrations.domonap

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

/** One face in one frame: its best family match (if any family is enrolled), size on screen and embedding. */
class FrameFace(
    val match: FaceMatch?,
    val widthPx: Int,
    val embedding: FloatArray,
)

/**
 * The rule being measured, never acted on: a single face matching one family member at
 * [MATCH_THRESHOLD] or above in [MATCHING_FRAMES] different pictures. Tune from the log, not from benchmarks.
 */
const val MATCH_THRESHOLD = 0.5f
const val MATCHING_FRAMES = 3

/**
 * At or above this a face is the same picture again, such as Domonap's still preview or frozen video.
 * On the logged calls the repeated preview scored 0.994 and more, different live frames 0.85 at most.
 */
private const val SAME_PICTURE = 0.97f

/** Android 13 refuses screenshots less than 333 ms apart. */
private const val MIN_SHOT_INTERVAL_MS = 400L
private const val CONFIDENT_PAUSE_MS = 1_000L

@Serializable
data class CallFaceRecord(
    val startedAt: String,
    val endedAt: String,
    val status: String,
    val frames: Int,
    val framesWithFace: Int,
    val maxFacesInFrame: Int,
    val largestFacePx: Int,
    val bestScores: Map<String, Float>,
    val framesAboveThreshold: Map<String, Int>,
    val threshold: Float,
    val wouldOpenFor: String?,
    val captureFailures: Map<String, Int>,
)

/** Accumulates what the recogniser saw during one call. */
class CallFaces(
    private val startedAt: Instant,
) {
    private var frames = 0
    private var framesWithFace = 0
    private var maxFaces = 0
    private var largestFace = 0
    private val bestScores = mutableMapOf<String, Float>()
    private val above = mutableMapOf<String, MutableList<FloatArray>>()
    private val failures = mutableMapOf<String, Int>()

    val frameCount: Int get() = frames

    fun addFrame(faces: List<FrameFace>) {
        frames++
        if (faces.isNotEmpty()) framesWithFace++
        maxFaces = maxOf(maxFaces, faces.size)
        faces.forEach { face ->
            largestFace = maxOf(largestFace, face.widthPx)
            val match = face.match ?: return@forEach
            bestScores[match.name] = maxOf(bestScores[match.name] ?: match.score, match.score)
        }
        // Counted per frame, from the best-scoring face, so one frame never counts twice.
        val (best, match) = faces.mapNotNull { face -> face.match?.let { face to it } }.maxByOrNull { it.second.score } ?: return
        if (match.score < MATCH_THRESHOLD) return
        val counted = above.getOrPut(match.name) { mutableListOf() }
        if (counted.none { similarity(it, best.embedding) >= SAME_PICTURE }) counted += best.embedding
    }

    /** A second face (someone following in) blocks the rule. */
    private fun wouldOpenFor(): String? = above.filterValues { it.size >= MATCHING_FRAMES }.keys.singleOrNull()?.takeIf { maxFaces == 1 }

    /** How long to wait for the next frame: hardly at all until the rule is met. */
    fun pauseMs(sinceShotMs: Long): Long = if (wouldOpenFor() != null) CONFIDENT_PAUSE_MS else (MIN_SHOT_INTERVAL_MS - sinceShotMs).coerceAtLeast(0)

    fun addFailure(reason: String) {
        failures[reason] = (failures[reason] ?: 0) + 1
    }

    fun finish(
        endedAt: Instant,
        status: String,
    ) = CallFaceRecord(
        startedAt = startedAt.toString(),
        endedAt = endedAt.toString(),
        status = status,
        frames = frames,
        framesWithFace = framesWithFace,
        maxFacesInFrame = maxFaces,
        largestFacePx = largestFace,
        bestScores = bestScores.toMap(),
        framesAboveThreshold = above.mapValues { it.value.size },
        threshold = MATCH_THRESHOLD,
        wouldOpenFor = wouldOpenFor(),
        captureFailures = failures.toMap(),
    )
}

/** One face in a logged frame; the box is in screenshot pixels, so it can be re-cropped later. */
@Serializable
data class FaceRecord(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val detection: Float,
    val name: String? = null,
    val score: Float? = null,
)

/** One screenshot attempt; [atMs] counts from the call start, [error] is set when nothing was analysed. */
@Serializable
data class FrameRecord(
    val frame: Int,
    val atMs: Long,
    val captureMs: Long,
    val analysisMs: Long,
    val faces: List<FaceRecord> = emptyList(),
    val error: String? = null,
)

fun frameRecord(
    frame: Int,
    atMs: Long,
    captureMs: Long,
    analysisMs: Long,
    faces: List<Pair<DetectedFace, FaceMatch?>> = emptyList(),
    error: String? = null,
) = FrameRecord(
    frame = frame,
    atMs = atMs,
    captureMs = captureMs,
    analysisMs = analysisMs,
    faces = faces.map { (face, match) ->
        FaceRecord(
            left = face.left.roundToInt(),
            top = face.top.roundToInt(),
            right = face.right.roundToInt(),
            bottom = face.bottom.roundToInt(),
            detection = rounded(face.score),
            name = match?.name,
            score = match?.score?.let(::rounded),
        )
    },
    error = error,
)

private fun rounded(score: Float) = (score * 1000).roundToInt() / 1000f

/** A saved picture of a call: a whole frame, or one [isFace] crop from it with its best family match. */
data class CallPicture(
    val file: File,
    val frame: Int,
    val isFace: Boolean,
    val match: FaceMatch?,
)

data class LoggedCall(
    val record: CallFaceRecord,
    val pictures: List<CallPicture>,
)

private val FRAME_FILE = Regex("""frame-(\d+)\.jpg""")
private val CROP_FILE = Regex("""(\d+)-\d+(?:-(.+?)-(-?\d+\.\d+))?\.jpg""")

private fun callPicture(file: File): CallPicture? {
    FRAME_FILE.matchEntire(file.name)?.let { return CallPicture(file, it.groupValues[1].toInt(), isFace = false, match = null) }
    val (frame, name, score) = CROP_FILE.matchEntire(file.name)?.destructured ?: return null
    return CallPicture(file, frame.toInt(), isFace = true, match = score.toFloatOrNull()?.let { FaceMatch(name, it) })
}

const val RETENTION_DAYS = 30L
private val RETENTION: Duration = Duration.ofDays(RETENTION_DAYS)

/**
 * calls.jsonl plus a folder per call under crops/<epoch millis>/ holding face crops, half-size
 * frames and frames.jsonl. Everything is kept for 30 days.
 */
class FaceLog(
    private val dir: File,
    private val now: () -> Instant,
) {
    private val calls = File(dir, "calls.jsonl")
    private val crops = File(dir, "crops")

    fun cropsDir(callStart: Instant) = File(crops, callStart.toEpochMilli().toString())

    @Synchronized
    fun append(record: CallFaceRecord) {
        dir.mkdirs()
        calls.appendText(Json.encodeToString(record) + "\n")
    }

    /** Appends to crops/<call start>/frames.jsonl, so frames expire together with their crops. */
    @Synchronized
    fun appendFrame(
        callStart: Instant,
        record: FrameRecord,
    ) {
        val callDir = cropsDir(callStart).apply { mkdirs() }
        File(callDir, "frames.jsonl").appendText(Json.encodeToString(record) + "\n")
    }

    /** Newest first. A line that is still being written is left out. */
    fun recent(): List<LoggedCall> {
        if (!calls.exists()) return emptyList()
        return calls.readLines().mapNotNull { line ->
            runCatching {
                val record = Json.decodeFromString<CallFaceRecord>(line)
                val pictures = cropsDir(Instant.parse(record.startedAt)).listFiles().orEmpty().mapNotNull(::callPicture)
                LoggedCall(record, pictures.sortedWith(compareBy({ it.frame }, { it.isFace }, { it.file.name })))
            }.getOrNull()
        }.asReversed()
    }

    @Synchronized
    fun purge() {
        val cutoff = now().minus(RETENTION)
        crops.listFiles()?.filter { it.name.toLongOrNull()?.let(Instant::ofEpochMilli)?.isBefore(cutoff) == true }?.forEach { it.deleteRecursively() }
        if (!calls.exists()) return
        val kept = calls.readLines().filter { line ->
            runCatching { !Instant.parse(Json.decodeFromString<CallFaceRecord>(line).startedAt).isBefore(cutoff) }.getOrDefault(false)
        }
        calls.writeText(kept.joinToString("") { it + "\n" })
    }
}
