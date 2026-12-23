package ru.domovoy.integrations.domonap

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.os.Process
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

private const val MAX_FRAMES = 90

/**
 * Log-only face recogniser for Domonap calls. While a call notification is up it screenshots the
 * screen, matches faces against family photos and appends one record per call to faces/calls.jsonl.
 * It takes frames as fast as it can analyse them, slowing down after a confident match. Frames, crops and per-frame timings go to the call's folder so the
 * call can be re-scored offline later. It never opens the door, draws nothing and does not touch the call.
 * Files live in the app's external files dir so adb can reach them on release builds.
 */
class DomonapFaceService : AccessibilityService() {
    // One low-priority thread: recognition must never starve Domonap's video and audio.
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, "domonap-faces")
    }
    private val scope = CoroutineScope(SupervisorJob() + worker.asCoroutineDispatcher())

    override fun onServiceConnected() {
        // takeScreenshot needs Android 11; the wall tablet runs 13.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val dir = getExternalFilesDir("faces") ?: return
        val log = FaceLog(dir, Instant::now)
        val photos = FamilyPhotos(dir)
        scope.launch {
            runCatching { log.purge() }
            domonapCalls.state.collectLatest { state ->
                if (state == CallState.Active) watchCall(dir, log, photos)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun watchCall(
        dir: File,
        log: FaceLog,
        photos: FamilyPhotos,
    ) {
        val started = Instant.now()
        val call = CallFaces(started)
        var status = "ok"
        try {
            val models = runCatching { FaceModels.load(File(dir, "models")) }
                .onFailure { status = "models failed: ${it.javaClass.simpleName}" }
                .getOrNull()
            if (models == null) {
                if (status == "ok") status = "models missing"
                awaitCancellation()
            }
            models.use {
                val gallery = runCatching { photos.gallery(models) }.getOrElse { FamilyGallery(emptyMap()) }
                if (gallery.isEmpty) status = "gallery empty"
                val callDir = log.cropsDir(started)
                fun logFrame(record: FrameRecord) = runCatching { log.appendFrame(started, record) }
                repeat(MAX_FRAMES) { frame ->
                    val atMs = Duration.between(started, Instant.now()).toMillis()
                    val shotAt = System.nanoTime()
                    val image = try {
                        screenshot()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: IllegalStateException) {
                        call.addFailure(e.message.orEmpty())
                        logFrame(frameRecord(frame, atMs, elapsedMs(shotAt), analysisMs = 0, error = e.message.orEmpty()))
                        null
                    }
                    if (image != null) {
                        val captureMs = elapsedMs(shotAt)
                        saveFrame(image, File(callDir, "frame-$frame.jpg"))
                        val analysedAt = System.nanoTime()
                        runCatching { analyse(models, gallery, image, File(callDir, frame.toString())) }
                            .onSuccess { faces ->
                                call.addFrame(faces.map { it.second })
                                logFrame(frameRecord(frame, atMs, captureMs, elapsedMs(analysedAt), faces.map { (face, seen) -> face to seen.match }))
                            }.onFailure {
                                val reason = "analysis: ${it.javaClass.simpleName}"
                                call.addFailure(reason)
                                logFrame(frameRecord(frame, atMs, captureMs, elapsedMs(analysedAt), error = reason))
                            }
                        image.recycle()
                    }
                    delay(call.pauseMs(elapsedMs(shotAt)))
                }
                // Keep the record open until the call ends so it carries the real end time.
                awaitCancellation()
            }
        } finally {
            withContext(NonCancellable) { runCatching { log.append(call.finish(Instant.now(), status)) } }
        }
    }

    /** Crops are named <frame>-<face>[-<name>-<score>].jpg so a reviewer can pick enrolment photos. */
    private fun analyse(
        models: FaceModels,
        gallery: FamilyGallery,
        image: Bitmap,
        cropPrefix: File,
    ): List<Pair<DetectedFace, FrameFace>> = models.detect(image).mapIndexed { index, face ->
        val aligned = models.align(image, face)
        val embedding = models.embed(aligned)
        val match = gallery.bestMatch(embedding)
        val label = match?.let { "-${it.name}-${String.format(Locale.ROOT, "%.2f", it.score)}" }.orEmpty()
        cropPrefix.parentFile?.mkdirs()
        runCatching { File("${cropPrefix.path}-$index$label.jpg").outputStream().use { aligned.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
        aligned.recycle()
        face to FrameFace(match, face.width.roundToInt(), embedding)
    }

    /** Half-size frame, enough to re-run detection offline (the detector sees a quarter-size letterbox). */
    private fun saveFrame(
        image: Bitmap,
        file: File,
    ) {
        runCatching {
            file.parentFile?.mkdirs()
            val half = Bitmap.createScaledBitmap(image, image.width / 2, image.height / 2, true)
            file.outputStream().use { half.compress(Bitmap.CompressFormat.JPEG, 80, it) }
            half.recycle()
        }
    }

    private fun elapsedMs(since: Long) = (System.nanoTime() - since) / 1_000_000

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun screenshot(): Bitmap = suspendCancellableCoroutine { continuation ->
        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    val buffer = result.hardwareBuffer
                    val image = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.let { hardware ->
                        hardware.copy(Bitmap.Config.ARGB_8888, false).also { hardware.recycle() }
                    }
                    buffer.close()
                    continuation.resumeWith(if (image != null) Result.success(image) else Result.failure(IllegalStateException("unreadable screenshot")))
                }

                // Codes are AccessibilityService.ERROR_TAKE_SCREENSHOT_*; 3 means requests came too fast.
                override fun onFailure(errorCode: Int) {
                    continuation.resumeWith(Result.failure(IllegalStateException("screenshot error $errorCode")))
                }
            },
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        scope.cancel()
        worker.shutdown()
        super.onDestroy()
    }
}
