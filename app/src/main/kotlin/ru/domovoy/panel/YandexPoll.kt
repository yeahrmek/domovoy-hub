package ru.domovoy.panel

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import ru.domovoy.integrations.xiaomi.XiaomiLanClient
import ru.domovoy.integrations.yandex.YandexClient
import java.time.Instant

data class DeviceRefreshState(
    val refreshing: Boolean = false,
    val updated: Boolean = false,
    val error: String? = null,
)

/**
 * The panel's one read of the Yandex house.
 *
 * `GET /v1.0/user/info` returns every device of every household in one body, so a call per tile
 * group was the same request sent three times — and it grew by one with every tile type added.
 * Yandex publishes no rate limit for this endpoint (docs/yandex.md), which is a reason to send
 * fewer calls rather than a licence to send more.
 *
 * What is shared is the fetch. Each group still holds its own tiles, its own error and its own
 * ages: the bulb, the curtain and the air conditioner were read at different times — 81 days apart
 * on ac-01 alone, and never at all on the two strips — and one "last read" for the whole panel
 * would be a lie about most of them.
 *
 * The shared [polling] schedule pauses in the background and during intercom calls.
 */
class YandexPoll(
    private val client: YandexClient,
    xiaomi: XiaomiLanClient? = null,
    humidifierLog: HumidifierLogStore? = null,
    /**
     * The panel's clock, and the only reason this class has one: a group is stale when nothing has
     * *read* it lately, and the read is what happens here. Injectable so a test can say when.
     */
    private val now: () -> Instant = Instant::now,
) {
    // Each group re-reads through this poller after an action, so a toggle costs one shared read
    // rather than one per group. The lambda is not evaluated until then, when `this` is built.
    val bulbs = BulbTiles(client) { polling.refresh(force = true) }
    val curtains = CurtainTiles(client) { polling.refresh(force = true) }
    val acs = AcTiles(client) { polling.refresh(force = true) }
    val strips = LightStripTiles(client) { polling.refresh(force = true) }
    val discovered = DiscoveredDevices(client, xiaomi, now, humidifierLog) { polling.refresh(force = true) }
    val polling = AdaptivePolling(now = now) { readOnce() }
    private val mutableRefreshState = MutableStateFlow(DeviceRefreshState())
    val refreshState = mutableRefreshState.asStateFlow()

    suspend fun refresh() = polling.refresh()

    /** Explicit discovery bypasses the polling delay and replaces the inventory on success. */
    suspend fun refreshDevices() {
        if (mutableRefreshState.value.refreshing) return
        mutableRefreshState.value = DeviceRefreshState(refreshing = true)
        try {
            mutableRefreshState.value = when (polling.refresh(force = true)) {
                true -> DeviceRefreshState(updated = true)
                false -> DeviceRefreshState(error = bulbs.state.value.error)
                null -> DeviceRefreshState()
            }
        } finally {
            mutableRefreshState.value = mutableRefreshState.value.copy(refreshing = false)
        }
    }

    /**
     * Reads the house once and hands the same answer to every group. On failure every group goes
     * into its error state at once — one call failed, so nothing on the panel is being updated,
     * and a tile that kept quiet about it would be showing a stale value as a current one.
     *
     * A refresh that got through stamps every group with the moment it did. That is the panel's
     * only record of when it last managed to read: the ages on the tiles are Yandex's
     * `last_updated`, which say when a device reported and not whether anyone is still listening.
     */
    private suspend fun readOnce(): Boolean {
        val result = client
            .devices()
            .onSuccess { devices ->
                val polledAt = now()
                bulbs.show(devices, polledAt)
                curtains.show(devices, polledAt)
                acs.show(devices, polledAt)
                strips.show(devices, polledAt)
                discovered.show(devices, polledAt)
            }
            .onFailure { failure ->
                val reason = failure.describe()
                bulbs.showFailure(reason)
                curtains.showFailure(reason)
                acs.showFailure(reason)
                strips.showFailure(reason)
                discovered.showFailure(reason)
            }
        return result.isSuccess
    }
}
