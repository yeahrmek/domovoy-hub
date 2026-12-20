package ru.domovoy.panel

import android.content.SharedPreferences
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ru.domovoy.core.Device
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One setting that differed between two reads; values are kept as the device reported them. */
@Serializable
data class SettingChange(val setting: String, val from: String, val to: String)

@Serializable
data class SettingsLogEntry(
    /** The first read that showed the change. */
    val seenAtMillis: Long,
    /** The read before it: the change happened between the two. */
    val previousReadAtMillis: Long,
    /** Empty when the unit restarted without any of its settings changing. */
    val changes: List<SettingChange>,
    /** Whether the unit's uptime went down since the previous read; null when either uptime is unknown. */
    val restarted: Boolean?,
    /** The read confirmed a command sent from this panel. */
    val fromPanel: Boolean,
    /** The read confirmed settings the panel wrote back after a restart. */
    val restored: Boolean = false,
)

/**
 * Target humidity, sound and indicator of one direct-connection humidifier, as last read, and every
 * change seen since [sinceMillis]. Power and intensity are everyday use and are not logged.
 */
@Serializable
data class HumidifierSettingsLog(
    val sinceMillis: Long,
    val lastReadAtMillis: Long,
    /** Seconds since the unit booted at the last read that reported it. */
    val uptimeSeconds: Long?,
    /** Setting name to its last reported value; an unreported setting is absent. */
    val settings: Map<String, String>,
    /** Newest first, at most [MAX_ENTRIES]. */
    val entries: List<SettingsLogEntry> = emptyList(),
    /** Settings a restart wiped that are still to be written back, with their values before it. */
    val restore: Map<String, String> = emptyMap(),
    /** When the restart behind [restore] was seen; restoring stops [RESTORE_WINDOW_MILLIS] later. */
    val restoreSinceMillis: Long? = null,
)

/** The next log after a successful read; the first read only starts it. */
internal fun HumidifierSettingsLog?.observe(
    device: Device,
    uptimeSeconds: Long?,
    at: Instant,
    fromPanel: Boolean,
    restored: Boolean = false,
): HumidifierSettingsLog {
    val settings = loggedSettings(device)
    val readAt = at.toEpochMilli()
    if (this == null) return HumidifierSettingsLog(readAt, readAt, uptimeSeconds, settings)
    val changes = settings.mapNotNull { (setting, value) ->
        this.settings[setting]?.takeIf { it != value }?.let { SettingChange(setting, it, value) }
    }
    val previousUptime = this.uptimeSeconds
    val restarted = if (uptimeSeconds == null || previousUptime == null) null else uptimeSeconds < previousUptime
    val entry = SettingsLogEntry(readAt, lastReadAtMillis, changes, restarted, fromPanel, restored)
        .takeIf { changes.isNotEmpty() || restarted == true }
    val wiped = restarted == true && changes.isNotEmpty() && !fromPanel
    // A restart queues the old values; a matching read or a panel command settles them.
    val restore = when {
        fromPanel -> emptyMap()
        wiped -> changes.associate { it.setting to it.from }
        else -> restore.filter { (setting, value) -> settings[setting] != value }
    }
    return copy(
        restore = restore,
        restoreSinceMillis = when {
            restore.isEmpty() -> null
            wiped -> readAt
            else -> restoreSinceMillis
        },
        lastReadAtMillis = readAt,
        // An unknown uptime keeps the last one: it still bounds the next reading from below.
        uptimeSeconds = uptimeSeconds ?: previousUptime,
        settings = this.settings + settings,
        entries = listOfNotNull(entry).plus(entries).take(MAX_ENTRIES),
    )
}

/** Ordered as the details sheet shows them. */
private fun loggedSettings(device: Device): Map<String, String> = buildMap {
    device.ranges["humidity"]?.value?.let { put("target", it.toInt().toString()) }
    device.toggles["sound"]?.isOn?.let { put("sound", it.toString()) }
    device.toggles["indicator"]?.isOn?.let { put("indicator", it.toString()) }
}

private const val MAX_ENTRIES = 30

/** After an hour, a value still not written back is more likely a choice than a reset. */
internal const val RESTORE_WINDOW_MILLIS = 60 * 60 * 1000L

/** Kept in its own plain file: it holds no credential and is written on every humidifier read. */
class HumidifierLogStore(private val prefs: SharedPreferences?) {
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): Map<String, HumidifierSettingsLog> {
        val stored = prefs?.getString(HUMIDIFIER_LOG, null) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, HumidifierSettingsLog>>(stored) }.getOrDefault(emptyMap())
    }

    fun save(logs: Map<String, HumidifierSettingsLog>) {
        prefs?.edit()?.putString(HUMIDIFIER_LOG, json.encodeToString(logs))?.apply()
    }
}

private const val HUMIDIFIER_LOG = "humidifier.settings"

/** The change log as the details sheet prints it. */
internal data class SheetHistory(val entries: List<SheetHistoryEntry>, val since: String)

/** [time] is the window between the two reads around the change; [source] is null when unknown. */
internal data class SheetHistoryEntry(val time: String, val text: String, val source: String?)

internal fun sheetHistory(log: HumidifierSettingsLog, zone: ZoneId): SheetHistory = SheetHistory(
    entries = log.entries.take(SHOWN_ENTRIES).map { entry ->
        SheetHistoryEntry(
            time = window(entry.previousReadAtMillis, entry.seenAtMillis, zone),
            text = entry.changes.joinToString("; ") { "${settingLabel(it.setting)}: ${settingValue(it.setting, it.from)} → ${settingValue(it.setting, it.to)}${settingUnit(it.setting)}" }
                .ifEmpty { "Перезапуск, настройки не изменились" },
            source = when {
                entry.restored -> "Возвращено после перезапуска"
                entry.fromPanel -> "С панели"
                entry.restarted == true && entry.changes.isNotEmpty() -> "После перезапуска"
                else -> null
            },
        )
    },
    since = "Журнал ведётся с ${dateTime(log.sinceMillis, zone)}",
)

/** One time when both reads fall in the same minute, otherwise the span between them. */
private fun window(fromMillis: Long, toMillis: Long, zone: ZoneId): String {
    val from = Instant.ofEpochMilli(fromMillis).atZone(zone)
    val to = Instant.ofEpochMilli(toMillis).atZone(zone)
    return when {
        from.toLocalDate() != to.toLocalDate() -> "${dateTime(fromMillis, zone)} – ${dateTime(toMillis, zone)}"
        from.format(CLOCK) == to.format(CLOCK) -> dateTime(toMillis, zone)
        else -> "${dateTime(fromMillis, zone)}–${to.format(CLOCK)}"
    }
}

private fun dateTime(millis: Long, zone: ZoneId): String {
    val time = Instant.ofEpochMilli(millis).atZone(zone)
    return "${time.dayOfMonth} ${MONTHS[time.monthValue - 1]}, ${time.format(CLOCK)}"
}

private fun settingLabel(setting: String): String = when (setting) {
    "target" -> "Целевая влажность"
    else -> capabilityLabel(setting)
}

private fun settingValue(setting: String, value: String): String = when (setting) {
    "target" -> value
    else -> if (value == "true") "вкл" else "выкл"
}

private fun settingUnit(setting: String): String = if (setting == "target") "%" else ""

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")

/** Spelled out rather than taken from the locale, whose abbreviations differ between JVM and Android. */
private val MONTHS = listOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")

private const val SHOWN_ENTRIES = 5
