package ru.domovoy.integrations.domonap

import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FamilyFacesTest {
    @TempDir
    lateinit var dir: File

    private var clock = 1_000L

    private fun file(name: String) = File(dir, name).apply { writeText(name) }

    private fun faces(check: suspend (File) -> PhotoCheck = { PhotoCheck.Ready(file("checked.jpg")) }) = FamilyFaces(FamilyAlbum(File(dir, "faces")) { clock++ }, check)

    private fun face(width: Float) = DetectedFace(0.9f, 0f, 0f, width, width, List(5) { 0f to 0f })

    @Test
    fun `a checked photo is stored for its person only after it is saved`() = runTest {
        val faces = faces()

        faces.review("Mum", file("capture.jpg"))
        assertEquals("Mum", faces.state.value.candidate?.name)
        assertTrue(faces.state.value.members.isEmpty())

        faces.save()

        val member = faces.state.value.members.single()
        assertEquals("Mum", member.name)
        assertEquals("checked.jpg", member.photos.single().readText())
        assertNull(faces.state.value.candidate)
        assertFalse(File(dir, "capture.jpg").exists())
        assertFalse(File(dir, "checked.jpg").exists())
    }

    @Test
    fun `a rejected photo gives the reason and stores nothing`() = runTest {
        val faces = faces { PhotoCheck.Rejected("Лицо не найдено") }

        faces.review("Mum", file("capture.jpg"))
        faces.save()

        assertEquals("Лицо не найдено", faces.state.value.message)
        assertTrue(faces.state.value.members.isEmpty())
        assertFalse(File(dir, "capture.jpg").exists())
    }

    @Test
    fun `a failed check is reported instead of checking forever`() = runTest {
        val faces = faces { throw IOException("broken") }

        faces.review("Mum", file("capture.jpg"))

        assertFalse(faces.state.value.checking)
        assertNotNull(faces.state.value.message)
        assertFalse(File(dir, "capture.jpg").exists())
    }

    @Test
    fun `a chosen photo is copied before it is checked`() = runTest {
        val faces = faces { capture -> PhotoCheck.Ready(file("checked.jpg").apply { writeText(capture.readText()) }) }

        faces.review("Mum", File(dir, "capture.jpg")) {
            assertTrue(faces.state.value.checking)
            it.writeText("chosen")
        }
        faces.save()

        assertEquals("chosen", faces.state.value.members.single().photos.single().readText())
        assertFalse(File(dir, "capture.jpg").exists())
    }

    @Test
    fun `a chosen photo that cannot be read is reported and leaves no copy`() = runTest {
        val faces = faces()

        faces.review("Mum", File(dir, "capture.jpg")) {
            it.writeText("half")
            throw IOException("gone")
        }

        assertFalse(faces.state.value.checking)
        assertNull(faces.state.value.candidate)
        assertNotNull(faces.state.value.message)
        assertFalse(File(dir, "capture.jpg").exists())
    }

    @Test
    fun `a discarded photo leaves no copy`() = runTest {
        val faces = faces()
        faces.review("Mum", file("capture.jpg"))

        faces.discard()

        assertNull(faces.state.value.candidate)
        assertFalse(File(dir, "checked.jpg").exists())
    }

    @Test
    fun `closing the section while a photo is checked leaves no copy`() = runTest {
        lateinit var review: Job
        val faces = faces {
            // The check itself cannot be interrupted, so it still finishes and writes its copy.
            review.cancel()
            PhotoCheck.Ready(file("checked.jpg"))
        }

        review = launch { faces.review("Mum", file("capture.jpg")) }
        review.join()

        assertNull(faces.state.value.candidate)
        assertFalse(faces.state.value.checking)
        assertFalse(File(dir, "checked.jpg").exists())
        assertFalse(File(dir, "capture.jpg").exists())
    }

    @Test
    fun `a person keeps several photos and disappears with the last one`() = runTest {
        val faces = faces()
        repeat(2) {
            faces.review("Mum", file("capture.jpg"))
            faces.save()
        }
        val (first, second) = faces.state.value.members.single().photos

        faces.delete(first)
        assertEquals(listOf(second), faces.state.value.members.single().photos)
        faces.delete(second)

        assertTrue(faces.state.value.members.isEmpty())
    }

    @Test
    fun `names that cannot be a folder are refused`() {
        assertEquals("Анна-Мария 2", familyName("  Анна-Мария 2 "))
        listOf("", "  ", "../models", "a/b", ".hidden", "x".repeat(31)).forEach { assertNull(familyName(it), it) }
    }

    @Test
    fun `a photo needs exactly one face that is large enough`() {
        assertNull(photoProblem(listOf(face(300f))))
        val problems = listOf(emptyList(), listOf(face(300f), face(200f)), listOf(face(60f))).map(::photoProblem)
        assertEquals(3, problems.filterNotNull().toSet().size)
    }
}
