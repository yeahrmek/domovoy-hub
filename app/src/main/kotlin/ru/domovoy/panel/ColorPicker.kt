package ru.domovoy.panel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** The hue rail: red through the spectrum and back to red. */
private val HUES = (0..6).map { Color.hsv(it * 60f, 1f, 1f) }

/**
 * Hue in degrees and saturation in percent of a packed 0xRRGGBB colour. Its value is dropped:
 * brightness is the lamp's own `range/brightness`, so the picker always writes full value.
 */
internal fun hueSaturation(rgb: Int): Pair<Float, Float> {
    val r = (rgb shr 16 and 0xFF) / 255f
    val g = (rgb shr 8 and 0xFF) / 255f
    val b = (rgb and 0xFF) / 255f
    val max = maxOf(r, g, b)
    val delta = max - minOf(r, g, b)
    val hue = when {
        delta == 0f -> 0f
        max == r -> 60f * ((g - b) / delta).mod(6f)
        max == g -> 60f * ((b - r) / delta + 2f)
        else -> 60f * ((r - g) / delta + 4f)
    }
    return hue to if (max == 0f) 0f else delta / max * 100f
}

/** A full-value colour packed as Yandex's `color_setting/rgb` integer. */
internal fun packedRgb(hue: Float, saturation: Float): Int = Color.hsv(hue.coerceIn(0f, 360f), (saturation / 100f).coerceIn(0f, 1f), 1f).toArgb() and 0xFFFFFF

/**
 * Hue and saturation sliders for an RGB lamp. Each finished gesture sends one packed colour; like
 * the level control, the draft is replaced by the next reported colour once no gesture is running.
 */
@Composable
internal fun HueSaturationPicker(
    /** The reported packed colour, or null while the lamp shows a scene or reports nothing. */
    reported: Int?,
    onSetRgb: (Int) -> Unit,
    enabled: Boolean,
) {
    val (reportedHue, reportedSaturation) = reported?.let(::hueSaturation) ?: (0f to 100f)
    var hue by remember { mutableFloatStateOf(reportedHue) }
    var saturation by remember { mutableFloatStateOf(reportedSaturation) }
    var lastReported by remember { mutableStateOf(reported) }
    var dragging by remember { mutableStateOf(false) }
    var wasEnabled by remember { mutableStateOf(enabled) }
    SideEffect {
        if (!dragging && (reported != lastReported || (!wasEnabled && enabled))) {
            hue = reportedHue
            saturation = reportedSaturation
            lastReported = reported
        }
        wasEnabled = enabled
    }
    val send = {
        dragging = false
        onSetRgb(packedRgb(hue, saturation))
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PickerSlider("Оттенок", hue, 0f..360f, "${hue.roundToInt()}°", Brush.horizontalGradient(HUES), enabled, {
            dragging = true
            hue = it.roundToInt().toFloat()
        }, send)
        PickerSlider("Насыщенность", saturation, 0f..100f, "${saturation.roundToInt()}%", Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue, 1f, 1f))), enabled, {
            dragging = true
            saturation = it.roundToInt().toFloat()
        }, send)
    }
}

@Composable
private fun PickerSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    rail: Brush,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(valueText, style = MaterialTheme.typography.labelLarge)
        }
        SlimSlider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = range,
            modifier = Modifier.fillMaxWidth().semantics {
                contentDescription = label
                stateDescription = valueText
            },
            enabled = enabled,
            thumbShape = LevelThumbShape.Round,
            rail = rail,
        )
    }
}
