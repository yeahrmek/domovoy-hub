package ru.domovoy.panel

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import ru.domovoy.integrations.domonap.CallFaceRecord
import ru.domovoy.integrations.domonap.CallPicture
import ru.domovoy.integrations.domonap.LoggedCall
import ru.domovoy.integrations.domonap.MATCHING_FRAMES
import ru.domovoy.integrations.domonap.MATCH_THRESHOLD
import ru.domovoy.integrations.domonap.RETENTION_DAYS
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the log-only recogniser saw in each Domonap call; null [calls] are still being read. */
@Composable
internal fun RecentCallsDialog(
    calls: Result<List<LoggedCall>>?,
    zone: ZoneId,
    onDismiss: () -> Unit,
) {
    var enlarged by remember { mutableStateOf<Pair<CallFaceRecord, CallPicture>?>(null) }
    val list = rememberLazyListState()
    val shown = enlarged
    AlertDialog(
        onDismissRequest = { if (enlarged != null) enlarged = null else onDismiss() },
        title = { Text(if (shown == null) "Недавние звонки" else "${callTime(shown.first, zone)}, кадр ${shown.second.frame + 1}") },
        text = {
            val logged = calls?.getOrNull()
            when {
                shown != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Photo(shown.second.file, 480.dp, pictureLabel(shown.second), sampleSize = 1, contentScale = ContentScale.Fit)
                    if (shown.second.isFace) Text(pictureLabel(shown.second))
                }
                calls == null -> CircularProgressIndicator()
                logged == null -> Text("Не удалось прочитать журнал звонков.", color = MaterialTheme.colorScheme.error)
                logged.isEmpty() -> Text("За последние $RETENTION_DAYS дней звонков в журнале нет.")
                else -> LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    item {
                        Text(
                            "Панель только записывает результат, дверь она не открывает. Человек узнан, если сходство не ниже $MATCH_THRESHOLD " +
                                "в $MATCHING_FRAMES разных кадрах и в кадре он один. Журнал хранится $RETENTION_DAYS дней.",
                        )
                    }
                    items(logged) { call -> Call(call, zone) { enlarged = call.record to it } }
                }
            }
        },
        confirmButton = {
            if (shown != null) {
                TextButton(onClick = { enlarged = null }, modifier = Modifier.heightIn(min = 64.dp)) { Text("К списку") }
            } else {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 64.dp)) { Text("Закрыть") }
            }
        },
    )
}

@Composable
private fun Call(
    call: LoggedCall,
    zone: ZoneId,
    onEnlarge: (CallPicture) -> Unit,
) {
    val record = call.record
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HorizontalDivider()
        val seconds = Duration.between(Instant.parse(record.startedAt), Instant.parse(record.endedAt)).seconds
        Text("${callTime(record, zone)} · $seconds с", style = MaterialTheme.typography.titleMedium)
        Text(callVerdict(record))
        Text("Кадров: ${record.frames}, с лицом: ${record.framesWithFace}")
        record.bestScores.entries.sortedByDescending { it.value }.forEach { (name, score) ->
            Text("$name: ${scoreText(score)}" + record.framesAboveThreshold[name]?.let { ", совпавших кадров: $it" }.orEmpty())
        }
        val failures = record.captureFailures.values.sum()
        if (failures > 0) Text("Ошибок: $failures", color = MaterialTheme.colorScheme.error)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(call.pictures) { picture ->
                Column(
                    Modifier.clickable(onClickLabel = "Увеличить") { onEnlarge(picture) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Photo(picture.file, 144.dp, pictureLabel(picture), contentScale = ContentScale.Fit, sampleSize = if (picture.isFace) 1 else 2)
                    Text(pictureLabel(picture), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private val CALL_TIME = DateTimeFormatter.ofPattern("dd.MM HH:mm")

private fun callTime(
    record: CallFaceRecord,
    zone: ZoneId,
) = Instant.parse(record.startedAt).atZone(zone).format(CALL_TIME)

private fun pictureLabel(picture: CallPicture) = when {
    !picture.isFace -> "Кадр ${picture.frame + 1}"
    else -> picture.match?.let { "${it.name}: ${scoreText(it.score)}" } ?: "Лицо"
}

private fun scoreText(score: Float) = String.format(Locale.ROOT, "%.2f", score)

internal fun callVerdict(record: CallFaceRecord): String = when {
    record.wouldOpenFor != null -> "Узнан: ${record.wouldOpenFor}"
    record.status == "gallery empty" -> "Нет фото семьи для сравнения"
    record.status == "models missing" -> "На планшете нет моделей распознавания лиц"
    record.status != "ok" -> "Модели распознавания не загрузились"
    record.frames == 0 -> "Кадров нет"
    record.framesWithFace == 0 -> "Лица не видно"
    record.maxFacesInFrame > 1 -> "В кадре было несколько лиц"
    else -> "Не узнан"
}
