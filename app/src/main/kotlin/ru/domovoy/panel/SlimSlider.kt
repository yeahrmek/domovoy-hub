package ru.domovoy.panel

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.domovoy.R
import ru.domovoy.core.Bounds

/** Retains a local draft while dragging; applies new readings when the gesture is over. */
@Composable
internal fun LevelControl(
    id: String,
    value: Double?,
    bounds: Bounds,
    onSetValue: (Double) -> Unit,
    modifier: Modifier = Modifier,
    stepButtons: Boolean = false,
    enabled: Boolean = true,
    label: String = "Уровень",
    unit: String = "%",
    thumbShape: LevelThumbShape = LevelThumbShape.Oval,
    showBounds: Boolean = true,
    prominentValue: Boolean = false,
    @DrawableRes labelIcon: Int? = null,
    showLabel: Boolean = true,
) {
    val reported = (value ?: bounds.min).toFloat()
    var dragged by remember(id, bounds) { mutableFloatStateOf(reported) }
    var lastReported by remember(id, bounds) { mutableFloatStateOf(reported) }
    var dragging by remember(id, bounds) { mutableStateOf(false) }
    var wasEnabled by remember(id, bounds) { mutableStateOf(enabled) }
    SideEffect {
        if (!dragging && (reported != lastReported || (!wasEnabled && enabled))) {
            dragged = reported
            lastReported = reported
        }
        wasEnabled = enabled
    }
    val slider: @Composable (Modifier) -> Unit = { sliderModifier ->
        SlimSlider(
            value = dragged,
            onValueChange = {
                dragging = true
                dragged = it
            },
            valueRange = bounds.min.toFloat()..bounds.max.toFloat(),
            onValueChangeFinished = {
                dragging = false
                onSetValue(dragged.toDouble())
            },
            modifier = sliderModifier.semantics { contentDescription = label },
            enabled = enabled,
            thumbShape = thumbShape,
        )
    }
    val step: (Int) -> Unit = { direction ->
        dragged = bounds.snap(dragged + direction * bounds.precision).toFloat()
        onSetValue(dragged.toDouble())
    }
    Column(modifier = modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (labelIcon != null) {
                    Icon(painterResource(labelIcon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp).align(Alignment.CenterVertically).testTag("level-label-icon"))
                } else if (showLabel) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.alignByBaseline())
                }
                val valueText = if (prominentValue && value == null && !dragging) {
                    "—"
                } else if (dragging || prominentValue) {
                    "${levelNumber(bounds.snap(dragged.toDouble()))}${if (prominentValue && unit == "%") "%" else " $unit"}"
                } else {
                    "${levelNumber(bounds.min)}–${levelNumber(bounds.max)} $unit"
                }
                if (showBounds || prominentValue || dragging) {
                    Text(valueText, style = if (prominentValue) MaterialTheme.typography.displaySmall else MaterialTheme.typography.labelSmall, modifier = Modifier.alignByBaseline())
                }
            }
            // Precise steps sit beside the reading as one quiet pill, leaving the rail its full width.
            if (stepButtons) StepPill(enabled, onDecrease = { step(-1) }, onIncrease = { step(1) })
        }
        slider(Modifier.fillMaxWidth())
    }
}

private fun levelNumber(value: Double): String = if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()

/** Minus and plus share one tonal pill; each half keeps a 64 dp touch target around it. */
@Composable
private fun StepPill(enabled: Boolean, onDecrease: () -> Unit, onIncrease: () -> Unit) {
    val alpha = if (enabled) 1f else 0.38f
    val fill = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = alpha)
    val divider = MaterialTheme.colorScheme.outlineVariant
    Row(verticalAlignment = Alignment.CenterVertically) {
        listOf(
            Triple(R.drawable.ic_remove, "Уменьшить", onDecrease),
            Triple(R.drawable.ic_add, "Увеличить", onIncrease),
        ).forEachIndexed { index, (glyph, label, onClick) ->
            val half = if (index == 0) {
                RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)
            } else {
                RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50)
            }
            Box(
                Modifier.size(MIN_TOUCH)
                    .clickable(enabled = enabled, role = Role.Button, interactionSource = null, indication = ripple(bounded = false, radius = 24.dp), onClick = onClick)
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.fillMaxWidth().height(STEP_PILL_HEIGHT).background(fill, half))
                if (index == 1) Box(Modifier.align(Alignment.CenterStart).size(width = 1.dp, height = 20.dp).background(divider))
                Icon(
                    painter = painterResource(glyph),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                )
            }
        }
    }
}

private val STEP_PILL_HEIGHT = 40.dp

/** Both conventional knob shapes share the same continuous horizontal colour scale. */
internal enum class LevelThumbShape { Round, Oval }

/** The rail fills with the panel's highlight up to the knob and stays neutral past it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SlimSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    thumbShape: LevelThumbShape = LevelThumbShape.Oval,
    /** The rail's fill; the colour picker paints the hues it selects between. */
    rail: Brush? = null,
) {
    val filled = highlightContainer()
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    val span = valueRange.endInclusive - valueRange.start
    val fraction = if (span > 0f) ((value - valueRange.start) / span).coerceIn(0f, 1f) else 0f
    val outline = MaterialTheme.colorScheme.onSurfaceVariant
    val paper = MaterialTheme.colorScheme.surfaceBright
    val railOutline = MaterialTheme.colorScheme.outlineVariant
    val opacity = if (enabled) 1f else 0.38f
    Slider(
        value = value,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        valueRange = valueRange,
        modifier = modifier.height(MIN_TOUCH),
        enabled = enabled,
        thumb = {
            val width = if (thumbShape == LevelThumbShape.Round) 34.dp else 48.dp
            val height = if (thumbShape == LevelThumbShape.Round) 34.dp else 28.dp
            val shape = RoundedCornerShape(50)
            Box(
                Modifier.size(width, height).clip(shape).background(paper.copy(alpha = opacity))
                    .border(1.5.dp, outline.copy(alpha = opacity), shape),
            )
        },
        track = {
            Canvas(Modifier.fillMaxWidth().height(MIN_TOUCH)) {
                val trackHeight = 16.dp.toPx()
                val y = (size.height - trackHeight) / 2
                drawRoundRect(railOutline.copy(alpha = opacity), topLeft = Offset(0f, y - 1.dp.toPx()), size = Size(size.width, trackHeight + 2.dp.toPx()), cornerRadius = CornerRadius(9.dp.toPx()))
                val corner = CornerRadius(8.dp.toPx())
                if (rail != null) {
                    // The picker's rail shows every value it can choose, so nothing is filled over it.
                    drawRoundRect(brush = rail, topLeft = Offset(0f, y), size = Size(size.width, trackHeight), cornerRadius = corner, alpha = opacity)
                    return@Canvas
                }
                drawRoundRect(empty, topLeft = Offset(0f, y), size = Size(size.width, trackHeight), cornerRadius = corner, alpha = opacity)
                // At least the rounded cap stays filled, so the bottom of the range still reads as a value.
                val filledWidth = (size.width * fraction).coerceAtLeast(trackHeight)
                drawRoundRect(filled, topLeft = Offset(0f, y), size = Size(filledWidth, trackHeight), cornerRadius = corner, alpha = opacity)
            }
        },
    )
}
