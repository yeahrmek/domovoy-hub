package ru.domovoy.integrations.domonap

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Duration
import java.time.Instant

/** One face in one frame: its best family match (if any family is enrolled) and size on screen. */
data class FrameFace(
    val match: FaceMatch?,
    val widthPx: Int,
)

/**
 * The rule being measured, never acted on: a single face matching one family member at
 * [MATCH_THRESHOLD] or above in [MATCHING_FRAMES] frames. Tune from the log, not from benchmarks.
 */
const val MATCH_THRESHOLD = 0.5f
const val MATCHING_FRAMES = 3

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
    private val above = mutableMapOf<String, Int>()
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
        faces.mapNotNull { it.match }.maxByOrNull { it.score }?.takeIf { it.score >= MATCH_THRESHOLD }?.let {
            above[it.name] = (above[it.name] ?: 0) + 1
        }
    }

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
        framesAboveThreshold = above.toMap(),
        threshold = MATCH_THRESHOLD,
        // A second face (someone following in) blocks the rule.
        wouldOpenFor = above.filterValues { it >= MATCHING_FRAMES }.keys.singleOrNull()?.takeIf { maxFaces == 1 },
        captureFailures = failures.toMap(),
    )
}

private val RETENTION: Duration = Duration.ofDays(30)

/** calls.jsonl plus per-call face crops under crops/<epoch millis>/, both kept for 30 days. */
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
