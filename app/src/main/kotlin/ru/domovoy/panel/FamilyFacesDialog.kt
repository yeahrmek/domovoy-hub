package ru.domovoy.panel

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.domovoy.integrations.domonap.FamilyFacesState
import ru.domovoy.integrations.domonap.familyName
import java.io.File

/** Reference photos for the log-only Domonap recogniser. See PanelKiosk.openFamilyFaces for access. */
@Composable
internal fun FamilyFacesDialog(
    state: FamilyFacesState,
    onTakePhoto: (String) -> Unit,
    onPickPhoto: (String) -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onDelete: (File) -> Unit,
    onDismiss: () -> Unit,
) {
    var newName by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<File?>(null) }
    val candidate = state.candidate
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Лица семьи") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                state.message?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
                when {
                    state.checking -> Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text("Проверяем фото")
                    }
                    candidate != null -> {
                        Text("Сохранить это фото для «${candidate.name}»?")
                        Photo(candidate.photo, 280.dp, "Новое фото: ${candidate.name}")
                    }
                    else -> {
                        Text("По этим фото панель узнаёт лица в видео Domonap и пишет результат в журнал. Дверь она не открывает. Фото остаются на планшете.")
                        state.members.forEach { member ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(member.name, style = MaterialTheme.typography.titleMedium)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    member.photos.forEachIndexed { index, photo ->
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Photo(photo, 112.dp, "${member.name}, фото ${index + 1}")
                                            val confirming = deleting == photo
                                            TextButton(
                                                onClick = {
                                                    if (confirming) onDelete(photo)
                                                    deleting = photo.takeUnless { confirming }
                                                },
                                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                                modifier = Modifier.heightIn(min = 64.dp),
                                            ) {
                                                Text(if (confirming) "Точно удалить?" else "Удалить")
                                            }
                                        }
                                    }
                                }
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    AddPhotoButton("Сфотографировать", member.name, onTakePhoto)
                                    AddPhotoButton("Выбрать фото", member.name, onPickPhoto)
                                }
                            }
                        }
                        Text("Новый человек", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            value = newName,
                            onValueChange = { newName = it },
                            label = { Text("Имя") },
                            supportingText = { Text("Буквы, цифры, пробел и дефис") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AddPhotoButton("Сфотографировать", familyName(newName), onTakePhoto)
                            AddPhotoButton("Выбрать фото", familyName(newName), onPickPhoto)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (candidate != null) {
                TextButton(
                    onClick = {
                        newName = ""
                        onSave()
                    },
                    modifier = Modifier.heightIn(min = 64.dp),
                ) { Text("Сохранить") }
            } else {
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 64.dp)) { Text("Закрыть") }
            }
        },
        dismissButton = {
            if (candidate != null) {
                TextButton(onClick = onDiscard, modifier = Modifier.heightIn(min = 64.dp)) { Text("Не сохранять") }
            }
        },
    )
}

/** The same labels repeat for every person, so a screen reader also hears whose photo it adds. */
@Composable
private fun AddPhotoButton(
    label: String,
    name: String?,
    onAdd: (String) -> Unit,
) {
    TextButton(
        onClick = { name?.let(onAdd) },
        enabled = name != null,
        modifier = Modifier.heightIn(min = 64.dp).semantics { name?.let { contentDescription = "$label: $it" } },
    ) {
        Text(label)
    }
}

/** Takes its full [size] while loading, so lists around it do not jump. */
@Composable
internal fun Photo(
    file: File,
    size: Dp,
    description: String,
    sampleSize: Int = 2,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val image by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sampleSize })?.asImageBitmap()
        }
    }
    Box(Modifier.size(size)) {
        image?.let {
            Image(it, description, Modifier.size(size).clip(RoundedCornerShape(12.dp)), contentScale = contentScale)
        }
    }
}
