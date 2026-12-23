package ru.domovoy.panel

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.domovoy.integrations.domonap.CallFaceRecord
import ru.domovoy.integrations.domonap.CallPicture
import ru.domovoy.integrations.domonap.FaceMatch
import ru.domovoy.integrations.domonap.LoggedCall
import ru.domovoy.panelLightScheme
import ru.domovoy.panelTypography
import java.io.File
import java.time.ZoneId
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w753dp-h1204dp-port-340dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RecentCallsDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    private var closed = 0

    private fun picture(
        name: String,
        width: Int,
        height: Int,
    ): File = folder.newFile(name).also { file ->
        val image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    private fun record(
        startedAt: String = "2026-01-15T10:00:12.4Z",
        endedAt: String = "2026-01-15T10:00:16.8Z",
        status: String = "ok",
        frames: Int = 2,
        framesWithFace: Int = 0,
        maxFaces: Int = minOf(framesWithFace, 1),
        scores: Map<String, Float> = emptyMap(),
        above: Map<String, Int> = emptyMap(),
        wouldOpenFor: String? = null,
        failures: Map<String, Int> = emptyMap(),
    ) = CallFaceRecord(startedAt, endedAt, status, frames, framesWithFace, maxFaces, 0, scores, above, 0.5f, wouldOpenFor, failures)

    private fun show(calls: Result<List<LoggedCall>>?) = compose.setContent {
        MaterialTheme(colorScheme = panelLightScheme, typography = panelTypography) {
            RecentCallsDialog(calls, ZoneId.of("+03:00"), { closed++ })
        }
    }

    @Test
    fun `a call shows its local time, scores and pictures, and a picture opens larger`() {
        val frame = CallPicture(picture("frame-0.jpg", 800, 1280), frame = 0, isFace = false, match = null)
        val face = CallPicture(picture("0-0-Папа-0.62.jpg", 112, 112), frame = 0, isFace = true, match = FaceMatch("Папа", 0.62f))
        val recognised = record(frames = 9, framesWithFace = 5, scores = mapOf("Мама" to 0.11f, "Папа" to 0.62f), above = mapOf("Папа" to 3), wouldOpenFor = "Папа")
        show(Result.success(listOf(LoggedCall(recognised, listOf(frame, face)), LoggedCall(record(startedAt = "2026-01-14T09:30:33Z", endedAt = "2026-01-14T09:30:38Z"), emptyList()))))

        compose.onNodeWithText("15.01 13:00 · 4 с").assertIsDisplayed()
        compose.onNodeWithText("Узнан: Папа").assertIsDisplayed()
        compose.onNodeWithText("Кадров: 9, с лицом: 5").assertIsDisplayed()
        compose.onNodeWithText("Папа: 0.62, совпавших кадров: 3").assertIsDisplayed()
        compose.onNodeWithText("Мама: 0.11").assertIsDisplayed()
        compose.onNodeWithText("14.01 12:30 · 5 с").assertIsDisplayed()
        compose.onNodeWithText("Лица не видно").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/recent-calls/list.png")

        compose.onNodeWithContentDescription("Кадр 1").performClick()
        compose.onNodeWithText("15.01 13:00, кадр 1").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/recent-calls/picture.png")
        compose.onNodeWithText("К списку").performClick()
        compose.onNodeWithText("15.01 13:00 · 4 с").assertIsDisplayed()
        compose.onNodeWithText("Закрыть").performClick()
        assertEquals(1, closed)
    }

    @Test
    fun `each reason for not recognising anyone is stated`() {
        fun verdict(record: CallFaceRecord) = callVerdict(record)
        assertEquals("Не узнан", verdict(record(framesWithFace = 2, scores = mapOf("Папа" to 0.3f))))
        assertEquals("В кадре было несколько лиц", verdict(record(framesWithFace = 2, maxFaces = 2)))
        assertEquals("Лица не видно", verdict(record()))
        assertEquals("Кадров нет", verdict(record(frames = 0)))
        assertEquals("Нет фото семьи для сравнения", verdict(record(status = "gallery empty", framesWithFace = 1)))
        assertEquals("На планшете нет моделей распознавания лиц", verdict(record(status = "models missing", frames = 0)))
        assertEquals("Модели распознавания не загрузились", verdict(record(status = "models failed: OrtException", frames = 0)))
    }

    @Test
    fun `failed screenshots are counted`() {
        show(Result.success(listOf(LoggedCall(record(failures = mapOf("screenshot error 3" to 2, "analysis: X" to 1)), emptyList()))))
        compose.onNodeWithText("Ошибок: 3").assertIsDisplayed()
    }

    @Test
    fun `an empty log says so`() {
        show(Result.success(emptyList()))
        compose.onNodeWithText("За последние 30 дней звонков в журнале нет.").assertIsDisplayed()
    }

    @Test
    fun `an unreadable log says so`() {
        show(Result.failure(java.io.IOException()))
        compose.onNodeWithText("Не удалось прочитать журнал звонков.").assertIsDisplayed()
    }
}
