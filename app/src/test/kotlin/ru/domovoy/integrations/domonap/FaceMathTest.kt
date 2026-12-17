package ru.domovoy.integrations.domonap

import org.junit.jupiter.api.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FaceMathTest {
    private val mum = floatArrayOf(1f, 0f, 0f)
    private val dad = floatArrayOf(0f, 1f, 0f)

    @Test
    fun `a family member's face matches them rather than another member`() {
        val gallery = FamilyGallery(mapOf("Mum" to listOf(mum), "Dad" to listOf(dad)))

        val match = gallery.bestMatch(floatArrayOf(0.9f, 0.1f, 0f))

        assertEquals("Mum", match?.name)
        assertEquals(0.994f, match!!.score, 0.001f)
    }

    @Test
    fun `the closest of several reference photos decides the score`() {
        val gallery = FamilyGallery(mapOf("Mum" to listOf(dad, mum)))

        assertEquals(1f, gallery.bestMatch(mum)!!.score, 1e-6f)
    }

    @Test
    fun `scores do not depend on embedding length`() {
        val gallery = FamilyGallery(mapOf("Mum" to listOf(floatArrayOf(10f, 0f, 0f))))

        assertEquals(1f, gallery.bestMatch(floatArrayOf(0.1f, 0f, 0f))!!.score, 1e-6f)
    }

    @Test
    fun `an empty gallery matches nobody`() {
        assertNull(FamilyGallery(emptyMap()).bestMatch(mum))
    }

    @Test
    fun `gallery check reports the least similar pair of each person's photos`() {
        val gallery = FamilyGallery(
            mapOf(
                "Mum" to listOf(mum, floatArrayOf(1f, 1f, 0f), floatArrayOf(1f, 0f, 1f)),
                "Dad" to listOf(dad),
            ),
        )

        val check = gallery.selfCheck()

        assertEquals(0.5f, check.getValue("Mum")!!, 1e-6f)
        assertNull(check.getValue("Dad"))
    }

    @Test
    fun `landmarks of a rotated, scaled and shifted face map onto the ArcFace template`() {
        val angle = Math.toRadians(25.0)
        val landmarks = ARCFACE_TEMPLATE.map { (x, y) ->
            val rx = 2.5 * (x * cos(angle) - y * sin(angle)) + 300
            val ry = 2.5 * (x * sin(angle) + y * cos(angle)) + 120
            rx.toFloat() to ry.toFloat()
        }

        val transform = alignToTemplate(landmarks)

        landmarks.zip(ARCFACE_TEMPLATE).forEach { (point, target) ->
            val (x, y) = transform.apply(point)
            assertEquals(target.first, x, 1e-3f)
            assertEquals(target.second, y, 1e-3f)
        }
    }

    @Test
    fun `pixels become normalised RGB planes`() {
        val red = 0xFFFF0000.toInt()
        val grey = 0xFF808080.toInt()

        val chw = chwFloats(intArrayOf(red, grey), mean = 127.5f, std = 127.5f)

        // R plane, then G, then B; one value per pixel in each.
        val expected = floatArrayOf(1f, 0.0039f, -1f, 0.0039f, -1f, 0.0039f)
        expected.indices.forEach { assertEquals(expected[it], chw[it], 1e-3f) }
    }

    @Test
    fun `screenshots are letterboxed into the detector input without stretching`() {
        assertEquals(0.25f, letterboxScale(width = 1600, height = 2560, size = 640))
        assertEquals(0.4f, letterboxScale(width = 1600, height = 900, size = 640))
    }
}
