package ru.domovoy.integrations.xiaomi

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

const val MI_HOME_PACKAGE = "com.xiaomi.smarthome"

/** Mi Home's own text, not a claim about the current state of a particular device. */
data class MiHomeNotification(
    val key: String,
    val title: String,
    val text: String,
    val postedAt: Long,
    val packageName: String = MI_HOME_PACKAGE,
    val isGroupSummary: Boolean = false,
)

enum class MiHomeNotificationStatus {
    AccessRequired,
    Connecting,
    Connected,
    Disconnected,
}

/**
 * Tracks active messages from Mi Home. Dismissal hides a message on the panel only; the original
 * Android notification is never changed or cancelled.
 */
class MiHomeNotifications(private val maxNotifications: Int = 5) {
    private var dismissedPrefs: SharedPreferences? = null
    private val dismissed = linkedSetOf<String>()
    private val mutableNotifications = MutableStateFlow<List<MiHomeNotification>>(emptyList())
    val notifications: StateFlow<List<MiHomeNotification>> = mutableNotifications.asStateFlow()

    private val mutableStatus = MutableStateFlow(MiHomeNotificationStatus.AccessRequired)
    val status: StateFlow<MiHomeNotificationStatus> = mutableStatus.asStateFlow()

    init {
        require(maxNotifications > 0)
    }

    /** Attach the panel's encrypted preferences, including when the listener started first. */
    @Synchronized
    fun restoreDismissed(prefs: SharedPreferences) {
        dismissedPrefs = prefs
        val stored = prefs.getString(DISMISSED_MESSAGES, null).orEmpty().lineSequence().filter { it.isNotBlank() }.toList()
        val combined = (stored + dismissed).distinct().takeLast(MAX_DISMISSED_MESSAGES)
        dismissed.clear()
        dismissed.addAll(combined)
        mutableNotifications.value = mutableNotifications.value.filterNot { it.fingerprint() in dismissed }
        saveDismissed()
    }

    /** Hide this exact message locally; a subsequent update remains visible. */
    @Synchronized
    fun dismiss(message: MiHomeNotification) {
        if (message !in mutableNotifications.value) return
        dismissed.add(message.fingerprint())
        while (dismissed.size > MAX_DISMISSED_MESSAGES) dismissed.remove(dismissed.first())
        saveDismissed()
        mutableNotifications.value = mutableNotifications.value.filterNot { it == message }
    }

    private fun saveDismissed() {
        dismissedPrefs?.edit()?.putString(DISMISSED_MESSAGES, dismissed.joinToString("\n"))?.apply()
    }

    @Synchronized
    fun onPosted(notification: MiHomeNotification) {
        if (notification.packageName != MI_HOME_PACKAGE) return
        val visible = notification.visibleMessage()
        if (visible == null) {
            onRemoved(notification.key)
            return
        }
        mutableNotifications.value = newestMessages(mutableNotifications.value.filterNot { it.key == visible.key } + visible)
    }

    /** Removal means that Android no longer shows this message, not that a vacuum fault is fixed. */
    @Synchronized
    fun onRemoved(key: String) {
        mutableNotifications.value = mutableNotifications.value.filterNot { it.key == key }
    }

    @Synchronized
    fun onAccessChanged(granted: Boolean) {
        if (!granted) {
            mutableNotifications.value = emptyList()
            mutableStatus.value = MiHomeNotificationStatus.AccessRequired
        } else if (mutableStatus.value == MiHomeNotificationStatus.AccessRequired) {
            mutableStatus.value = MiHomeNotificationStatus.Connecting
        }
    }

    /** A complete successful snapshot replaces messages missed while the listener was disconnected. */
    @Synchronized
    fun onListenerConnected(activeSnapshot: List<MiHomeNotification>) {
        mutableNotifications.value = newestMessages(activeSnapshot.mapNotNull { it.visibleMessage() }.distinctBy { it.key })
        mutableStatus.value = MiHomeNotificationStatus.Connected
    }

    /** Retain the last messages, but let the interface identify them as no longer live. */
    @Synchronized
    fun onListenerDisconnected() {
        if (mutableStatus.value != MiHomeNotificationStatus.AccessRequired) {
            mutableStatus.value = MiHomeNotificationStatus.Disconnected
        }
    }

    private fun newestMessages(messages: List<MiHomeNotification>): List<MiHomeNotification> = messages.filterNot { it.fingerprint() in dismissed }.sortedByDescending { it.postedAt }.take(maxNotifications)

    private fun MiHomeNotification.visibleMessage(): MiHomeNotification? {
        if (packageName != MI_HOME_PACKAGE || isGroupSummary || (title.isBlank() && text.isBlank())) return null
        return copy(title = title.trim(), text = text.trim())
    }
}

private const val DISMISSED_MESSAGES = "xiaomi.notifications.dismissed"
private const val MAX_DISMISSED_MESSAGES = 100

/** Retain no message text or Android notification keys in the dismissal record. */
private fun MiHomeNotification.fingerprint(): String {
    val content = "${key.length}:$key:$postedAt:${title.length}:$title:$text"
    return MessageDigest.getInstance("SHA-256").digest(content.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

/** Shared by the existing notification listener and panel activity. */
val miHomeNotifications = MiHomeNotifications()
