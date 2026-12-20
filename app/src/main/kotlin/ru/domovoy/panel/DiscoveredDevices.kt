package ru.domovoy.panel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.domovoy.core.Device
import ru.domovoy.core.DeviceKind
import ru.domovoy.core.EventProperty
import ru.domovoy.core.Mode
import ru.domovoy.core.Reading
import ru.domovoy.core.Toggle
import ru.domovoy.integrations.xiaomi.XiaomiLanClient
import ru.domovoy.integrations.yandex.YandexClient
import java.time.Instant

/** Discovered devices expose readings, with advertised power, mode and toggle controls on allowlisted types. */
data class DiscoveredPanelState(
    val tiles: List<Device> = emptyList(),
    val error: String? = null,
    val lastPolledAt: Instant? = null,
    val pending: Set<String> = emptySet(),
    val commandErrors: Map<String, String> = emptyMap(),
    val localIds: Set<String> = emptySet(),
    val localPolledAt: Map<String, Instant> = emptyMap(),
    val readErrors: Map<String, String> = emptyMap(),
    val intercomGroups: Map<String, List<Device>> = emptyMap(),
    /** Setting changes per direct-connection humidifier, kept across panel restarts. */
    val settingsLogs: Map<String, HumidifierSettingsLog> = emptyMap(),
)

class DiscoveredDevices(
    private val client: YandexClient,
    private val xiaomi: XiaomiLanClient? = null,
    private val now: () -> Instant = Instant::now,
    private val logStore: HumidifierLogStore? = null,
    private val reread: suspend () -> Unit,
) {
    private val mutableState = MutableStateFlow(DiscoveredPanelState(settingsLogs = logStore?.load().orEmpty()))
    val state = mutableState.asStateFlow()
    private var yandexDevices = emptyList<Device>()
    private var localInventory = emptyList<Device>()
    private val localReadings = mutableMapOf<String, Device>()

    /** Local devices are polled independently of Yandex and retain their existing card identities. */
    suspend fun refreshLocal(): Boolean = coroutineScope {
        val inventory = try {
            xiaomi?.inventory().orEmpty()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            mutableState.value = mutableState.value.copy(
                readErrors = mutableState.value.readErrors + localInventory.associate { it.id to "Не удалось прочитать настройки увлажнителя" },
            )
            render()
            return@coroutineScope false
        }
        localInventory = inventory
        val ids = inventory.map { it.id }.toSet()
        localReadings.keys.retainAll(ids)
        mutableState.value = mutableState.value.copy(localIds = ids)
        render()
        inventory.map { base -> async { readLocal(base).also { if (it) restoreAfterRestart(base.id) } } }.awaitAll().all { it }
    }

    private suspend fun readLocal(base: Device, fromPanel: Boolean = false, restored: Boolean = false): Boolean {
        val local = requireNotNull(xiaomi)
        val result = local.read(base)
        result.onSuccess { device ->
            localReadings[base.id] = device
            // Uptime only tells a restart apart; without it the settings are still logged.
            val uptime = local.uptimeSeconds(base.id).getOrNull()
            val at = now()
            val logs = mutableState.value.settingsLogs.let { it + (base.id to it[base.id].observe(device, uptime, at, fromPanel, restored)) }
            logStore?.save(logs)
            mutableState.value = mutableState.value.copy(
                localPolledAt = mutableState.value.localPolledAt + (base.id to at),
                readErrors = mutableState.value.readErrors - base.id,
                settingsLogs = logs,
            )
        }.onFailure { failure ->
            mutableState.value = mutableState.value.copy(readErrors = mutableState.value.readErrors + (base.id to failure.describe()))
        }
        render()
        return result.isSuccess
    }

    private fun render() {
        val inventory = localInventory
        val bases = (yandexDevices + inventory.filter { local -> yandexDevices.none { it.id == local.id } })
        val devices = bases.map { base ->
            localReadings[base.id]?.copy(name = base.name, room = base.room) ?: base
        }
        val discovered = combineSwitchButtons(devices.filter { it.kind == DeviceKind.Other })
        val groups = intercomGroups(discovered)
        val groupedIds = groups.values.flatten().map { it.id }.toSet()
        mutableState.value = mutableState.value.copy(
            tiles = discovered.filter { it.id !in groupedIds } + groups.map { (id, entries) -> intercomCard(id, entries) },
            intercomGroups = groups,
        )
    }

    fun show(devices: List<Device>, polledAt: Instant) {
        yandexDevices = devices
        mutableState.value = mutableState.value.copy(error = null, lastPolledAt = polledAt)
        render()
    }

    fun showFailure(reason: String) {
        mutableState.value = mutableState.value.copy(error = reason)
    }

    suspend fun toggle(id: String) {
        if (id in mutableState.value.pending) return
        val tile = mutableState.value.tiles.firstOrNull { it.id == id } ?: return
        if (!canTogglePower(tile)) return
        command(id) {
            if (xiaomi?.configured(id) == true) xiaomi.setOn(id, tile.onOff?.isOn != true) else client.setOn(id, on = tile.onOff?.isOn != true)
        }
    }

    suspend fun setMode(
        id: String,
        instance: String,
        value: String,
    ) {
        if (id in mutableState.value.pending) return
        val tile = mutableState.value.tiles.firstOrNull { it.id == id } ?: return
        if (tile.vendorType !in CONTROLLABLE) return
        if (value !in discoveredModes(tile)[instance]?.available.orEmpty()) {
            mutableState.value = mutableState.value.copy(
                commandErrors = mutableState.value.commandErrors + (id to "Режим недоступен"),
            )
            return
        }
        command(id) {
            if (xiaomi?.configured(id) == true) xiaomi.setMode(id, value) else client.setMode(id, instance, value)
        }
    }

    /**
     * Sends only a toggle this device advertised. A humidifier's indicator and sound exist only on the
     * direct connection; other local Xiaomi devices have no toggles.
     */
    suspend fun setToggle(
        id: String,
        instance: String,
        on: Boolean,
    ) {
        if (id in mutableState.value.pending) return
        val tile = mutableState.value.tiles.firstOrNull { it.id == id } ?: return
        val local = xiaomi?.configured(id) == true
        if (tile.vendorType == HUMIDIFIER) {
            if (instance !in discoveredToggles(tile) || !local) {
                mutableState.value = mutableState.value.copy(commandErrors = mutableState.value.commandErrors + (id to "Переключатель недоступен"))
                return
            }
            command(id) { requireNotNull(xiaomi).setToggle(id, instance, on) }
        } else {
            if (instance !in discoveredToggles(tile) || local) return
            command(id) { client.setToggle(id, instance, on) }
        }
    }

    suspend fun setHumidity(id: String, percent: Double) {
        if (id in mutableState.value.pending) return
        val tile = mutableState.value.tiles.firstOrNull { it.id == id } ?: return
        val bounds = tile.ranges["humidity"]?.bounds ?: return
        if (id !in mutableState.value.localIds) return
        if (!percent.isFinite()) {
            mutableState.value = mutableState.value.copy(commandErrors = mutableState.value.commandErrors + (id to "Некорректная влажность"))
            return
        }
        command(id) {
            val local = requireNotNull(xiaomi)
            val target = local.setHumidity(id, bounds.snap(percent))
            if (target.isSuccess && tile.modes["fan_speed"]?.current != "auto") local.setMode(id, "auto") else target
        }
    }

    /** Writes back the settings a restart wiped, within an hour of seeing the restart. */
    private suspend fun restoreAfterRestart(id: String) {
        val log = mutableState.value.settingsLogs[id]
        val since = log?.restoreSinceMillis
        if (log == null || since == null || log.restore.isEmpty() || id in mutableState.value.pending) return
        if (now().toEpochMilli() - since > RESTORE_WINDOW_MILLIS) {
            val logs = mutableState.value.settingsLogs + (id to log.copy(restore = emptyMap(), restoreSinceMillis = null))
            logStore?.save(logs)
            mutableState.value = mutableState.value.copy(settingsLogs = logs)
            return
        }
        val local = requireNotNull(xiaomi)
        command(id, restored = true, failure = "Не удалось вернуть настройки после перезапуска") {
            log.restore.entries.fold(Result.success(Unit)) { written, (setting, value) ->
                written.mapCatching {
                    when (setting) {
                        "target" -> local.setHumidity(id, value.toDouble())
                        else -> local.setToggle(id, setting, value.toBoolean())
                    }.getOrThrow()
                }
            }
        }
    }

    private suspend fun command(
        id: String,
        restored: Boolean = false,
        failure: String? = null,
        action: suspend () -> Result<Unit>,
    ) {
        mutableState.value = mutableState.value.copy(
            pending = mutableState.value.pending + id,
            commandErrors = mutableState.value.commandErrors - id,
        )
        try {
            action().getOrThrow()
            if (xiaomi?.configured(id) == true) {
                val tile = mutableState.value.tiles.first { it.id == id }
                check(readLocal(tile, fromPanel = !restored, restored = restored)) { "Не удалось подтвердить состояние увлажнителя" }
            } else {
                reread()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            mutableState.value = mutableState.value.copy(commandErrors = mutableState.value.commandErrors + (id to (failure ?: error.describe())))
        } finally {
            mutableState.value = mutableState.value.copy(pending = mutableState.value.pending - id)
        }
    }
}

/**
 * Discovered types whose advertised power, modes and toggles the panel offers. Locks, intercom
 * entries, the vacuum (a Mi Home launcher), speakers and the TV station stay read-only.
 */
private val CONTROLLABLE = setOf(
    "devices.types.socket",
    "devices.types.humidifier",
    "devices.types.switch",
    "devices.types.ventilation.fan",
    "devices.types.media_device.tv",
)

internal fun canTogglePower(tile: Device): Boolean = tile.vendorType in CONTROLLABLE && tile.onOff != null

/** Advertised modes with at least one value; the humidifier's local client drives only `fan_speed`. */
internal fun discoveredModes(tile: Device): Map<String, Mode> = if (tile.vendorType in CONTROLLABLE) {
    tile.modes.filter { (instance, mode) ->
        mode.available.isNotEmpty() && (instance == "fan_speed" || tile.vendorType != "devices.types.humidifier")
    }
} else {
    emptyMap()
}

private const val HUMIDIFIER = "devices.types.humidifier"

/** Advertised toggles; a humidifier offers only the indicator and sound read over the direct connection. */
internal fun discoveredToggles(tile: Device): Map<String, Toggle> = when (tile.vendorType) {
    HUMIDIFIER -> tile.toggles.filterKeys { it == "indicator" || it == "sound" }
    in CONTROLLABLE -> tile.toggles
    else -> emptyMap()
}

/** The wardrobe switch drives its room's light; ambiguous inventories never choose an arbitrary lamp. */
internal fun switchLight(tile: Device, lights: List<BulbTileState>): BulbTileState? {
    if (tile.vendorType != "devices.types.switch" || tile.room != "Гардероб" || "upper_button" !in tile.events || "lower_button" !in tile.events) return null
    return lights.singleOrNull { it.room == tile.room }
}

/** These two wardrobe endpoints belong to one wireless switch, with a shared battery on its lower endpoint. */
internal fun combineSwitchButtons(devices: List<Device>): List<Device> {
    val candidates = devices.filter { it.vendorType == "devices.types.switch" && it.room == "Гардероб" && it.onOff == null }
    val upper = candidates.singleOrNull { it.name == "Верхняя кнопка" } ?: return devices
    val lower = candidates.singleOrNull { it.name == "Нижняя кнопка" } ?: return devices
    val combined = lower.copy(
        name = "Выключатель",
        properties = upper.properties + lower.properties,
        events = upper.events.mapKeys { "upper_${it.key}" } + lower.events.mapKeys { "lower_${it.key}" } + mapOf(
            "upper_button" to (upper.events["button"] ?: EventProperty(null, Reading.Never)),
            "lower_button" to (lower.events["button"] ?: EventProperty(null, Reading.Never)),
        ),
    )
    return devices.filterNot { it.id == upper.id }.map { if (it.id == lower.id) combined else it }
}
