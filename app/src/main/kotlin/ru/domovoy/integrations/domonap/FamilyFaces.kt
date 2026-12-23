package ru.domovoy.integrations.domonap

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

private val PHOTO_EXTENSIONS = setOf("jpg", "jpeg", "png")
private val NAME = Regex("""[\p{L}\p{N}][\p{L}\p{N} \-]{0,29}""")

/** Below this the 112 px recogniser crop would be enlarged rather than reduced. */
private const val MIN_FACE_PX = 112
private const val PHOTO_SIZE = 1280

data class FamilyMember(
    val name: String,
    val photos: List<File>,
)

/** The trimmed name, or null when it cannot safely name a folder and a crop file. */
fun familyName(input: String): String? = input.trim().takeIf(NAME::matches)

/** Reference photos in family/<name>/, the folder the call recogniser reads. */
class FamilyAlbum(
    facesDir: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val family = File(facesDir, "family")

    fun members(): List<FamilyMember> = family.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }.map { person ->
        FamilyMember(person.name, person.listFiles().orEmpty().filter { it.extension.lowercase() in PHOTO_EXTENSIONS }.sortedBy { it.name })
    }

    fun add(
        name: String,
        photo: File,
    ) {
        val person = File(family, requireNotNull(familyName(name)))
        val target = File(person, "${now()}.jpg")
        // The recogniser may list the folder at any moment, so a half-written photo keeps another extension.
        val partial = File(person, "${target.name}.tmp")
        person.mkdirs()
        photo.copyTo(partial, overwrite = true)
        check(partial.renameTo(target)) { "photo was not stored" }
    }

    fun delete(photo: File) {
        check(photo.delete()) { "photo was not deleted" }
        photo.parentFile?.takeIf { it.listFiles().isNullOrEmpty() }?.delete()
    }
}

sealed interface PhotoCheck {
    /** [photo] is an upright copy without the original's metadata. */
    data class Ready(
        val photo: File,
    ) : PhotoCheck

    data class Rejected(
        val reason: String,
    ) : PhotoCheck
}

data class FamilyFacesState(
    val members: List<FamilyMember> = emptyList(),
    val checking: Boolean = false,
    val candidate: FacePhoto? = null,
    val message: String? = null,
)

data class FacePhoto(
    val name: String,
    val photo: File,
)

/** Enrolment for the log-only recogniser: check a new photo, then store it once it is confirmed. */
class FamilyFaces(
    private val album: FamilyAlbum,
    private val check: suspend (File) -> PhotoCheck,
) {
    private val mutableState = MutableStateFlow(FamilyFacesState())
    val state = mutableState.asStateFlow()

    fun open() {
        discard()
        mutableState.value = FamilyFacesState(members = album.members())
    }

    /** Checks [capture] after [fetch] has filled it, and always deletes it. */
    suspend fun review(
        name: String,
        capture: File,
        fetch: suspend (File) -> Unit = {},
    ) {
        discard()
        mutableState.value = state.value.copy(checking = true, message = null)
        val result = try {
            fetch(capture)
            // The check cannot be interrupted, so wait for the copy it writes and remove it below.
            withContext(NonCancellable) { check(capture) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            PhotoCheck.Rejected("Не удалось проверить фото. Попробуйте ещё раз.")
        } finally {
            capture.delete()
            mutableState.value = state.value.copy(checking = false)
        }
        if (!currentCoroutineContext().isActive && result is PhotoCheck.Ready) result.photo.delete()
        currentCoroutineContext().ensureActive()
        mutableState.value = when (result) {
            is PhotoCheck.Ready -> state.value.copy(candidate = FacePhoto(name, result.photo))
            is PhotoCheck.Rejected -> state.value.copy(message = result.reason)
        }
    }

    fun save() {
        val candidate = state.value.candidate ?: return
        change("Не удалось сохранить фото.") {
            album.add(candidate.name, candidate.photo)
            discard()
        }
    }

    fun discard() {
        state.value.candidate?.photo?.delete()
        mutableState.value = state.value.copy(candidate = null)
    }

    fun delete(photo: File) = change("Не удалось удалить фото.") { album.delete(photo) }

    fun report(message: String) {
        mutableState.value = state.value.copy(message = message)
    }

    private fun change(
        failure: String,
        action: () -> Unit,
    ) {
        val message = runCatching(action).fold({ null }, { failure })
        mutableState.value = state.value.copy(members = album.members(), message = message)
    }
}

/** Why a reference photo is unusable, or null when it shows one large enough face. */
fun photoProblem(faces: List<DetectedFace>): String? = when {
    faces.isEmpty() -> "Лицо не найдено. Снимите лицо прямо, при хорошем свете."
    faces.size > 1 -> "На фото несколько лиц. В кадре должен быть один человек."
    faces.single().width < MIN_FACE_PX -> "Лицо слишком мелкое. Подойдите ближе к камере."
    else -> null
}

/** Decodes upright (ImageDecoder applies the stored rotation), checks the face and writes [output]. */
@RequiresApi(Build.VERSION_CODES.P)
fun checkFamilyPhoto(
    capture: File,
    modelsDir: File,
    output: File,
): PhotoCheck {
    val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(capture)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetSampleSize((maxOf(info.size.width, info.size.height) / PHOTO_SIZE).coerceAtLeast(1))
    }
    try {
        val models = FaceModels.load(modelsDir) ?: return PhotoCheck.Rejected("На планшете нет моделей распознавания лиц.")
        models.use { photoProblem(it.detect(image)) }?.let { return PhotoCheck.Rejected(it) }
        output.parentFile?.mkdirs()
        output.outputStream().use { check(image.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
        return PhotoCheck.Ready(output)
    } finally {
        image.recycle()
    }
}
