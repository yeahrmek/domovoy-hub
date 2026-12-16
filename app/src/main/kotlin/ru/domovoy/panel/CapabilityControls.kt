package ru.domovoy.panel

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.domovoy.R
import ru.domovoy.core.ColorSetting
import ru.domovoy.core.Mode
import ru.domovoy.core.Toggle

private val CONTROL_CORNER = 18.dp
private val CONTROL_GAP = 12.dp
private val CONTROL_ICON = 26.dp
private val CONTROL_PADDING = 14.dp

/**
 * The one highlight for everything selected or on: chosen modes, lit switches, power, and the
 * filled part of a slider. A strong fill, because a pale tint vanishes from arm's length.
 */
@Composable
internal fun highlightContainer(): Color = MaterialTheme.colorScheme.primaryFixed

/** Glyphs and words on [highlightContainer]. */
@Composable
internal fun onHighlight(): Color = MaterialTheme.colorScheme.onPrimaryFixed

/** A vendor spelling made short and readable while leaving unknown future values intact. */
internal fun capabilityLabel(value: String): String = when (value) {
    "thermostat" -> "Режим"
    "fan_speed" -> "Вентилятор"
    "swing" -> "Направление воздуха"
    "fan_only" -> "Вентиляция"
    "heat" -> "Обогрев"
    "cool" -> "Охлаждение"
    "dry" -> "Осушение"
    "auto" -> "Авто"
    "low" -> "Низкая"
    "medium" -> "Средняя"
    "high" -> "Высокая"
    "quiet" -> "Тихо"
    "turbo" -> "Турбо"
    "stationary" -> "Неподвижно"
    "vertical" -> "По вертикали"
    "horizontal" -> "По горизонтали"
    "ionization" -> "Ионизация"
    "keep_warm" -> "Поддержание тепла"
    "backlight" -> "Подсветка"
    "indicator" -> "Индикатор"
    "sound" -> "Звук"
    "candle" -> "Свеча"
    "rest" -> "Отдых"
    "movie" -> "Кино"
    "sunrise" -> "Рассвет"
    "airflow" -> "Режим воздуха"
    "in_mode" -> "Приток"
    "out_mode" -> "Вытяжка"
    "auto_mode" -> "Рекуперация"
    "sleep_mode" -> "Сон"
    else -> value.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

@DrawableRes
internal fun capabilityGlyph(
    instance: String,
    value: String,
): Int = when (instance) {
    "fan_speed", "airflow" -> R.drawable.ic_mode_fan
    "swing" -> R.drawable.ic_mode_swing
    "thermostat" ->
        when (value) {
            "cool" -> R.drawable.ic_mode_cool
            "heat" -> R.drawable.ic_mode_heat
            "dry" -> R.drawable.ic_mode_dry
            "fan_only" -> R.drawable.ic_mode_fan
            else -> R.drawable.ic_mode_auto
        }
    else -> R.drawable.ic_mode_auto
}

@DrawableRes
internal fun toggleGlyph(instance: String): Int = when (instance) {
    "ionization" -> R.drawable.ic_ionization
    "keep_warm" -> R.drawable.ic_keep_warm
    "sleep_mode" -> R.drawable.ic_scene_rest
    "backlight", "indicator" -> R.drawable.ic_backlight
    "sound" -> R.drawable.ic_volume
    else -> R.drawable.ic_mode_auto
}

@DrawableRes
internal fun sceneGlyph(scene: String): Int = when (scene) {
    "candle" -> R.drawable.ic_scene_candle
    "rest" -> R.drawable.ic_scene_rest
    "movie" -> R.drawable.ic_scene_movie
    "sunrise" -> R.drawable.ic_scene_sunrise
    else -> R.drawable.ic_mode_auto
}

@Composable
internal fun ModeControls(
    modes: Map<String, Mode>,
    onSetMode: (String, String) -> Unit,
    enabled: Boolean = true,
    titles: Map<String, String> = emptyMap(),
) {
    val order = listOf("thermostat", "fan_speed", "swing", "airflow")
    modes.entries.sortedBy { order.indexOf(it.key).let { index -> if (index < 0) Int.MAX_VALUE else index } }
        .forEach { (instance, mode) ->
            ControlSection(titles[instance] ?: capabilityLabel(instance)) {
                FillingRow(Modifier.selectableGroup()) {
                    mode.available.forEach { value ->
                        CapabilityButton(
                            label = capabilityLabel(value),
                            glyph = capabilityGlyph(instance, value),
                            selected = mode.current == value,
                            enabled = enabled,
                            onClick = { onSetMode(instance, value) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
}

/** Humidifier intensity wraps on narrow cards instead of hiding the last advertised mode. */
@Composable
internal fun HumidifierModeControls(
    modes: Map<String, Mode>,
    onSetMode: (String, String) -> Unit,
    enabled: Boolean,
) {
    modes["fan_speed"]?.let { mode ->
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = "Интенсивность увлажнения" },
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            mode.available.forEach { value ->
                CapabilityButton(
                    label = capabilityLabel(value),
                    glyph = R.drawable.ic_mode_fan,
                    selected = mode.current == value,
                    enabled = enabled,
                    onClick = { onSetMode("fan_speed", value) },
                    showIcon = false,
                )
            }
        }
    }
}

@Composable
internal fun ToggleControls(
    toggles: Map<String, Toggle>,
    onSetToggle: (String, Boolean) -> Unit,
    enabled: Boolean = true,
) {
    if (toggles.isEmpty()) return
    ControlSection("Дополнительно") {
        FillingRow {
            toggles.forEach { (instance, toggle) ->
                CapabilityButton(
                    label = capabilityLabel(instance),
                    glyph = toggleGlyph(instance),
                    selected = toggle.isOn == true,
                    toggleState = when (toggle.isOn) {
                        true -> ToggleableState.On
                        false -> ToggleableState.Off
                        null -> ToggleableState.Indeterminate
                    },
                    enabled = enabled,
                    onClick = { onSetToggle(instance, toggle.isOn != true) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun FanSpeedControls(
    speeds: List<FanSpeed>,
    selected: List<FanSpeed>,
    enabled: Boolean,
    onSetSpeed: (FanSpeed) -> Unit,
    compact: Boolean = false,
) {
    if (speeds.isEmpty()) return
    val buttons: @Composable () -> Unit = {
        Row(modifier = Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = "Скорость вентилятора" }, horizontalArrangement = Arrangement.spacedBy(CONTROL_GAP)) {
            speeds.forEach { speed ->
                CapabilityButton(
                    label = capabilityLabel(speed.label),
                    glyph = R.drawable.ic_mode_fan,
                    selected = speed in selected,
                    enabled = enabled,
                    onClick = { onSetSpeed(speed) },
                    modifier = Modifier.weight(1f),
                    showIcon = !compact,
                )
            }
        }
    }
    if (compact) buttons() else ControlSection("Скорость", buttons)
}

@Composable
internal fun ColorControls(
    scenes: List<String>,
    onSetRgb: (Int) -> Unit,
    onSetScene: (String) -> Unit,
    enabled: Boolean = true,
    color: ColorSetting? = null,
) {
    ControlSection("Цвет") {
        Row(horizontalArrangement = Arrangement.spacedBy(CONTROL_GAP), verticalAlignment = Alignment.CenterVertically) {
            RgbSwatch("Красный", Color.Red, enabled = enabled, selected = color?.instance == "rgb" && color.value?.toInt() == 0xFF0000, onClick = { onSetRgb(255 shl 16) })
            RgbSwatch("Зелёный", Color.Green, enabled = enabled, selected = color?.instance == "rgb" && color.value?.toInt() == 0x00FF00, onClick = { onSetRgb(255 shl 8) })
            RgbSwatch("Синий", Color.Blue, enabled = enabled, selected = color?.instance == "rgb" && color.value?.toInt() == 0x0000FF, onClick = { onSetRgb(255) })
            RgbSwatch("Белый", Color.White, enabled = enabled, selected = color?.instance == "rgb" && color.value?.toInt() == 0xFFFFFF, onClick = { onSetRgb((255 shl 16) or (255 shl 8) or 255) })
        }
    }
    if (scenes.isNotEmpty()) {
        ControlSection("Сцены") {
            FillingRow(Modifier.selectableGroup()) {
                scenes.forEach { scene ->
                    CapabilityButton(
                        label = capabilityLabel(scene),
                        glyph = sceneGlyph(scene),
                        selected = color?.instance == "scene" && color.scene == scene,
                        enabled = enabled,
                        onClick = { onSetScene(scene) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** Buttons share the full width and wrap to a new line, instead of leaving the right side empty. */
@Composable
private fun FillingRow(
    modifier: Modifier = Modifier,
    content: @Composable FlowRowScope.() -> Unit,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(CONTROL_GAP),
        verticalArrangement = Arrangement.spacedBy(CONTROL_GAP),
        content = content,
    )
}

@Composable
private fun ControlSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(CONTROL_GAP)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        content()
    }
}

@Composable
private fun CapabilityButton(
    label: String,
    @DrawableRes glyph: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    toggleState: ToggleableState? = null,
    showIcon: Boolean = true,
) {
    val container = if (selected) highlightContainer() else MaterialTheme.colorScheme.surfaceContainerHighest
    val content = if (selected) onHighlight() else MaterialTheme.colorScheme.onSurfaceVariant
    val interaction = if (toggleState == null) {
        Modifier.selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
    } else {
        Modifier.triStateToggleable(state = toggleState, enabled = enabled, role = Role.Switch, onClick = onClick)
    }
    Column(
        modifier =
        modifier.heightIn(min = MIN_TOUCH).clip(RoundedCornerShape(CONTROL_CORNER))
            .background(container.copy(alpha = if (enabled) 1f else 0.45f))
            .then(interaction)
            .padding(horizontal = CONTROL_PADDING, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        if (showIcon) {
            Icon(
                painter = painterResource(glyph),
                contentDescription = null,
                tint = content.copy(alpha = if (enabled) 1f else 0.45f),
                modifier = Modifier.size(CONTROL_ICON),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = content,
            fontWeight = if (selected) FontWeight.SemiBold else null,
        )
    }
}

@Composable
private fun RgbSwatch(
    label: String,
    color: Color,
    enabled: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier =
        Modifier.size(MIN_TOUCH).alpha(if (enabled) 1f else 0.38f).clip(CircleShape).background(color)
            .border(if (selected) 4.dp else 2.dp, if (selected) highlightContainer() else MaterialTheme.colorScheme.outline, CircleShape)
            .semantics {
                contentDescription = label
                this.selected = selected
            }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = if (color == Color.White || color == Color.Green) Color.Black else Color.White,
                modifier = Modifier.size(CONTROL_ICON),
            )
        }
    }
}
