package ru.domovoy.panel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.domovoy.R
import ru.domovoy.integrations.xiaomi.MiHomeNotification
import ru.domovoy.integrations.xiaomi.MiHomeNotificationStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Mi Home's active notifications inside its launcher card: one preview line with the count and the
 * newest text, opening a scrollable list. Messages stay labelled by their source, Mi Home.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MiHomeMessages(
    messages: List<MiHomeNotification>,
    status: MiHomeNotificationStatus,
    onOpenApp: (() -> Unit)? = null,
) {
    if (messages.isEmpty() && status == MiHomeNotificationStatus.Connected) return
    var expanded by remember { mutableStateOf(false) }
    val connectionMessage = when (status) {
        MiHomeNotificationStatus.AccessRequired -> "Mi Home: разрешите панели доступ к уведомлениям в настройках Android."
        MiHomeNotificationStatus.Connecting -> "Mi Home: подключаем уведомления…"
        MiHomeNotificationStatus.Disconnected -> "Связь с уведомлениями потеряна. Сообщения могут быть неактуальны."
        MiHomeNotificationStatus.Connected -> null
    }
    Column(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        messages.firstOrNull()?.let { newest ->
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = MIN_TOUCH)
                    .clickable(role = Role.Button, onClickLabel = "Прочитать уведомления Mi Home") { expanded = true },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(messageCount(messages.size), style = MaterialTheme.typography.labelMedium.copy(fontSize = 14.sp, lineHeight = 18.sp), color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(visible(newest.text).ifBlank { visible(newest.title) }, style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp, lineHeight = 18.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(painterResource(R.drawable.ic_arrow_down), contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        connectionMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp, lineHeight = 18.sp)) }
    }
    // Removing all messages also removes the list immediately, including during an intercom call.
    if (expanded && messages.isNotEmpty()) {
        ModalBottomSheet(
            onDismissRequest = { expanded = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.9f).padding(horizontal = 24.dp).testTag("mihome-sheet"),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Уведомления Mi Home", style = MaterialTheme.typography.titleLarge)
                            connectionMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                    itemsIndexed(messages, key = { _, message -> message.key }) { index, message ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            visible(message.title).takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
                            visible(message.text).takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                            Text(
                                Instant.ofEpochMilli(message.postedAt).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd.MM HH:mm")),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (onOpenApp != null) {
                        TextButton(
                            onClick = {
                                expanded = false
                                onOpenApp()
                            },
                            modifier = Modifier.heightIn(min = MIN_TOUCH),
                        ) { Text("Открыть Mi Home") }
                    }
                    TextButton(onClick = { expanded = false }, modifier = Modifier.heightIn(min = MIN_TOUCH)) { Text("Закрыть") }
                }
            }
        }
    }
}

/** Mi Home tags device identity in brackets, such as 【робот-пылесос-…】; the wall shows only the message. */
internal fun visible(text: String): String {
    var shown = text
    while (true) {
        val stripped = BRACKET_TAG.replace(shown, "")
        if (stripped == shown) break
        shown = stripped
    }
    return shown.lineSequence().map { it.trim().replace(INLINE_WHITESPACE, " ") }.filter { it.isNotBlank() }.joinToString("\n")
}

private val BRACKET_TAG = Regex("""\[[^\[\]]*]|【[^【】]*】""")
private val INLINE_WHITESPACE = Regex("""[ \t]+""")

private fun messageCount(count: Int): String = when {
    count % 100 in 11..14 -> "$count сообщений"
    count % 10 == 1 -> "$count сообщение"
    count % 10 in 2..4 -> "$count сообщения"
    else -> "$count сообщений"
}
