package ru.domovoy.panel

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test
import ru.domovoy.core.Device
import ru.domovoy.core.DeviceKind
import ru.domovoy.core.FakeSharedPreferences
import ru.domovoy.core.Mode
import ru.domovoy.core.Reading
import ru.domovoy.integrations.xiaomi.XiaomiLanClient
import ru.domovoy.integrations.xiaomi.XiaomiLanDevice
import ru.domovoy.integrations.xiaomi.XiaomiMiioProtocol
import ru.domovoy.integrations.yandex.YandexClient
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class LocalHumidifierTest {
    private val at = Instant.parse("2026-11-08T12:00:00Z")
    private val token = "00112233445566778899aabbccddeeff"
    private val first = XiaomiLanDevice("humidifier-one", "192.0.2.1", token, "Увлажнитель", "Спальня")
    private val second = XiaomiLanDevice("humidifier-two", "192.0.2.2", token, "Увлажнитель", "Зал")

    @Test
    fun `local inventory and native settings work before any successful Yandex poll`() = runTest {
        val hardware = Hardware()
        val devices = panel(mapOf(first to hardware))
        devices.showFailure("Yandex unavailable")

        assertTrue(devices.refreshLocal())

        val state = devices.state.value
        val tile = state.tiles.single()
        assertEquals(first.id, tile.id)
        assertEquals(first.room, tile.room)
        assertEquals(55.0, tile.ranges.getValue("humidity").value)
        assertEquals("auto", tile.modes.getValue("fan_speed").current)
        assertEquals(setOf(first.id), state.localIds)
        assertEquals(at, state.localPolledAt[first.id])
        assertEquals("Yandex unavailable", state.error)
        assertTrue(state.readErrors.isEmpty())
    }

    @Test
    fun `a later Yandex inventory cannot replace current local target or auto mode`() = runTest {
        val devices = panel(mapOf(first to Hardware()))
        devices.refreshLocal()
        val local = devices.state.value.tiles.single()
        val stale = local.copy(
            name = "Новое название",
            ranges = emptyMap(),
            modes = mapOf("fan_speed" to Mode("turbo", listOf("low", "medium", "high", "turbo"), Reading.Never)),
        )

        devices.show(listOf(stale), at.plusSeconds(60))

        val tile = devices.state.value.tiles.single()
        assertEquals("Новое название", tile.name)
        assertEquals(55.0, tile.ranges.getValue("humidity").value)
        assertEquals("auto", tile.modes.getValue("fan_speed").current)
        assertEquals(at, devices.state.value.localPolledAt[first.id])
    }

    @Test
    fun `one unreachable humidifier retains its last reading while its peer updates`() = runTest {
        var clock = at
        val failed = Hardware()
        val healthy = Hardware(target = 60)
        val devices = panel(mapOf(first to failed, second to healthy)) { clock }
        assertTrue(devices.refreshLocal())
        failed.failReads = true
        healthy.target = 61
        clock = at.plusSeconds(15)

        assertFalse(devices.refreshLocal())

        val state = devices.state.value
        assertEquals(55.0, state.tiles.single { it.id == first.id }.ranges.getValue("humidity").value)
        assertEquals(61.0, state.tiles.single { it.id == second.id }.ranges.getValue("humidity").value)
        assertEquals(at, state.localPolledAt[first.id])
        assertEquals(clock, state.localPolledAt[second.id])
        assertEquals(setOf(first.id), state.readErrors.keys)
    }

    @Test
    fun `choosing a target snaps it enables native auto and confirms without changing power`() = runTest {
        val hardware = Hardware(mode = 2, power = false)
        val devices = panel(mapOf(first to hardware))
        devices.refreshLocal()

        devices.setHumidity(first.id, 57.3)

        val state = devices.state.value
        val tile = state.tiles.single()
        assertEquals(57.0, tile.ranges.getValue("humidity").value)
        assertEquals("auto", tile.modes.getValue("fan_speed").current)
        assertEquals(false, tile.onOff?.isOn)
        assertTrue(state.commandErrors.isEmpty())
        assertTrue(state.pending.isEmpty())
    }

    @Test
    fun `rejected target and failed confirmation retain reported value and release pending`() = runTest {
        val hardware = Hardware()
        val devices = panel(mapOf(first to hardware))
        devices.refreshLocal()
        hardware.rejectWrites = true

        devices.setHumidity(first.id, 57.0)

        assertEquals(55.0, devices.state.value.tiles.single().ranges.getValue("humidity").value)
        assertNotNull(devices.state.value.commandErrors[first.id])
        assertTrue(devices.state.value.pending.isEmpty())
        hardware.rejectWrites = false
        hardware.failReads = true

        devices.setHumidity(first.id, 58.0)

        assertEquals(55.0, devices.state.value.tiles.single().ranges.getValue("humidity").value)
        assertNotNull(devices.state.value.commandErrors[first.id])
        assertNotNull(devices.state.value.readErrors[first.id])
        assertTrue(devices.state.value.pending.isEmpty())
        hardware.failReads = false

        devices.setHumidity(first.id, 59.0)

        assertEquals(59.0, devices.state.value.tiles.single().ranges.getValue("humidity").value)
        assertTrue(devices.state.value.commandErrors.isEmpty())
        assertTrue(devices.state.value.readErrors.isEmpty())
    }

    @Test
    fun `indicator and sound switch directly and confirm with a fresh read`() = runTest {
        val hardware = Hardware()
        val devices = panel(mapOf(first to hardware))
        devices.refreshLocal()

        devices.setToggle(first.id, "indicator", false)
        devices.setToggle(first.id, "sound", false)

        val state = devices.state.value
        assertEquals(false, state.tiles.single().toggles.getValue("indicator").isOn)
        assertEquals(false, state.tiles.single().toggles.getValue("sound").isOn)
        assertEquals(true, state.tiles.single().onOff?.isOn)
        assertTrue(state.commandErrors.isEmpty())
        assertTrue(state.pending.isEmpty())
    }

    @Test
    fun `a rejected or unknown switch keeps the reported state and says why`() = runTest {
        val hardware = Hardware()
        val devices = panel(mapOf(first to hardware))
        devices.refreshLocal()
        hardware.rejectWrites = true

        devices.setToggle(first.id, "indicator", false)

        assertEquals(true, devices.state.value.tiles.single().toggles.getValue("indicator").isOn)
        assertNotNull(devices.state.value.commandErrors[first.id])
        assertTrue(devices.state.value.pending.isEmpty())
        hardware.rejectWrites = false

        devices.setToggle(first.id, "child_lock", true)

        assertNotNull(devices.state.value.commandErrors[first.id])
        assertTrue(hardware.indicator)
    }

    @Test
    fun `an empty tank is fresh device state rather than a read failure`() = runTest {
        val hardware = Hardware(fault = 1, target = 50)
        val devices = panel(mapOf(first to hardware))

        assertTrue(devices.refreshLocal())

        val state = devices.state.value
        assertTrue(state.readErrors.isEmpty())
        assertEquals("water_shortage", state.tiles.single().events.getValue("fault").value)
        assertEquals(50.0, state.tiles.single().ranges.getValue("humidity").value)
        assertEquals(at, state.localPolledAt[first.id])
    }

    @Test
    fun `an invalid humidity does not modify the native setting`() = runTest {
        val hardware = Hardware()
        val devices = panel(mapOf(first to hardware))
        devices.refreshLocal()

        devices.setHumidity(first.id, Double.NaN)

        assertEquals(55.0, devices.state.value.tiles.single().ranges.getValue("humidity").value)
        assertEquals(55, hardware.target)
        assertNotNull(devices.state.value.commandErrors[first.id])
        assertTrue(devices.state.value.pending.isEmpty())
    }

    @Test
    fun `unavailable local configuration cannot break independent Yandex readings`() = runTest {
        val devices = panel(emptyMap(), configuration = { error("secure storage unavailable") })
        val sensor = Device("sensor", "Датчик", DeviceKind.Other, "Зал", null, vendorType = "devices.types.sensor.climate")

        devices.show(listOf(sensor), at)
        assertFalse(devices.refreshLocal())
        devices.show(listOf(sensor.copy(name = "Новое название")), at.plusSeconds(15))

        assertEquals("Новое название", devices.state.value.tiles.single().name)
        assertEquals(at.plusSeconds(15), devices.state.value.lastPolledAt)
    }

    @Test
    fun `lost local configuration preserves readings exposes failures and recovers`() = runTest {
        var unavailable = false
        val devices = panel(mapOf(first to Hardware()), configuration = {
            if (unavailable) error("secure storage unavailable")
            listOf(first)
        })
        assertTrue(devices.refreshLocal())
        val original = devices.state.value.tiles.single()
        unavailable = true

        assertFalse(devices.refreshLocal())
        devices.show(listOf(original.copy(name = "Новое название")), at.plusSeconds(15))

        val failed = devices.state.value
        assertEquals(setOf(first.id), failed.localIds)
        assertEquals(at, failed.localPolledAt[first.id])
        assertEquals(original.ranges, failed.tiles.single().ranges)
        assertNotNull(failed.readErrors[first.id])
        assertEquals("Новое название", failed.tiles.single().name)

        devices.setHumidity(first.id, 60.0)
        assertNotNull(devices.state.value.commandErrors[first.id])
        assertTrue(devices.state.value.pending.isEmpty())

        unavailable = false
        assertTrue(devices.refreshLocal())
        assertTrue(devices.state.value.readErrors.isEmpty())
        assertEquals(55.0, devices.state.value.tiles.single().ranges.getValue("humidity").value)
    }

    @Test
    fun `a setting changed outside the panel is logged with the window it happened in`() = runTest {
        var clock = at
        val hardware = Hardware()
        val devices = panel(mapOf(first to hardware)) { clock }
        devices.refreshLocal()
        hardware.sound = false
        hardware.life = 3_900
        clock = at.plusSeconds(300)

        devices.refreshLocal()

        val log = devices.state.value.settingsLogs.getValue(first.id)
        val entry = log.entries.single()
        assertEquals(listOf(SettingChange("sound", "true", "false")), entry.changes)
        assertEquals(at.toEpochMilli(), entry.previousReadAtMillis)
        assertEquals(clock.toEpochMilli(), entry.seenAtMillis)
        assertEquals(false, entry.restarted)
        assertFalse(entry.fromPanel)
        assertEquals(at.toEpochMilli(), log.sinceMillis)
    }

    @Test
    fun `a restart is told apart by the unit's uptime going down`() = runTest {
        var clock = at
        val hardware = Hardware(life = 86_400)
        val devices = panel(mapOf(first to hardware)) { clock }
        devices.refreshLocal()
        hardware.life = 40
        hardware.target = 45
        hardware.indicator = false
        clock = at.plusSeconds(60)
        devices.refreshLocal()
        hardware.life = 10
        clock = at.plusSeconds(120)

        devices.refreshLocal()

        val entries = devices.state.value.settingsLogs.getValue(first.id).entries
        val restartOnly = entries.first()
        val reset = entries.last()
        assertEquals(listOf(SettingChange("target", "55", "45"), SettingChange("indicator", "true", "false")), reset.changes)
        assertEquals(true, reset.restarted)
        assertTrue(restartOnly.changes.isEmpty())
        assertEquals(true, restartOnly.restarted)
    }

    @Test
    fun `unchanged settings add nothing and an unknown uptime never claims a restart`() = runTest {
        var clock = at
        val hardware = Hardware(life = null)
        val devices = panel(mapOf(first to hardware)) { clock }
        devices.refreshLocal()
        clock = at.plusSeconds(60)
        devices.refreshLocal()
        assertTrue(devices.state.value.settingsLogs.getValue(first.id).entries.isEmpty())
        hardware.target = 60
        clock = at.plusSeconds(120)

        devices.refreshLocal()

        val entry = devices.state.value.settingsLogs.getValue(first.id).entries.single()
        assertEquals(null, entry.restarted)
        assertTrue(devices.state.value.readErrors.isEmpty())
    }

    @Test
    fun `changes confirmed after a panel command are marked as the panel's`() = runTest {
        val hardware = Hardware()
        val devices = panel(mapOf(first to hardware))
        devices.refreshLocal()

        devices.setToggle(first.id, "indicator", false)

        val entry = devices.state.value.settingsLogs.getValue(first.id).entries.single()
        assertEquals(listOf(SettingChange("indicator", "true", "false")), entry.changes)
        assertTrue(entry.fromPanel)
    }

    @Test
    fun `the log survives a panel restart and catches changes made while it was away`() = runTest {
        val prefs = FakeSharedPreferences()
        var clock = at
        val hardware = Hardware()
        val before = panel(mapOf(first to hardware), store = HumidifierLogStore(prefs)) { clock }
        before.refreshLocal()
        hardware.sound = false
        clock = at.plusSeconds(60)
        before.refreshLocal()

        hardware.target = 50
        hardware.life = 5
        clock = at.plusSeconds(3_600)
        val after = panel(mapOf(first to hardware), store = HumidifierLogStore(prefs)) { clock }
        assertEquals(1, after.state.value.settingsLogs.getValue(first.id).entries.size)
        after.refreshLocal()

        val log = after.state.value.settingsLogs.getValue(first.id)
        assertEquals(3, log.entries.size)
        val latest = log.entries.first { it.restarted == true }
        assertEquals(listOf(SettingChange("target", "55", "50")), latest.changes)
        assertEquals(true, latest.restarted)
        assertEquals(at.plusSeconds(60).toEpochMilli(), latest.previousReadAtMillis)
        assertEquals(at.toEpochMilli(), log.sinceMillis)
    }

    @Test
    fun `settings wiped by a restart are written back and logged as restored`() = runTest {
        var clock = at
        val hardware = Hardware(target = 49, sound = false, indicator = false, life = 86_400)
        val devices = panel(mapOf(first to hardware)) { clock }
        devices.refreshLocal()
        restart(hardware)
        clock = at.plusSeconds(300)

        devices.refreshLocal()

        assertEquals(Triple(49, false, false), Triple(hardware.target, hardware.sound, hardware.indicator))
        assertEquals(4, hardware.mode)
        val (restored, restart) = devices.state.value.settingsLogs.getValue(first.id).entries
        assertEquals(true, restart.restarted)
        assertTrue(restored.restored)
        assertEquals(listOf(SettingChange("target", "60", "49"), SettingChange("sound", "true", "false"), SettingChange("indicator", "true", "false")), restored.changes)
        assertEquals(49.0, devices.state.value.tiles.single().ranges.getValue("humidity").value)
        assertTrue(devices.state.value.commandErrors.isEmpty())
        assertTrue(devices.state.value.pending.isEmpty())
    }

    @Test
    fun `a failed restore says so and is retried on the next read`() = runTest {
        var clock = at
        val hardware = Hardware(target = 49, sound = false, life = 86_400)
        val devices = panel(mapOf(first to hardware)) { clock }
        devices.refreshLocal()
        restart(hardware)
        hardware.rejectWrites = true
        clock = at.plusSeconds(300)

        devices.refreshLocal()

        assertEquals(60, hardware.target)
        assertEquals("Не удалось вернуть настройки после перезапуска", devices.state.value.commandErrors[first.id])
        hardware.rejectWrites = false
        clock = at.plusSeconds(600)

        devices.refreshLocal()

        assertEquals(49 to false, hardware.target to hardware.sound)
        assertTrue(devices.state.value.commandErrors.isEmpty())
    }

    @Test
    fun `a panel command after a restart cancels the pending restore`() = runTest {
        var clock = at
        val hardware = Hardware(target = 49, sound = false, life = 86_400)
        val devices = panel(mapOf(first to hardware)) { clock }
        devices.refreshLocal()
        restart(hardware)
        hardware.rejectWrites = true
        clock = at.plusSeconds(300)
        devices.refreshLocal()
        hardware.rejectWrites = false

        devices.setHumidity(first.id, 52.0)
        clock = at.plusSeconds(600)
        devices.refreshLocal()

        assertEquals(52 to true, hardware.target to hardware.sound)
    }

    @Test
    fun `restore gives up an hour after the restart and leaves later settings alone`() = runTest {
        var clock = at
        val hardware = Hardware(target = 49, life = 86_400)
        val devices = panel(mapOf(first to hardware)) { clock }
        devices.refreshLocal()
        restart(hardware)
        hardware.rejectWrites = true
        clock = at.plusSeconds(300)
        devices.refreshLocal()
        hardware.rejectWrites = false
        clock = at.plusSeconds(300 + 3_601)

        devices.refreshLocal()

        assertEquals(60, hardware.target)
        assertEquals("Не удалось вернуть настройки после перезапуска", devices.state.value.commandErrors[first.id])
    }

    @Test
    fun `settings changed without a restart are never written back`() = runTest {
        var clock = at
        val hardware = Hardware(target = 49)
        val devices = panel(mapOf(first to hardware)) { clock }
        devices.refreshLocal()
        hardware.target = 60
        hardware.life = 3_900
        clock = at.plusSeconds(300)

        devices.refreshLocal()

        assertEquals(60, hardware.target)
        assertFalse(devices.state.value.settingsLogs.getValue(first.id).entries.single().restored)
    }

    /** The jsq5 comes back from a power cut at 60%, with sound and indicator on. */
    private fun restart(hardware: Hardware) {
        hardware.life = 20
        hardware.target = 60
        hardware.sound = true
        hardware.indicator = true
    }

    private fun panel(
        hardware: Map<XiaomiLanDevice, Hardware>,
        configuration: () -> List<XiaomiLanDevice> = { hardware.keys.toList() },
        store: HumidifierLogStore? = null,
        now: () -> Instant = { at },
    ): DiscoveredDevices {
        val byHost = hardware.mapKeys { it.key.host }
        val local = XiaomiLanClient(
            configuration = configuration,
            socket = { Appliance(token, byHost) },
            now = now,
        )
        val yandex = YandexClient(OkHttpClient(), { error("Local controls must not request a Yandex token") }, "test-household")
        return DiscoveredDevices(yandex, local, now, store) { error("Local controls must not refresh Yandex") }
    }

    private class Hardware(
        var target: Int = 55,
        var mode: Int = 4,
        var power: Boolean = true,
        var failReads: Boolean = false,
        var rejectWrites: Boolean = false,
        var indicator: Boolean = true,
        var sound: Boolean = true,
        var fault: Int = 0,
        /** Seconds since boot; null leaves it out of `miIO.info`. */
        var life: Long? = 3_600,
    )

    /** An in-memory appliance; no bind, connect, send or receive reaches the network. */
    private class Appliance(token: String, private val byHost: Map<String, Hardware>) : DatagramSocket(null as SocketAddress?) {
        private val protocol = XiaomiMiioProtocol(token)
        private lateinit var hardware: Hardware
        private var response = byteArrayOf()
        private var failResponse = false

        override fun connect(address: SocketAddress) {
            hardware = byHost.getValue((address as InetSocketAddress).hostString)
        }

        override fun send(packet: DatagramPacket) {
            val data = packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
            if (data.size == 32) {
                response = protocol.encodePayload(7, 100, JsonObject(emptyMap())).copyOfRange(0, 32).also {
                    it[2] = 0
                    it[3] = 32
                }
                return
            }
            val request = protocol.decode(data, 7)
            if (request.getValue("method").jsonPrimitive.content == "miIO.info") {
                failResponse = hardware.failReads
                val info = JsonObject(hardware.life?.let { mapOf("life" to JsonPrimitive(it)) }.orEmpty())
                response = protocol.encodePayload(7, 100, JsonObject(mapOf("id" to request.getValue("id"), "result" to info)))
                return
            }
            val read = request.getValue("method").jsonPrimitive.content == "get_properties"
            failResponse = read && hardware.failReads
            val parameters = (request.getValue("params") as JsonArray).map { it.jsonObject }
            val result = parameters.map { property ->
                val service = property.getValue("siid").jsonPrimitive.intOrNull!!
                val id = property.getValue("piid").jsonPrimitive.intOrNull!!
                if (!read && !hardware.rejectWrites) {
                    val value = property.getValue("value").jsonPrimitive
                    when (service to id) {
                        2 to 1 -> hardware.power = value.booleanOrNull!!
                        2 to 5 -> hardware.mode = value.intOrNull!!
                        2 to 6 -> hardware.target = value.intOrNull!!
                        5 to 1 -> hardware.sound = value.booleanOrNull!!
                        6 to 1 -> hardware.indicator = value.booleanOrNull!!
                    }
                }
                val fields = property.toMutableMap().apply {
                    put("code", JsonPrimitive(if (!read && hardware.rejectWrites) -4004 else 0))
                    if (read) {
                        put(
                            "value",
                            when (service to id) {
                                2 to 1 -> JsonPrimitive(hardware.power)
                                2 to 2 -> JsonPrimitive(hardware.fault)
                                2 to 5 -> JsonPrimitive(hardware.mode)
                                2 to 6 -> JsonPrimitive(hardware.target)
                                3 to 1 -> JsonPrimitive(42)
                                5 to 1 -> JsonPrimitive(hardware.sound)
                                6 to 1 -> JsonPrimitive(hardware.indicator)
                                else -> JsonPrimitive(23.5)
                            },
                        )
                    }
                }
                JsonObject(fields)
            }
            response = protocol.encodePayload(7, 100, JsonObject(mapOf("id" to request.getValue("id"), "result" to JsonArray(result))))
        }

        override fun receive(packet: DatagramPacket) {
            if (failResponse) throw SocketTimeoutException()
            response.copyInto(packet.data, packet.offset)
            packet.length = response.size
        }
    }
}
