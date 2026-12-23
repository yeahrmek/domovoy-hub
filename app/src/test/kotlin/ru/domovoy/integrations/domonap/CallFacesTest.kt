package ru.domovoy.integrations.domonap

import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CallFacesTest {
    private val start = Instant.parse("2026-12-17T18:00:00Z")

    private var shots = 0

    /** A different picture of the face each time, unless [embedding] says otherwise. */
    private fun face(
        name: String?,
        score: Float,
        widthPx: Int = 120,
        embedding: FloatArray = FloatArray(16).also { it[shots++] = 1f },
    ) = FrameFace(match = name?.let { FaceMatch(it, score) }, widthPx = widthPx, embedding = embedding)

    @Test
    fun `a family member matching in three frames is who the rule would open for`() {
        val call = CallFaces(start)
        repeat(3) { call.addFrame(listOf(face("Mum", 0.62f))) }

        val record = call.finish(start.plusSeconds(20), status = "ok")

        assertEquals("Mum", record.wouldOpenFor)
        assertEquals(3, record.framesAboveThreshold["Mum"])
        assertEquals(0.62f, record.bestScores["Mum"])
    }

    @Test
    fun `two matching frames are not enough`() {
        val call = CallFaces(start)
        repeat(2) { call.addFrame(listOf(face("Mum", 0.9f))) }
        call.addFrame(emptyList())

        assertNull(call.finish(start, status = "ok").wouldOpenFor)
    }

    @Test
    fun `a still picture shown in several frames counts once`() {
        val call = CallFaces(start)
        val still = floatArrayOf(1f, 0f)
        call.addFrame(listOf(face("Mum", 0.64f, embedding = still)))
        call.addFrame(listOf(face("Mum", 0.55f, embedding = floatArrayOf(0f, 1f))))
        // The same picture again, a little different after scaling.
        repeat(3) { call.addFrame(listOf(face("Mum", 0.63f, embedding = floatArrayOf(1f, 0.05f)))) }

        val record = call.finish(start, status = "ok")

        assertEquals(5, record.frames)
        assertEquals(2, record.framesAboveThreshold["Mum"])
        assertNull(record.wouldOpenFor)
    }

    @Test
    fun `frames follow each other quickly until the rule is met, then once a second`() {
        val call = CallFaces(start)
        assertEquals(0, call.pauseMs(sinceShotMs = 650))
        assertEquals(300, call.pauseMs(sinceShotMs = 100))

        repeat(2) { call.addFrame(listOf(face("Mum", 0.6f))) }
        assertEquals(0, call.pauseMs(sinceShotMs = 650))

        call.addFrame(listOf(face("Mum", 0.6f)))
        assertEquals(1_000, call.pauseMs(sinceShotMs = 650))
    }

    @Test
    fun `a second face makes the frames quick again`() {
        val call = CallFaces(start)
        repeat(3) { call.addFrame(listOf(face("Mum", 0.6f))) }
        call.addFrame(listOf(face("Mum", 0.6f), face(null, 0f)))

        assertEquals(0, call.pauseMs(sinceShotMs = 650))
    }

    @Test
    fun `a stranger who resembles a family member stays below the threshold`() {
        val call = CallFaces(start)
        repeat(10) { call.addFrame(listOf(face("Dad", 0.31f))) }

        val record = call.finish(start, status = "ok")

        assertNull(record.wouldOpenFor)
        assertEquals(0.31f, record.bestScores["Dad"])
        assertEquals(0, record.framesAboveThreshold["Dad"] ?: 0)
    }

    @Test
    fun `a second face at the door blocks the rule`() {
        val call = CallFaces(start)
        repeat(3) { call.addFrame(listOf(face("Mum", 0.7f))) }
        call.addFrame(listOf(face("Mum", 0.7f), face(null, 0f, widthPx = 60)))

        val record = call.finish(start, status = "ok")

        assertEquals(2, record.maxFacesInFrame)
        assertNull(record.wouldOpenFor)
    }

    @Test
    fun `the record says how much of the call actually showed a face`() {
        val call = CallFaces(start)
        call.addFrame(emptyList())
        call.addFrame(listOf(face(null, 0f, widthPx = 48)))
        call.addFrame(listOf(face(null, 0f, widthPx = 95)))
        call.addFailure("secure window")
        call.addFailure("secure window")

        val record = call.finish(start.plusSeconds(31), status = "gallery empty")

        assertEquals(3, record.frames)
        assertEquals(2, record.framesWithFace)
        assertEquals(95, record.largestFacePx)
        assertEquals(mapOf("secure window" to 2), record.captureFailures)
        assertEquals("2026-12-17T18:00:31Z", record.endedAt)
        assertEquals("gallery empty", record.status)
    }

    @Test
    fun `each call is appended to the log as one JSON line`(
        @TempDir dir: File,
    ) {
        val log = FaceLog(dir) { start }
        log.append(CallFaces(start).finish(start, status = "ok"))
        log.append(CallFaces(start).finish(start, status = "models missing"))

        val lines = File(dir, "calls.jsonl").readLines()

        assertEquals(2, lines.size)
        assertEquals("models missing", Json.decodeFromString<CallFaceRecord>(lines[1]).status)
    }

    @Test
    fun `each frame is logged with its timings, boxes and matches in the call's folder`(
        @TempDir dir: File,
    ) {
        val log = FaceLog(dir) { start }
        val face = DetectedFace(0.87654f, 10.4f, 20.6f, 130.2f, 160.9f, List(5) { 0f to 0f })
        log.appendFrame(
            start,
            frameRecord(frame = 4, atMs = 4_210, captureMs = 35, analysisMs = 980, faces = listOf(face to FaceMatch("Mum", 0.61234f))),
        )
        log.appendFrame(start, frameRecord(frame = 5, atMs = 6_400, captureMs = 0, analysisMs = 0, error = "screenshot error 3"))

        val lines = File(log.cropsDir(start), "frames.jsonl").readLines().map { Json.decodeFromString<FrameRecord>(it) }

        val logged = lines.first().faces.single()
        assertEquals(listOf(10, 21, 130, 161), listOf(logged.left, logged.top, logged.right, logged.bottom))
        assertEquals(0.877f, logged.detection)
        assertEquals("Mum", logged.name)
        assertEquals(0.612f, logged.score)
        assertEquals(980, lines.first().analysisMs)
        assertEquals("screenshot error 3", lines.last().error)
        assertTrue(lines.last().faces.isEmpty())
    }

    @Test
    fun `crops and log lines older than thirty days are deleted`(
        @TempDir dir: File,
    ) {
        val now = start
        val old = now.minus(Duration.ofDays(31))
        val log = FaceLog(dir) { now }
        val oldCrops = log.cropsDir(old).apply { mkdirs() }
        File(oldCrops, "0-0.jpg").writeText("x")
        val freshCrops = log.cropsDir(now.minus(Duration.ofDays(2))).apply { mkdirs() }
        log.append(CallFaces(old).finish(old, status = "old"))
        log.append(CallFaces(now).finish(now, status = "fresh"))

        log.purge()

        assertFalse(oldCrops.exists())
        assertTrue(freshCrops.exists())
        val statuses = File(dir, "calls.jsonl").readLines().map { Json.decodeFromString<CallFaceRecord>(it).status }
        assertEquals(listOf("fresh"), statuses)
    }

    @Test
    fun `recent calls come newest first with their pictures in the order they were taken`(
        @TempDir dir: File,
    ) {
        val log = FaceLog(dir) { start }
        val later = start.plusSeconds(3600)
        log.append(CallFaces(start).finish(start, status = "ok"))
        log.append(CallFaces(later).finish(later, status = "ok"))
        val pictures = log.cropsDir(later).apply { mkdirs() }
        listOf("frame-10.jpg", "frame-2.jpg", "2-0-Анна-Мария-0.61.jpg", "2-1-Папа--0.05.jpg", "10-0.jpg", "frames.jsonl")
            .forEach { File(pictures, it).writeText("x") }

        val calls = log.recent()

        assertEquals(listOf(later.toString(), start.toString()), calls.map { it.record.startedAt })
        assertEquals(
            listOf("frame-2.jpg", "2-0-Анна-Мария-0.61.jpg", "2-1-Папа--0.05.jpg", "frame-10.jpg", "10-0.jpg"),
            calls.first().pictures.map { it.file.name },
        )
        assertEquals(listOf(null, FaceMatch("Анна-Мария", 0.61f), FaceMatch("Папа", -0.05f), null, null), calls.first().pictures.map { it.match })
        assertEquals(listOf(false, true, true, false, true), calls.first().pictures.map { it.isFace })
        assertTrue(calls.last().pictures.isEmpty())
    }

    @Test
    fun `a half-written log line does not hide the other calls`(
        @TempDir dir: File,
    ) {
        val log = FaceLog(dir) { start }
        assertTrue(log.recent().isEmpty())
        log.append(CallFaces(start).finish(start, status = "ok"))
        File(dir, "calls.jsonl").appendText("{\"startedAt\":")

        assertEquals(1, log.recent().size)
    }
}
