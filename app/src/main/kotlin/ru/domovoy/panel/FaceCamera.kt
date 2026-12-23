package ru.domovoy.panel

import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.io.File
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val START_LIMIT = 10.seconds

/** An unattended panel must not keep the camera on. */
private val OPEN_LIMIT = 2.minutes

/** Takes one photo into [photo]. The camera runs only while this is on screen. */
@Composable
internal fun FaceCamera(
    photo: File,
    onTaken: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember { ContextCompat.getMainExecutor(context) }
    // A TextureView: the default SurfaceView can show through or behind a dialog's overlay.
    val view = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val controller = remember { LifecycleCameraController(context).apply { setEnabledUseCases(CameraController.IMAGE_CAPTURE) } }
    var open by remember { mutableStateOf(true) }
    var streaming by remember { mutableStateOf(false) }
    var taking by remember { mutableStateOf(false) }
    var canSwitch by remember { mutableStateOf(false) }
    var front by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    DisposableEffect(controller) {
        val stream = Observer<PreviewView.StreamState> { streaming = it == PreviewView.StreamState.STREAMING }
        view.previewStreamState.observe(owner, stream)
        controller.initializationFuture.addListener(
            {
                if (open) {
                    runCatching {
                        val hasFront = controller.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)
                        canSwitch = hasFront && controller.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)
                        front = hasFront
                        controller.cameraSelector = selector(hasFront)
                        view.controller = controller
                        controller.bindToLifecycle(owner)
                    }.onFailure {
                        Log.w("FaceCamera", "camera did not start", it)
                        error = "Камера недоступна."
                    }
                }
            },
            executor,
        )
        onDispose {
            open = false
            view.previewStreamState.removeObserver(stream)
            view.controller = null
            controller.unbind()
        }
    }
    LaunchedEffect(streaming, front) {
        if (streaming) {
            error = null
        } else {
            delay(START_LIMIT)
            error = error ?: "Камера не отвечает. Возможно, её использует другое приложение."
        }
    }
    LaunchedEffect(Unit) {
        delay(OPEN_LIMIT)
        onClose()
    }

    fun shoot() {
        taking = true
        error = null
        photo.parentFile?.mkdirs()
        val output = ImageCapture.OutputFileOptions.Builder(photo)
            // The preview is a mirror, the stored face is not: callers are not mirrored either.
            .setMetadata(ImageCapture.Metadata().apply { isReversedHorizontal = false })
            .build()
        val saved = object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(results: ImageCapture.OutputFileResults) {
                taking = false
                if (open) onTaken() else photo.delete()
            }

            override fun onError(exception: ImageCaptureException) {
                Log.w("FaceCamera", "no photo", exception)
                photo.delete()
                taking = false
                error = "Не удалось сделать фото. Попробуйте ещё раз."
            }
        }
        runCatching { controller.takePicture(output, executor, saved) }.onFailure {
            Log.w("FaceCamera", "no photo", it)
            taking = false
            error = "Не удалось сделать фото. Попробуйте ещё раз."
        }
    }

    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FaceCameraScreen(
            ready = streaming && !taking,
            error = error,
            canSwitch = canSwitch && !taking,
            onShoot = ::shoot,
            onSwitch = {
                front = !front
                streaming = false
                error = null
                controller.cameraSelector = selector(front)
            },
            onClose = onClose,
        ) {
            AndroidView({ view }, Modifier.fillMaxSize())
        }
    }
}

private fun selector(front: Boolean) = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA

/** The preview with everything but an oval for the face darkened. */
@Composable
internal fun FaceCameraScreen(
    ready: Boolean,
    error: String?,
    canSwitch: Boolean,
    onShoot: () -> Unit,
    onSwitch: () -> Unit,
    onClose: () -> Unit,
    preview: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        preview()
        Canvas(Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
            val height = minOf(size.height * 0.56f, size.width * 0.95f)
            val oval = Size(height * 0.75f, height)
            val corner = Offset((size.width - oval.width) / 2, size.height * 0.46f - height / 2)
            drawRect(Color.Black.copy(alpha = 0.6f))
            drawOval(Color.Transparent, corner, oval, blendMode = BlendMode.Clear)
            drawOval(Color.White, corner, oval, style = Stroke(4.dp.toPx()))
        }
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                error ?: "Поместите лицо в рамку",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { CameraButton("Закрыть", onClose) }
                Button(
                    onClick = onShoot,
                    enabled = ready,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color.Black,
                        disabledContainerColor = Color.White.copy(alpha = 0.3f),
                        disabledContentColor = Color.White.copy(alpha = 0.7f),
                    ),
                    modifier = Modifier.heightIn(min = 72.dp),
                ) { Text("Сделать фото", style = MaterialTheme.typography.titleMedium) }
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    if (canSwitch) CameraButton("Другая камера", onSwitch)
                }
            }
        }
    }
}

@Composable
private fun CameraButton(
    label: String,
    onClick: () -> Unit,
) {
    TextButton(onClick, Modifier.heightIn(min = 64.dp), colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(label) }
}
