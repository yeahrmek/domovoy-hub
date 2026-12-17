package ru.domovoy.integrations.domonap

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ScrfdTest {
    /** Empty SCRFD-10G outputs for a 640 input, keyed by (stride, values per anchor). */
    private fun outputs(): MutableMap<Pair<Int, Int>, FloatArray> = buildMap {
        for (stride in listOf(8, 16, 32)) {
            val anchors = (640 / stride) * (640 / stride) * 2
            for (width in listOf(1, 4, 10)) put(stride to width, FloatArray(anchors * width))
        }
    }.toMutableMap()

    /** Output order is not relied on, so shuffle; batched exports add a leading 1. */
    private fun Map<Pair<Int, Int>, FloatArray>.asTensors(batched: Boolean): List<Tensor> = entries.shuffled().map { (key, values) ->
        val width = key.second.toLong()
        val anchors = values.size / width
        Tensor(if (batched) longArrayOf(1, anchors, width) else longArrayOf(anchors, width), values)
    }

    /** Puts a face on anchor 0 of grid cell (gx, gy) at stride 8, with distances in stride units. */
    private fun MutableMap<Pair<Int, Int>, FloatArray>.face(
        gx: Int,
        gy: Int,
        score: Float,
        distances: FloatArray = floatArrayOf(1f, 1f, 2f, 2f),
    ) {
        val index = (gy * 80 + gx) * 2
        getValue(8 to 1)[index] = score
        distances.copyInto(getValue(8 to 4), index * 4)
        val keypoints = FloatArray(10) { if (it % 2 == 0) 0.5f else -0.5f }
        keypoints.copyInto(getValue(8 to 10), index * 10)
    }

    @Test
    fun `a confident anchor decodes to a box and landmarks in screenshot pixels`() {
        val raw = outputs()
        raw.face(gx = 10, gy = 5, score = 0.9f)

        val faces = decodeScrfd(raw.asTensors(batched = true), inputSize = 640, scale = 0.5f)

        assertEquals(1, faces.size)
        val face = faces.single()
        assertEquals(0.9f, face.score)
        // Centre (80, 40); left/top 1 stride, right/bottom 2 strides; then undo the 0.5 scale.
        assertEquals(listOf(144f, 64f, 192f, 112f), listOf(face.left, face.top, face.right, face.bottom))
        assertEquals(168f to 72f, face.landmarks.first())
        assertEquals(5, face.landmarks.size)
    }

    @Test
    fun `unbatched outputs decode the same way`() {
        val raw = outputs()
        raw.face(gx = 10, gy = 5, score = 0.9f)

        assertEquals(1, decodeScrfd(raw.asTensors(batched = false), inputSize = 640, scale = 1f).size)
    }

    @Test
    fun `anchors below the detection threshold are not faces`() {
        val raw = outputs()
        raw.face(gx = 10, gy = 5, score = 0.3f)

        assertTrue(decodeScrfd(raw.asTensors(batched = false), inputSize = 640, scale = 1f).isEmpty())
    }

    @Test
    fun `overlapping detections of one face collapse to the most confident`() {
        val raw = outputs()
        raw.face(gx = 10, gy = 5, score = 0.7f, distances = floatArrayOf(2f, 2f, 2f, 2f))
        raw.face(gx = 11, gy = 5, score = 0.95f, distances = floatArrayOf(2f, 2f, 2f, 2f))
        raw.face(gx = 60, gy = 60, score = 0.8f)

        val faces = decodeScrfd(raw.asTensors(batched = false), inputSize = 640, scale = 1f)

        assertEquals(listOf(0.95f, 0.8f), faces.map { it.score })
    }
}
