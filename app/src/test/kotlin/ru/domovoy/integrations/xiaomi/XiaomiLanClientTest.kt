package ru.domovoy.integrations.xiaomi

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.jupiter.api.Test
import ru.domovoy.core.Device
import ru.domovoy.core.DeviceKind
import ru.domovoy.core.Reading
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class XiaomiLanClientTest {
    private val token = "00112233445566778899aabbccddeeff"
    private val at = Instant.parse("2026-11-08T12:00:00Z")
    private val device = Device("test-humidifier", "Увлажнитель", DeviceKind.Other, "Спальня", null, vendorType = "devices.types.humidifier")
    private val config = XiaomiLanDevice(device.id, "192.0.2.1", token)

    @Test
    fun `local readings preserve card identity and expose native humidity and auto mode`() = runTest {
        val fake = Appliance(token)
        val client = XiaomiLanClient({ listOf(config) }, { fake }, { at })
        val read = client.read(device).getOrThrow()
        assertEquals(device.id, read.id)
        assertEquals(device.name, read.name)
        assertEquals(device.room, read.room)
        assertEquals(55.0, read.ranges.getValue("humidity").value)
        assertEquals(40.0, read.ranges.getValue("humidity").bounds?.min)
        assertEquals(80.0, read.ranges.getValue("humidity").bounds?.max)
        assertEquals("auto", read.modes.getValue("fan_speed").current)
        assertEquals(listOf("low", "medium", "high", "auto"), read.modes.getValue("fan_speed").available)
        assertEquals(42.0, read.properties.getValue("humidity").value)
        assertEquals(23.5, read.properties.getValue("temperature").value)
        assertTrue(read.onOff!!.isOn)
        assertTrue(fake.closed)
    }

    @Test
    fun `native target and auto mode writes use verified property identifiers`() = runTest {
        val requests = mutableListOf<JsonObject>()
        val client = XiaomiLanClient({ listOf(config.copy(deviceId = "test-device-id")) }, { Appliance(token, requests = requests) })
        client.setHumidity(device.id, 57.0).getOrThrow()
        client.setMode(device.id, "auto").getOrThrow()
        client.setOn(device.id, false).getOrThrow()
        assertTrue(requests.all { ((it["params"] as JsonArray).single() as JsonObject)["did"]!!.jsonPrimitive.content == "test-device-id" })
        assertEquals(listOf(6, 5, 1), requests.map { ((it["params"] as JsonArray).single() as JsonObject)["piid"]!!.jsonPrimitive.content.toInt() })
        assertEquals(listOf("57", "4", "false"), requests.map { ((it["params"] as JsonArray).single() as JsonObject)["value"]!!.jsonPrimitive.content })
    }

    @Test
    fun `invalid humidity or modes never open a socket`() = runTest {
        val client = XiaomiLanClient({ listOf(config) }, { error("Unexpected network access") })
        listOf(Double.NaN, Double.POSITIVE_INFINITY, 39.0, 81.0, 50.5).forEach {
            assertTrue(client.setHumidity(device.id, it).isFailure)
        }
        assertTrue(client.setMode(device.id, "turbo").isFailure)
        assertFalse(client.configured("unknown"))
    }

    @Test
    fun `device rejection and malformed state are failures rather than confirmed readings`() = runTest {
        val client = XiaomiLanClient({ listOf(config) }, { Appliance(token, failedProperty = true) })
        assertTrue(client.setHumidity(device.id, 55.0).isFailure)
        assertTrue(client.read(device).isFailure)
    }

    @Test
    fun `water shortage and a removed tank are fresh device state rather than read failures`() = runTest {
        val healthy = XiaomiLanClient({ listOf(config) }, { Appliance(token) }, { at }).read(device).getOrThrow()
        assertEquals("ok", healthy.events.getValue("fault").value)
        val dry = XiaomiLanClient({ listOf(config) }, { Appliance(token, fault = 1) }, { at }).read(device).getOrThrow()
        assertEquals("water_shortage", dry.events.getValue("fault").value)
        assertEquals(Reading.At(at), dry.events.getValue("fault").lastUpdated)
        assertTrue(dry.onOff!!.isOn)
        assertEquals(55.0, dry.ranges.getValue("humidity").value)
        val tankless = XiaomiLanClient({ listOf(config) }, { Appliance(token, fault = 2) }).read(device).getOrThrow()
        assertEquals("tank_removed", tankless.events.getValue("fault").value)
        val unknown = XiaomiLanClient({ listOf(config) }, { Appliance(token, fault = 9) }).read(device).getOrThrow()
        assertEquals("error", unknown.events.getValue("fault").value)
    }

    @Test
    fun `mismatched returned properties cannot become healthy readings`() = runTest {
        val wrong = XiaomiLanClient({ listOf(config) }, { Appliance(token, wrongProperty = true) })
        assertTrue(wrong.read(device).isFailure)
    }

    @Test
    fun `indicator and sound are read as switches when the humidifier reports them`() = runTest {
        val read = XiaomiLanClient({ listOf(config) }, { Appliance(token) }, { at }).read(device).getOrThrow()
        assertEquals(true, read.toggles.getValue("sound").isOn)
        assertEquals(false, read.toggles.getValue("indicator").isOn)
        assertEquals(Reading.At(at), read.toggles.getValue("indicator").lastUpdated)
    }

    @Test
    fun `unsupported indicator and sound stay absent without failing the read`() = runTest {
        val read = XiaomiLanClient({ listOf(config) }, { Appliance(token, extras = null) }).read(device).getOrThrow()
        assertTrue(read.toggles.isEmpty())
        assertEquals("ok", read.events.getValue("fault").value)
    }

    @Test
    fun `indicator and sound writes address their own specification services`() = runTest {
        val requests = mutableListOf<JsonObject>()
        val client = XiaomiLanClient({ listOf(config.copy(deviceId = "test-device-id")) }, { Appliance(token, requests = requests) })
        client.setToggle(device.id, "indicator", true).getOrThrow()
        client.setToggle(device.id, "sound", false).getOrThrow()
        val written = requests.map { (it["params"] as JsonArray).single().jsonObject }
        assertEquals(listOf(6 to 1, 5 to 1), written.map { it.getValue("siid").jsonPrimitive.int to it.getValue("piid").jsonPrimitive.int })
        assertEquals(listOf("true", "false"), written.map { it.getValue("value").jsonPrimitive.content })
        assertTrue(written.all { it.getValue("did").jsonPrimitive.content == "test-device-id" })
    }

    @Test
    fun `uptime comes from the unit's own seconds since boot`() = runTest {
        val requests = mutableListOf<JsonObject>()
        val client = XiaomiLanClient({ listOf(config) }, { Appliance(token, requests = requests, life = JsonPrimitive(70_848)) })
        assertEquals(70_848L, client.uptimeSeconds(device.id).getOrThrow())
        assertEquals("miIO.info", requests.single().getValue("method").jsonPrimitive.content)
    }

    @Test
    fun `a missing or malformed uptime is a failure rather than a restart`() = runTest {
        listOf(null, JsonPrimitive("soon"), JsonPrimitive(-1)).forEach { life ->
            val client = XiaomiLanClient({ listOf(config) }, { Appliance(token, life = life) })
            assertTrue(client.uptimeSeconds(device.id).isFailure)
        }
    }

    @Test
    fun `unknown switches never open a socket`() = runTest {
        val client = XiaomiLanClient({ listOf(config) }, { error("Unexpected network access") })
        assertTrue(client.setToggle(device.id, "child_lock", true).isFailure)
    }

    @Test
    fun `a lost write acknowledgement is not retried`() = runTest {
        val fake = Appliance(token, lostReply = true)
        val client = XiaomiLanClient({ listOf(config) }, { fake })
        assertTrue(client.setHumidity(device.id, 55.0).isFailure)
        assertEquals(1, fake.requestCount)
        assertTrue(fake.closed)
    }

    @Test
    fun `inventory remains available before a device read`() {
        val client = XiaomiLanClient({ listOf(config.copy(name = "Спальня", room = "Спальня")) })
        val tile = client.inventory().single()
        assertEquals(device.id, tile.id)
        assertEquals("Спальня", tile.name)
        assertEquals("Спальня", tile.room)
        assertEquals(null, tile.onOff)
        assertTrue(tile.ranges.isEmpty())
    }

    @Test
    fun `configuration rejects malformed entries and never prints tokens`() {
        val parsed = xiaomiLanDevices("""[{"id":"unit","host":"192.0.2.1","token":"$token"}]""")
        assertEquals(listOf(XiaomiLanDevice("unit", "192.0.2.1", token)), parsed)
        assertFalse(parsed.single().toString().contains(token))
        assertTrue(xiaomiLanDevices("not json").isEmpty())
        assertTrue(xiaomiLanDevices("""[{"id":"unit","host":"192.0.2.1","token":"bad"}]""").isEmpty())
    }

    private class Appliance(
        token: String,
        private val requests: MutableList<JsonObject> = mutableListOf(),
        private val failedProperty: Boolean = false,
        private val lostReply: Boolean = false,
        private val fault: Int = 0,
        private val wrongProperty: Boolean = false,
        /** Seconds since boot in the `miIO.info` reply; null omits the field. */
        private val life: JsonPrimitive? = JsonPrimitive(3_600),
        /** Indicator, sound and tank properties; null leaves them unsupported, as on an older firmware. */
        extras: Map<Pair<Int, Int>, JsonPrimitive>? = mapOf(5 to 1 to JsonPrimitive(true), 6 to 1 to JsonPrimitive(false), 7 to 1 to JsonPrimitive(false), 7 to 2 to JsonPrimitive(false)),
    ) : DatagramSocket(null as SocketAddress?) {
        private val protocol = XiaomiMiioProtocol(token)
        private val values = mapOf(
            2 to 1 to JsonPrimitive(true),
            2 to 2 to JsonPrimitive(fault),
            2 to 5 to JsonPrimitive(4),
            2 to 6 to JsonPrimitive(55),
            3 to 1 to JsonPrimitive(42),
            3 to 7 to JsonPrimitive(23.5),
        ) + extras.orEmpty()
        private var response = byteArrayOf()
        var closed = false
        var requestCount = 0

        override fun connect(address: SocketAddress) = Unit
        override fun send(packet: DatagramPacket) {
            val data = packet.data.copyOfRange(packet.offset, packet.offset + packet.length)
            if (data.size == 32) {
                response = protocol.encodePayload(7, 100, JsonObject(emptyMap())).copyOfRange(0, 32).also {
                    it[2] = 0
                    it[3] = 32
                }
            } else {
                val body = protocol.decode(data, 7)
                requests += body
                requestCount++
                val id = body.getValue("id")
                val requested = (body["params"] as JsonArray).map { it.jsonObject }
                val method = body.getValue("method").jsonPrimitive.content
                val result = if (method == "miIO.info") {
                    JsonObject(
                        buildMap {
                            put("fw_ver", JsonPrimitive("2.1.3"))
                            life?.let { put("life", it) }
                        },
                    )
                } else if (method == "get_properties") {
                    JsonArray(
                        requested.map { property ->
                            val service = property.getValue("siid").jsonPrimitive.int
                            val piid = property.getValue("piid").jsonPrimitive.int
                            val value = values[service to piid]
                            val code = when {
                                failedProperty -> -1
                                value == null -> -4003
                                else -> 0
                            }
                            JsonObject(
                                buildMap {
                                    put("did", property.getValue("did"))
                                    put("siid", JsonPrimitive(service))
                                    put("piid", JsonPrimitive(if (wrongProperty) 99 else piid))
                                    put("code", JsonPrimitive(code))
                                    if (code == 0) put("value", value!!)
                                },
                            )
                        },
                    )
                } else {
                    val property = requested.single()
                    JsonArray(listOf(JsonObject(mapOf("siid" to property.getValue("siid"), "piid" to property.getValue("piid"), "code" to JsonPrimitive(if (failedProperty) -1 else 0)))))
                }
                response = protocol.encodePayload(7, 100, JsonObject(mapOf("id" to id, "result" to result)))
            }
        }

        override fun receive(packet: DatagramPacket) {
            if (lostReply && requestCount > 0) throw SocketTimeoutException()
            response.copyInto(packet.data, packet.offset)
            packet.length = response.size
        }

        override fun close() {
            closed = true
            super.close()
        }
    }
}
