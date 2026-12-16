package ru.domovoy.panel

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.jupiter.api.Test
import ru.domovoy.core.Mode
import ru.domovoy.core.Reading
import ru.domovoy.core.Toggle
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The recorded relay switch, fan and TV live in other households; these tests move them into the flat. */
class DiscoveredControlsTest {
    @Test
    fun `allowlisted discovered devices offer exactly the power modes and toggles they advertise`() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(body = movedIntoFlat("switch-02", "fan-01", "tv-02")))
            val poll = YandexPoll(server.yandexClient()) { Flat.NOW }
            poll.refresh()
            val tiles = poll.discovered.state.value.tiles.associateBy { it.id }

            val chandelier = sheet(tiles.getValue("switch-02"), Flat.NOW, null)
            assertEquals(setOf(SheetAction.Power), chandelier.actions)

            val fan = sheet(tiles.getValue("fan-01"), Flat.NOW, null)
            assertEquals(setOf(SheetAction.Power, SheetAction.Mode, SheetAction.Toggle), fan.actions)
            assertEquals(listOf("low", "medium", "high", "turbo"), fan.modes.getValue("fan_speed").available)
            assertEquals("high", fan.modes.getValue("fan_speed").current)
            assertEquals(setOf("oscillation"), fan.toggles.keys)
            assertEquals(true, fan.toggles.getValue("oscillation").isOn)

            val tv = sheet(tiles.getValue("tv-02"), Flat.NOW, null)
            assertEquals(setOf(SheetAction.Power, SheetAction.Toggle), tv.actions)
            assertEquals(setOf("mute"), tv.toggles.keys)
            assertEquals(null, tv.level)
        }
    }

    @Test
    fun `the flat's vacuum and TV station stay read-only although they advertise writes`() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(body = yandexFixture()))
            val poll = YandexPoll(server.yandexClient()) { Flat.NOW }
            poll.refresh()
            val tiles = poll.discovered.state.value.tiles.associateBy { it.id }

            listOf("vacuum-01", "tv-01").forEach { id ->
                val sheet = sheet(tiles.getValue(id), Flat.NOW, null)
                assertEquals(emptySet(), sheet.actions, id)
                assertTrue(sheet.modes.isEmpty() && sheet.toggles.isEmpty(), id)
            }
        }
    }

    @Test
    fun `a fan toggle posts the advertised instance and confirms with a fresh read`() = runTest {
        MockWebServer().use { server ->
            server.start()
            val fixture = movedIntoFlat("fan-01")
            server.enqueue(MockResponse(body = fixture))
            val poll = YandexPoll(server.yandexClient()) { Flat.NOW }
            poll.refresh()
            server.enqueue(MockResponse(body = """{"status":"ok"}"""))
            server.enqueue(MockResponse(body = fixture))

            poll.discovered.setToggle("fan-01", "oscillation", false)

            assertEquals(3, server.requestCount)
            server.takeRequest()
            val state = sentYandexAction(server.takeRequest().body?.utf8(), "fan-01", "devices.capabilities.toggle")
            assertEquals("oscillation", state["instance"]!!.jsonPrimitive.content)
            assertEquals("false", state["value"]!!.jsonPrimitive.content)
            assertEquals("/v1.0/user/info", server.takeRequest().target)
            assertTrue(poll.discovered.state.value.pending.isEmpty())
        }
    }

    @Test
    fun `a fan speed must be one the fan advertised`() = runTest {
        MockWebServer().use { server ->
            server.start()
            val fixture = movedIntoFlat("fan-01")
            server.enqueue(MockResponse(body = fixture))
            val poll = YandexPoll(server.yandexClient()) { Flat.NOW }
            poll.refresh()

            poll.discovered.setMode("fan-01", "fan_speed", "auto")
            assertEquals(1, server.requestCount)
            assertEquals("Режим недоступен", poll.discovered.state.value.commandErrors["fan-01"])

            server.enqueue(MockResponse(body = """{"status":"ok"}"""))
            server.enqueue(MockResponse(body = fixture))
            poll.discovered.setMode("fan-01", "fan_speed", "low")
            server.takeRequest()
            val state = sentYandexAction(server.takeRequest().body?.utf8(), "fan-01", "devices.capabilities.mode")
            assertEquals("fan_speed", state["instance"]!!.jsonPrimitive.content)
            assertEquals("low", state["value"]!!.jsonPrimitive.content)
            assertTrue(poll.discovered.state.value.commandErrors.isEmpty())
        }
    }

    @Test
    fun `locks entry relays and the vacuum never send writes even when they advertise every capability`() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(body = movedIntoFlat("fan-01")))
            val fan = server.yandexClient().devices().getOrThrow().single { it.id == "fan-01" }
            val discovered = DiscoveredDevices(server.yandexClient()) { error("Read-only devices must not reread") }
            val reading = Reading.At(Flat.NOW)
            val readOnly = listOf(
                "devices.types.openable.door_lock",
                "devices.types.openable",
                "devices.types.vacuum_cleaner",
                "devices.types.media_device.tv.yandex.magritte",
            ).mapIndexed { index, type ->
                fan.copy(
                    id = "read-only-$index",
                    vendorType = type,
                    modes = mapOf("thermostat" to Mode("closed", listOf("open"), reading)),
                    toggles = mapOf("controls_locked" to Toggle(true, reading)),
                )
            }
            discovered.show(readOnly, Flat.NOW)

            readOnly.forEach { device ->
                discovered.toggle(device.id)
                discovered.setMode(device.id, "thermostat", "open")
                discovered.setToggle(device.id, "controls_locked", false)
                assertEquals(emptySet(), sheet(device, Flat.NOW, null).actions, device.vendorType)
            }

            assertEquals(1, server.requestCount)
            assertTrue(discovered.state.value.pending.isEmpty())
            assertTrue(discovered.state.value.commandErrors.isEmpty())
        }
    }

    @Test
    fun `a toggle the device did not advertise is never sent`() = runTest {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(body = movedIntoFlat("tv-02")))
            val poll = YandexPoll(server.yandexClient()) { Flat.NOW }
            poll.refresh()

            poll.discovered.setToggle("tv-02", "oscillation", true)

            assertEquals(1, server.requestCount)
            assertTrue(poll.discovered.state.value.pending.isEmpty())
        }
    }
}

/** Move recorded devices from other households into the test client's household, capabilities unchanged. */
private fun movedIntoFlat(vararg ids: String): String {
    val root = Json.parseToJsonElement(yandexFixture()).jsonObject
    val devices = root.getValue("devices").jsonArray.map { device ->
        val data = device.jsonObject
        if (data["id"]?.jsonPrimitive?.content in ids) JsonObject(data + ("household_id" to JsonPrimitive("household-flat"))) else device
    }
    return JsonObject(root + ("devices" to JsonArray(devices))).toString()
}
