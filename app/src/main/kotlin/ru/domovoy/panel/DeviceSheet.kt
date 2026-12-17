package ru.domovoy.panel

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.domovoy.R
import ru.domovoy.core.ColorSetting

/** Dim the background while keeping the panel visible underneath. */
private const val SCRIM_ALPHA = 0.6f

/** What the dimmed wall around the sheet does when tapped; it is the sheet's only close control. */
internal const val SHEET_DISMISS = "Скрыть панель"

/** Rounded top corners distinguish the sheet from tiles. */
private val SHEET_CORNER = 20.dp

/** Sheet content padding. */
private val SHEET_PADDING = 24.dp

/** Spacing between readings and control groups. */
private val SHEET_GAP = 16.dp

/** Reading cells: an icon and a value, outlined so they do not read as buttons. */
private val READING_CORNER = 16.dp
private val READING_ICON = 28.dp

/** Device details and advertised controls. Stays in the panel composition and closes on calls. */
@Composable
internal fun DeviceSheet(
    sheet: TileSheet,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** The same power command as the tile. */
    onToggle: () -> Unit = {},
    /** The same range command as the tile. */
    onSetLevel: (Double) -> Unit = {},
    onSetMode: (String, String) -> Unit = { _, _ -> },
    onSetToggle: (String, Boolean) -> Unit = { _, _ -> },
    onSetScene: (String) -> Unit = {},
    onSetRgb: (Int) -> Unit = {},
    onSetSpeed: (FanSpeed) -> Unit = {},
    pending: Boolean = false,
    commandError: String? = null,
) {
    BackHandler(onBack = onDismiss)
    val focus = remember { FocusRequester() }
    LaunchedEffect(sheet.id) { focus.requestFocus() }
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        Box(
            modifier =
            Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = SCRIM_ALPHA))
                .semantics { contentDescription = SHEET_DISMISS }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )
        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxHeight * 0.94f)
                .semantics {
                    dialog()
                    paneTitle = sheet.name
                    isTraversalGroup = true
                }
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup()
                .focusRequester(focus)
                .focusable(),
            shape = RoundedCornerShape(topStart = SHEET_CORNER, topEnd = SHEET_CORNER),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier =
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(SHEET_PADDING),
                verticalArrangement = Arrangement.spacedBy(SHEET_GAP),
            ) {
                PanelBrand(compact = true)
                SheetHeading(sheet, onToggle, enabled = !pending)
                sheet.notUpdating?.let { reason ->
                    Text(
                        text = "Нет обновления: $reason",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                commandError?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                SheetReadings(sheet.printedReadings, sheet.color)
                if (pending) {
                    Text(
                        "Ждём подтверждения…",
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                SheetControls(
                    sheet = sheet,
                    onSetLevel = onSetLevel,
                    onSetMode = onSetMode,
                    onSetToggle = onSetToggle,
                    onSetScene = onSetScene,
                    onSetRgb = onSetRgb,
                    onSetSpeed = onSetSpeed,
                    enabled = !pending,
                )
                sheet.history?.let { SheetHistorySection(it) }
            }
        }
    }
}

/** Device identity and its power button when it has one. A tap outside, or Back, closes the sheet. */
@Composable
private fun SheetHeading(
    sheet: TileSheet,
    onToggle: () -> Unit,
    enabled: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(SHEET_GAP),
    ) {
        TileDeviceArt(sheet.art, active = sheet.isOn == true && sheet.notUpdating == null)
        Column(modifier = Modifier.weight(1f)) {
            sheet.room?.let { room ->
                Text(
                    text = room,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(text = sheet.name, style = MaterialTheme.typography.headlineMedium)
        }
        // The lit disc is the power state; no "on"/"off" word is needed beside it.
        if (SheetAction.Power in sheet.actions) {
            TilePowerButton(
                deviceName = sheet.name,
                room = sheet.room,
                isOn = sheet.isOn == true,
                mood = mood(sheet.isOn, sheet.notUpdating),
                onToggle = onToggle,
                enabled = enabled,
                large = true,
            )
        }
    }
}

/** Readings share the sheet's width, wrapping when a device has many. */
@Composable
private fun SheetReadings(readings: List<SheetReading>, color: ColorSetting?) {
    if (readings.isEmpty()) return
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        readings.forEach { reading ->
            SheetReadingCell(reading, color.takeIf { reading.label == "Цвет" }, Modifier.weight(1f))
        }
    }
}

/** An icon names the reading where one is clear; otherwise a short label does. */
@Composable
private fun SheetReadingCell(reading: SheetReading, color: ColorSetting?, modifier: Modifier) {
    val swatch = color?.takeIf { it.instance == "rgb" }?.value
    val glyph = readingGlyph(reading.label)
    Row(
        modifier = modifier.heightIn(min = MIN_TOUCH)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(READING_CORNER))
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            swatch != null -> Box(
                Modifier.size(READING_ICON).background(Color(0xFF000000 or swatch.toLong()), CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    .semantics { contentDescription = reading.label },
            )
            glyph != null -> Icon(
                painter = painterResource(glyph),
                contentDescription = reading.label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(READING_ICON),
            )
        }
        if (swatch == null && glyph == null) {
            Column {
                Text(
                    text = reading.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(text = reading.value, style = MaterialTheme.typography.titleLarge)
            }
        } else {
            Text(text = reading.value, style = MaterialTheme.typography.headlineSmall)
        }
    }
}

@DrawableRes
private fun readingGlyph(label: String): Int? = when (label) {
    "В комнате", "Температура" -> R.drawable.ic_thermometer
    "Влажность" -> R.drawable.ic_mode_dry
    "Батарея" -> R.drawable.ic_battery
    "Питание" -> R.drawable.ic_power_settings_new
    "Яркость" -> R.drawable.ic_brightness
    "Скорость" -> R.drawable.ic_mode_fan
    "Открытие" -> R.drawable.ic_vertical_shades
    else -> null
}

/** When each logged setting changed and, where known, whether the panel or a restart did it. */
@Composable
private fun SheetHistorySection(history: SheetHistory) {
    ControlSection("Изменения настроек") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (history.entries.isEmpty()) Text("Изменений не было", style = MaterialTheme.typography.bodyLarge)
            history.entries.forEach { entry ->
                Column(Modifier.semantics(mergeDescendants = true) {}) {
                    Text(
                        listOfNotNull(entry.time, entry.source).joinToString(" · "),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(entry.text, style = MaterialTheme.typography.bodyLarge)
                }
            }
            Text(history.since, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Render only the actions advertised by this device. */
@Composable
private fun SheetControls(
    sheet: TileSheet,
    onSetLevel: (Double) -> Unit,
    onSetMode: (String, String) -> Unit,
    onSetToggle: (String, Boolean) -> Unit,
    onSetScene: (String) -> Unit,
    onSetRgb: (Int) -> Unit,
    onSetSpeed: (FanSpeed) -> Unit,
    enabled: Boolean,
) {
    val level = sheet.level
    if (level != null) {
        // The slider prints its own value, so the reading above it is not repeated.
        LevelControl(
            id = sheet.id,
            value = level.value,
            bounds = level.bounds,
            onSetValue = onSetLevel,
            modifier = Modifier.fillMaxWidth(),
            stepButtons = true,
            enabled = enabled,
            label = sheet.levelLabel,
            unit = sheet.levelUnit,
            prominentValue = true,
        )
    }
    // Curtain end actions use vendor bounds, never an assumed 0..100 range.
    val ends = listOf(SheetAction.Open, SheetAction.Close).filter { it in sheet.actions }
    if (ends.isNotEmpty() && level != null) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(SHEET_GAP),
        ) {
            ends.forEach { end ->
                Button(
                    onClick = {
                        onSetLevel(if (end == SheetAction.Open) level.bounds.max else level.bounds.min)
                    },
                    modifier = Modifier.weight(1f).heightIn(min = MIN_TOUCH),
                    enabled = enabled,
                ) {
                    Text(text = end.label, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
    // Speed is the everyday recuperator control, so it precedes the rarer modes.
    if (SheetAction.Speed in sheet.actions) {
        FanSpeedControls(
            speeds = sheet.fanSpeeds,
            selected = sheet.selectedFanSpeeds,
            enabled = enabled && sheet.isOn == true,
            onSetSpeed = onSetSpeed,
        )
    }
    val settingsEnabled = enabled && (!sheet.settingsNeedPower || sheet.isOn == true)
    if (SheetAction.Mode in sheet.actions) ModeControls(sheet.modes, onSetMode, settingsEnabled, sheet.modeTitles)
    if (SheetAction.Toggle in sheet.actions) ToggleControls(sheet.toggles, onSetToggle, settingsEnabled)
    if (SheetAction.Color in sheet.actions) {
        ColorControls(sheet.color?.scenes.orEmpty(), onSetRgb = onSetRgb, onSetScene = onSetScene, enabled = enabled, color = sheet.color)
    }
}
