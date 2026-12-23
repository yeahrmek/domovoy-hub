package ru.domovoy.panel

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.domovoy.integrations.domonap.FacePhoto
import ru.domovoy.integrations.domonap.FamilyFacesState
import ru.domovoy.integrations.domonap.FamilyMember
import ru.domovoy.panelLightScheme
import ru.domovoy.panelTypography
import java.io.File
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w753dp-h1204dp-port-340dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FamilyFacesDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    private val taken = mutableListOf<String>()
    private val picked = mutableListOf<String>()
    private val deleted = mutableListOf<File>()
    private val decisions = mutableListOf<String>()

    private fun photo(name: String): File = folder.newFile(name).also { file ->
        val image = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GRAY) }
        file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }

    private fun show(state: FamilyFacesState) = compose.setContent {
        MaterialTheme(colorScheme = panelLightScheme, typography = panelTypography) {
            FamilyFacesDialog(state, taken::add, picked::add, { decisions += "save" }, { decisions += "discard" }, deleted::add, { decisions += "close" })
        }
    }

    @Test
    fun `a new person needs a usable name before a photo is taken or chosen`() {
        show(FamilyFacesState())
        compose.onNodeWithText("Сфотографировать").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Выбрать фото").assertIsNotEnabled()
        compose.onNodeWithText("Имя").performTextInput("a/b")
        compose.onNodeWithText("Сфотографировать").assertIsNotEnabled()
        compose.onNodeWithText("a/b").performTextReplacement(" Мама ")
        compose.onNodeWithText("Сфотографировать").assertIsEnabled().performClick()
        assertEquals(listOf("Мама"), taken)
        compose.onNodeWithText("Выбрать фото").assertIsEnabled().performClick()
        assertEquals(listOf("Мама"), picked)
    }

    @Test
    fun `an enrolled person gets another photo and deletion takes two taps`() {
        val stored = photo("1.jpg")
        show(FamilyFacesState(members = listOf(FamilyMember("Мама", listOf(stored)))))
        compose.onNodeWithContentDescription("Сфотографировать: Мама").performScrollTo().performClick()
        assertEquals(listOf("Мама"), taken)
        compose.onNodeWithContentDescription("Выбрать фото: Мама").performScrollTo().performClick()
        assertEquals(listOf("Мама"), picked)

        compose.onNodeWithText("Удалить").performScrollTo().performClick()
        assertEquals(emptyList(), deleted)
        compose.onRoot().captureRoboImage("build/outputs/family-faces/members.png")
        compose.onNodeWithText("Точно удалить?").performClick()
        assertEquals(listOf(stored), deleted)
    }

    @Test
    fun `a checked photo is saved or discarded explicitly`() {
        show(FamilyFacesState(candidate = FacePhoto("Мама", photo("new.jpg"))))
        compose.onNodeWithText("Сохранить это фото для «Мама»?").assertIsDisplayed()
        compose.onNodeWithText("Не сохранять").performClick()
        compose.onNodeWithText("Сохранить").performClick()
        assertEquals(listOf("discard", "save"), decisions)
    }

    @Test
    fun `a rejected photo shows why`() {
        show(FamilyFacesState(message = "На фото несколько лиц."))
        compose.onNodeWithText("На фото несколько лиц.").assertIsDisplayed()
    }
}
