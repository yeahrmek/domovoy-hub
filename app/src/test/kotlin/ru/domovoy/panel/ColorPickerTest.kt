package ru.domovoy.panel

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.domovoy.core.ColorSetting
import ru.domovoy.core.Reading
import ru.domovoy.panelLightScheme
import ru.domovoy.panelTypography
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w753dp-h1204dp-port-340dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ColorPickerTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `any hue and saturation is sent as packed RGB at full value`() {
        val sent = mutableListOf<Int>()
        compose.setContent {
            MaterialTheme(colorScheme = panelLightScheme, typography = panelTypography) {
                ColorControls(emptyList(), { sent += it }, {}, color = rgb(0x00FF00))
            }
        }
        compose.onNodeWithContentDescription("Оттенок").performSemanticsAction(SemanticsActions.SetProgress) { it(30f) }
        compose.onNodeWithContentDescription("Насыщенность").performSemanticsAction(SemanticsActions.SetProgress) { it(50f) }
        compose.onNodeWithContentDescription("Оттенок").performSemanticsAction(SemanticsActions.SetProgress) { it(240f) }
        compose.onNodeWithContentDescription("Насыщенность").performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }

        compose.runOnIdle { assertEquals(listOf(0xFF8000, 0xFFBF80, 0x8080FF, 0xFFFFFF), sent) }
    }

    @Test
    fun `the picker follows the colour the lamp reports`() {
        val color = mutableStateOf(rgb(0x00FF00))
        compose.setContent {
            MaterialTheme(colorScheme = panelLightScheme, typography = panelTypography) {
                ColorControls(listOf("candle"), {}, {}, color = color.value)
            }
        }
        compose.onNodeWithContentDescription("Оттенок").assert(progress(120f)).assert(described("120°"))
        compose.onNodeWithContentDescription("Насыщенность").assert(progress(100f)).assert(described("100%"))

        compose.runOnIdle { color.value = rgb(0xFF8080) }
        compose.onNodeWithContentDescription("Оттенок").assert(progress(0f))
        compose.onNodeWithContentDescription("Насыщенность").assert(progress(50f))
    }

    @Test
    fun `the picker is disabled while a command is pending`() {
        compose.setContent {
            MaterialTheme(colorScheme = panelLightScheme, typography = panelTypography) {
                ColorControls(emptyList(), {}, {}, enabled = false, color = rgb(0xFF0000))
            }
        }
        compose.onNodeWithContentDescription("Оттенок").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Насыщенность").assertIsNotEnabled()
    }

    private fun rgb(value: Int) = ColorSetting("rgb", value.toDouble(), lastUpdated = Reading.At(Flat.NOW))

    private fun progress(value: Float) = SemanticsMatcher("progress $value") {
        val current = it.config[SemanticsProperties.ProgressBarRangeInfo].current
        kotlin.math.abs(current - value) < 0.5f
    }

    private fun described(value: String) = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, value)
}
