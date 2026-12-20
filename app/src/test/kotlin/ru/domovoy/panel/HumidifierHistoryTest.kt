package ru.domovoy.panel

import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HumidifierHistoryTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private fun at(local: String) = Instant.parse(local + "+03:00").toEpochMilli()

    @Test
    fun `each change says when it happened what changed and where it came from`() {
        val log = HumidifierSettingsLog(
            sinceMillis = at("2026-12-16T19:14:00"),
            lastReadAtMillis = at("2026-12-17T09:40:00"),
            uptimeSeconds = 100,
            settings = emptyMap(),
            entries = listOf(
                SettingsLogEntry(at("2026-12-17T09:40:00"), at("2026-12-17T09:39:00"), listOf(SettingChange("target", "49", "55")), restarted = false, fromPanel = true),
                SettingsLogEntry(at("2026-12-17T02:34:00"), at("2026-12-17T02:30:00"), listOf(SettingChange("sound", "true", "false"), SettingChange("indicator", "true", "false")), restarted = false, fromPanel = false),
                SettingsLogEntry(at("2026-12-17T00:02:00"), at("2026-12-16T23:58:00"), listOf(SettingChange("target", "49", "60")), restarted = true, fromPanel = false),
                SettingsLogEntry(at("2026-12-16T21:00:00"), at("2026-12-16T21:00:00"), emptyList(), restarted = true, fromPanel = false),
            ),
        )

        val history = sheetHistory(log, zone)

        assertEquals("Журнал ведётся с 16 дек, 19:14", history.since)
        val (panel, outside, reset, restart) = history.entries
        assertEquals("17 дек, 09:39–09:40", panel.time)
        assertEquals("Целевая влажность: 49 → 55%", panel.text)
        assertEquals("С панели", panel.source)
        assertEquals("17 дек, 02:30–02:34", outside.time)
        assertEquals("Звук: вкл → выкл; Индикатор: вкл → выкл", outside.text)
        assertNull(outside.source)
        assertEquals("16 дек, 23:58 – 17 дек, 00:02", reset.time)
        assertEquals("После перезапуска", reset.source)
        assertEquals("16 дек, 21:00", restart.time)
        assertEquals("Перезапуск, настройки не изменились", restart.text)
        assertNull(restart.source)
    }

    @Test
    fun `settings written back after a restart say so`() {
        val entry = SettingsLogEntry(at("2026-12-20T08:47:00"), at("2026-12-20T08:46:00"), listOf(SettingChange("target", "60", "49")), restarted = false, fromPanel = false, restored = true)
        val log = HumidifierSettingsLog(at("2026-12-17T13:37:00"), at("2026-12-20T08:47:00"), 300, emptyMap(), listOf(entry))
        val shown = sheetHistory(log, zone).entries.single()
        assertEquals("Возвращено после перезапуска", shown.source)
        assertEquals("Целевая влажность: 60 → 49%", shown.text)
    }

    @Test
    fun `only the latest five changes are printed`() {
        val entry = SettingsLogEntry(at("2026-12-17T09:40:00"), at("2026-12-17T09:39:00"), listOf(SettingChange("sound", "false", "true")), restarted = null, fromPanel = false)
        val log = HumidifierSettingsLog(at("2026-12-16T19:14:00"), at("2026-12-17T09:40:00"), null, emptyMap(), List(8) { entry })
        assertEquals(5, sheetHistory(log, zone).entries.size)
    }
}
