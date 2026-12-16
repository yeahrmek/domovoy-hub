package ru.domovoy.panel

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.domovoy.R

/** The grid uses compact summaries; expanded groups and sheets retain full controls. */
internal val LocalCompactPanelCard = staticCompositionLocalOf { false }

/** A device picture, a quick action and two short identity lines at the reference app's scale. */
@Composable
internal fun CompactDeviceCard(
    anatomy: TileAnatomy,
    paint: TilePaint,
    onOpen: (() -> Unit)?,
    modifier: Modifier = Modifier,
    pending: Boolean = false,
    problem: String? = null,
    showRoom: Boolean = true,
    expanded: Boolean? = null,
    toggle: @Composable () -> Unit = {},
    content: @Composable () -> Unit = {},
) {
    val failure = problem ?: anatomy.detail.takeIf { paint.groupFailing || paint.mood == TileMood.Failing }
    val outer = modifier.fillMaxWidth().padding(4.dp).semantics {
        stateDescription = listOfNotNull(expanded?.let { if (it) "Развёрнуто" else "Свёрнуто" }, failure, anatomy.status.takeIf { it.isNotBlank() }).joinToString(". ")
    }
    val body: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 116.dp).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(Modifier.fillMaxWidth().heightIn(min = MIN_TOUCH)) {
                TileArt(anatomy.art, if (failure != null || pending) TileMood.Unknown else paint.mood, Modifier.size(56.dp).testTag("device-art").align(Alignment.CenterStart))
                Box(Modifier.align(Alignment.TopEnd)) { toggle() }
            }
            Text(anatomy.name, style = MaterialTheme.typography.titleSmall.copy(fontSize = 16.sp, lineHeight = 20.sp), fontWeight = FontWeight.Medium)
            if (showRoom && anatomy.room != null) {
                Text(anatomy.room, style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp, lineHeight = 18.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (anatomy.promoted != null) {
                Text(cardText(anatomy.promoted), style = MaterialTheme.typography.labelMedium.copy(fontSize = 16.sp, lineHeight = 20.sp))
            }
            if (pending || failure != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (failure != null && !pending) Icon(painterResource(R.drawable.ic_wifi_off), contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                    Text(
                        if (pending) "Ждём…" else failure?.takeIf { it.length <= 40 } ?: "Нет связи",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp, lineHeight = 18.sp),
                        color = if (pending) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            if (!pending && failure == null && anatomy.status.isNotBlank() && anatomy.status != "Открыть") {
                Text(cardText(anatomy.status), style = MaterialTheme.typography.bodySmall.copy(fontSize = 14.sp, lineHeight = 18.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer, contentColor = MaterialTheme.colorScheme.onSurface)
    if (onOpen != null) {
        Card(onClick = onOpen, modifier = outer, shape = RoundedCornerShape(16.dp), colors = colors) { body() }
    } else {
        Card(modifier = outer, shape = RoundedCornerShape(16.dp), colors = colors) { body() }
    }
}
