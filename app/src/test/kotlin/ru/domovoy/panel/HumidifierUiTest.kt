package ru.domovoy.panel

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.domovoy.core.Bounds
import ru.domovoy.core.Device
import ru.domovoy.core.DeviceKind
import ru.domovoy.core.EventProperty
import ru.domovoy.core.FloatProperty
import ru.domovoy.core.Mode
import ru.domovoy.core.OnOff
import ru.domovoy.core.Range
import ru.domovoy.core.Reading
import ru.domovoy.core.Toggle
import ru.domovoy.panelDarkScheme
import ru.domovoy.panelLightScheme
import ru.domovoy.panelTypography
import java.io.File
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w753dp-h1204dp-port-340dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HumidifierUiTest {
    @get:Rule
    val compose = createComposeRule()
    private val reading = Reading.At(Flat.NOW)
    private val device = Device(
        "humidifier",
        "Увлажнитель",
        DeviceKind.Other,
        "Спальня",
        OnOff(false, reading),
        vendorType = "devices.types.humidifier",
        modes = mapOf("fan_speed" to Mode("medium", listOf("low", "medium", "high", "turbo"), reading)),
        properties = mapOf(
            "temperature" to FloatProperty(24.0, reading, "unit.temperature.celsius"),
            "humidity" to FloatProperty(30.0, reading, "unit.percent"),
        ),
    )

    @Test
    fun `compact humidifier toggles power and its details hold readings and intensity`() {
        val powerCommands = mutableListOf<String>()
        val modeCommands = mutableListOf<Triple<String, String, String>>()
        render(onToggle = { powerCommands += it }, onMode = { id, instance, value -> modeCommands += Triple(id, instance, value) })
        cardDescription("Питание: Увлажнитель, Спальня").assertIsOff()
            .performClick()
        assertEquals(listOf("humidifier"), powerCommands)
        // The compact card summarises both readings on one line and leaves intensity to details.
        cardTextNode("24 °C · 30%", useUnmergedTree = true).assertExists()
        cardTextNode("Средняя").assertDoesNotExist()
        cardTextNode("Турбо").assertDoesNotExist()
        capture("card-light")
        cardTextNode("Увлажнитель", useUnmergedTree = true).performTouchInput { click() }
        capture("details-light")
        compose.onNodeWithContentDescription("Температура").assertExists()
        compose.onNode(hasText("Средняя") and isSelected()).assertExists()
        compose.onNodeWithText("Турбо").performClick()
        assertEquals(Triple("humidifier", "fan_speed", "turbo"), modeCommands.last())
        compose.onNodeWithText("Низкая").performClick()
        assertEquals(Triple("humidifier", "fan_speed", "low"), modeCommands.last())
        compose.onNodeWithContentDescription("Питание: Увлажнитель, Спальня").performClick()
        assertEquals(listOf("humidifier", "humidifier"), powerCommands)
    }

    @Test
    @Config(qualifiers = "w375dp-h851dp-port-340dpi")
    fun `pending humidifier disables its card power and detail modes in dark theme with large text`() {
        render(dark = true, pending = true, fontScale = 1.5f)
        cardDescription("Питание: Увлажнитель, Спальня").assertIsNotEnabled()
        cardTextNode("Низкая").assertDoesNotExist()
        cardTextNode("24 °C · 30%", useUnmergedTree = true).assertExists()
        capture("collapsed-narrow-dark-large-text")
        cardTextNode("Увлажнитель", useUnmergedTree = true).performTouchInput { click() }
        compose.onNodeWithText("Низкая").assertIsNotEnabled()
        compose.onNodeWithText("Турбо").performScrollTo().assertIsNotEnabled()
        capture("pending-narrow-dark-large-text")
    }

    @Test
    fun `direct humidifier target and modes are controlled from details`() {
        val commands = mutableListOf<Pair<String, Double>>()
        val modes = mutableListOf<Triple<String, String, String>>()
        render(device = directDevice(), onHumidity = { id, target -> commands += id to target }, onMode = { id, instance, value -> modes += Triple(id, instance, value) })
        cardDescription("Целевая влажность").assertDoesNotExist()
        capture("target-collapsed-light")
        cardTextNode("Увлажнитель", useUnmergedTree = true).performTouchInput { click() }
        compose.onNodeWithContentDescription("Целевая влажность").performSemanticsAction(SemanticsActions.SetProgress) { it(55f) }
        assertEquals(listOf("humidifier" to 55.0), commands)
        compose.onNode(hasText("Авто") and isSelected()).assertExists()
        compose.onNodeWithText("Низкая").performClick()
        compose.onNodeWithText("Авто").performClick()
        assertEquals(Triple("humidifier", "fan_speed", "auto"), modes.last())
        capture("target-details-light")
    }

    @Test
    fun `details lead with an icon-only power action and switch indicator and sound without repeating controls`() {
        val power = mutableListOf<String>()
        val switches = mutableListOf<Triple<String, String, Boolean>>()
        val local = directDevice().copy(
            toggles = mapOf("indicator" to Toggle(true, reading), "sound" to Toggle(false, reading)),
            events = mapOf("fault" to EventProperty("ok", reading)),
        )
        render(device = local, onToggle = { power += it }, onSwitch = { id, instance, on -> switches += Triple(id, instance, on) })
        cardTextNode("Увлажнитель", useUnmergedTree = true).performTouchInput { click() }
        compose.onNodeWithText("Включить").assertDoesNotExist()
        compose.onNode(hasContentDescription("Питание: Увлажнитель, Спальня") and !roomCard).assertIsOff().performClick()
        assertEquals(listOf("humidifier"), power)
        compose.onNodeWithText("Интенсивность").assertExists()
        compose.onNodeWithText("Вентилятор").assertDoesNotExist()
        compose.onAllNodes(hasText("Целевая влажность") and !roomCard).assertCountEquals(1)
        compose.onNodeWithText("Состояние").assertExists()
        compose.onNodeWithText("В порядке").assertExists()
        compose.onNode(hasText("Индикатор") and !roomCard).assertIsOn().performClick()
        compose.onNode(hasText("Звук") and !roomCard).assertIsOff().performClick()
        assertEquals(listOf(Triple("humidifier", "indicator", false), Triple("humidifier", "sound", true)), switches)
        capture("switches-details-light")
    }

    @Test
    fun `details list recent setting changes below the controls`() {
        val local = directDevice().copy(toggles = mapOf("indicator" to Toggle(false, reading), "sound" to Toggle(false, reading)))
        val read = Flat.NOW.toEpochMilli()
        val log = HumidifierSettingsLog(
            read - 86_400_000,
            read,
            3_600,
            emptyMap(),
            listOf(SettingsLogEntry(read, read - 300_000, listOf(SettingChange("sound", "true", "false")), restarted = true, fromPanel = false)),
        )
        render(
            discovered = DiscoveredPanelState(
                tiles = listOf(local),
                localIds = setOf(local.id),
                localPolledAt = mapOf(local.id to Flat.NOW),
                settingsLogs = mapOf(local.id to log),
            ),
        )
        cardTextNode("Увлажнитель", useUnmergedTree = true).performTouchInput { click() }
        compose.onNodeWithText("Изменения настроек").performScrollTo().assertExists()
        compose.onNodeWithText("Звук: вкл → выкл").assertExists()
        compose.onNodeWithText("После перезапуска", substring = true).assertExists()
        compose.onNodeWithText("Журнал ведётся с", substring = true).assertExists()
        capture("settings-history-light")
    }

    @Test
    fun `an empty tank is said on the card and in details without a stale-update warning`() {
        val local = directDevice().copy(events = mapOf("fault" to EventProperty("water_shortage", reading)))
        render(
            discovered = DiscoveredPanelState(tiles = listOf(local), localIds = setOf(local.id), localPolledAt = mapOf(local.id to Flat.NOW)),
        )
        cardTextNode("Нет воды", useUnmergedTree = true).assertExists()
        capture("empty-tank-card-light")
        cardTextNode("Увлажнитель", useUnmergedTree = true).performTouchInput { click() }
        compose.onNode(hasText("Нет воды") and !roomCard).assertExists()
        compose.onNode(hasText("Нет обновления", substring = true)).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w375dp-h851dp-port-340dpi")
    fun `pending direct target and modes are disabled in dark theme with large text`() {
        render(device = directDevice(), dark = true, pending = true, fontScale = 1.5f)
        capture("target-collapsed-narrow-dark-large-text")
        cardTextNode("Увлажнитель", useUnmergedTree = true).performTouchInput { click() }
        compose.onNodeWithContentDescription("Целевая влажность").assertIsNotEnabled()
        compose.onNodeWithText("Авто").performScrollTo().assertIsNotEnabled()
        capture("target-pending-narrow-dark-large-text")
    }

    @Test
    fun `fresh direct humidifier ignores Yandex failure on card and in details`() {
        val local = directDevice()
        render(
            discovered = DiscoveredPanelState(
                tiles = listOf(local),
                error = "Яндекс недоступен",
                localIds = setOf(local.id),
                localPolledAt = mapOf(local.id to Flat.NOW),
            ),
        )
        cardDescription("Настроить: Увлажнитель, Спальня")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, ""))
        cardTextNode("Увлажнитель", useUnmergedTree = true).performTouchInput { click() }
        compose.onNodeWithText("Нет обновления: Яндекс недоступен").assertDoesNotExist()
        compose.onNodeWithContentDescription("Целевая влажность").assertExists()
    }

    @Test
    fun `direct read failure is retained on the humidifier card and in details`() {
        val local = directDevice()
        render(
            discovered = DiscoveredPanelState(
                tiles = listOf(local),
                localIds = setOf(local.id),
                localPolledAt = mapOf(local.id to Flat.NOW),
                readErrors = mapOf(local.id to "Увлажнитель не ответил"),
            ),
        )
        cardDescription("Настроить: Увлажнитель, Спальня")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Увлажнитель не ответил"))
        cardTextNode("Увлажнитель", useUnmergedTree = true).performTouchInput { click() }
        compose.onNodeWithText("Нет обновления: Увлажнитель не ответил").assertExists()
    }

    @Test
    @Config(qualifiers = "w1204dp-h753dp-land-340dpi")
    fun `unknown climate readings stay unknown and unsupported controls are absent`() {
        render(device = device.copy(properties = emptyMap(), modes = emptyMap(), onOff = null))
        // Both readings are unknown, so the compact card prints a single dash rather than a value.
        cardTextNode("—", useUnmergedTree = true).assertExists()
        cardDescription("Питание: Увлажнитель, Спальня").assertDoesNotExist()
        cardTextNode("Низкая").assertDoesNotExist()
        cardDescription("Показать уровни: Увлажнитель, Спальня").assertDoesNotExist()
        cardDescription("Целевая влажность").assertDoesNotExist()
        capture("unknown-landscape")
    }

    private val roomCard = hasAnyAncestor(hasTestTag("section:Спальня"))
    private fun directDevice() = device.copy(
        modes = mapOf("fan_speed" to Mode("auto", listOf("low", "medium", "high", "auto"), reading)),
        ranges = mapOf("humidity" to Range(45.0, Bounds(40.0, 80.0, 1.0), "unit.percent", reading)),
    )
    private fun cardDescription(label: String) = compose.onNode(hasContentDescription(label) and roomCard)
    private fun cardTextNode(text: String, useUnmergedTree: Boolean = false) = compose.onNode(hasText(text) and roomCard, useUnmergedTree)

    private fun render(
        dark: Boolean = false,
        pending: Boolean = false,
        fontScale: Float = 1f,
        device: Device = this.device,
        onToggle: (String) -> Unit = {},
        onMode: (String, String, String) -> Unit = { _, _, _ -> },
        onHumidity: (String, Double) -> Unit = { _, _ -> },
        onSwitch: (String, String, Boolean) -> Unit = { _, _, _ -> },
        discovered: DiscoveredPanelState? = null,
    ) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MaterialTheme(colorScheme = if (dark) panelDarkScheme else panelLightScheme, typography = panelTypography) {
                    Surface {
                        PanelRooms(
                            cardPreferences = CardPreferences(favourites = emptyList()),
                            acs = AcPanelState(), curtains = CurtainPanelState(), strips = LightStripPanelState(),
                            recuperators = RecuperatorPanelState(), bulbs = BulbPanelState(), launchers = emptyList(),
                            discovered = discovered ?: DiscoveredPanelState(tiles = listOf(device), lastPolledAt = Flat.NOW, pending = if (pending) setOf(device.id) else emptySet()),
                            now = Flat.NOW, yandexInterval = 1.minutes, tuyaInterval = 6.minutes,
                            onToggleDiscovered = onToggle,
                            onSetDiscoveredMode = onMode,
                            onSetDiscoveredHumidity = onHumidity,
                            onSetDiscoveredToggle = onSwitch,
                        )
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun capture(name: String) {
        compose.onRoot().captureRoboImage(File("build/outputs/humidifier/$name.png"), roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record))
    }
}
