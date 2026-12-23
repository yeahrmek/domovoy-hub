package ru.domovoy.panel

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.domovoy.panelLightScheme
import ru.domovoy.panelTypography
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w753dp-h1204dp-port-340dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FaceCameraTest {
    @get:Rule
    val compose = createComposeRule()

    private val taps = mutableListOf<String>()

    private fun show(
        ready: Boolean = true,
        error: String? = null,
        canSwitch: Boolean = true,
    ) = compose.setContent {
        MaterialTheme(colorScheme = panelLightScheme, typography = panelTypography) {
            FaceCameraScreen(ready, error, canSwitch, { taps += "shoot" }, { taps += "switch" }, { taps += "close" }) {
                Box(Modifier.fillMaxSize().background(Color(0xFF7A8C99)))
            }
        }
    }

    @Test
    fun `the face frame comes with a hint and working buttons`() {
        show()
        compose.onNodeWithText("Поместите лицо в рамку").assertIsDisplayed()
        compose.onNodeWithText("Сделать фото").assertIsDisplayed().assertIsEnabled().performClick()
        compose.onNodeWithText("Другая камера").assertIsDisplayed().performClick()
        compose.onNodeWithText("Закрыть").assertIsDisplayed().performClick()
        assertEquals(listOf("shoot", "switch", "close"), taps)
        compose.onRoot().captureRoboImage("build/outputs/face-camera/portrait.png")
    }

    @Test
    @Config(qualifiers = "w1204dp-h753dp-land-340dpi")
    fun `the frame, hint and buttons fit a tablet lying on its side`() {
        show()
        compose.onNodeWithText("Поместите лицо в рамку").assertIsDisplayed()
        compose.onNodeWithText("Сделать фото").assertIsDisplayed()
        compose.onRoot().captureRoboImage("build/outputs/face-camera/landscape.png")
    }

    @Test
    fun `no photo can be taken before the camera shows a picture`() {
        show(ready = false)
        compose.onNodeWithText("Сделать фото").assertIsNotEnabled()
        compose.onNodeWithText("Закрыть").assertIsEnabled()
    }

    @Test
    fun `a camera failure replaces the hint and leaves a way out`() {
        show(ready = false, error = "Камера не отвечает.", canSwitch = false)
        compose.onNodeWithText("Камера не отвечает.").assertIsDisplayed()
        compose.onNodeWithText("Поместите лицо в рамку").assertDoesNotExist()
        compose.onNodeWithText("Другая камера").assertDoesNotExist()
        compose.onNodeWithText("Закрыть").performClick()
        assertEquals(listOf("close"), taps)
    }
}
