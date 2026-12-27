package com.example.test1.ui.play

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.test1.ui.theme.Slate
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * In-app front-camera capture sheet (CameraX). Replaces the stock
 * `TakePicturePreview` launcher so the selfie lands in-app with the right
 * orientation and mirroring.
 *
 * Binding contract:
 * - Front lens first; if the front camera fails to bind, fall back to the
 *   back lens exactly once before surfacing the error.
 * - Capture pipeline: YUV_420_888 planes → NV21 (rowStride/pixelStride
 *   aware) → JPEG → Bitmap → rotate by [ImageProxy.rotationDegrees] →
 *   horizontal mirror (matches the mirrored front preview) → downscale.
 * - The [ImageProxy] is always closed, even when decoding fails.
 *
 * The caller is responsible for having checked CAMERA permission; this
 * composable never requests it itself.
 */
@Composable
fun FrontCameraCapture(
    onPhoto: (Bitmap) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var lensFacing by remember { mutableStateOf(CameraSelector.LENS_FACING_FRONT) }
    var backFallbackUsed by remember { mutableStateOf(false) }
    var bindError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    // Resolve the CameraX provider once. getInstance() must run on the main
    // thread; Compose coroutines already do, so no dispatcher hop is needed.
    LaunchedEffect(Unit) {
        runCatching {
            val future = ProcessCameraProvider.getInstance(context)
            suspendCancellableCoroutine { cont ->
                future.addListener(
                    {
                        try {
                            cont.resume(future.get())
                        } catch (t: Throwable) {
                            cont.resumeWithException(t)
                        }
                    },
                    ContextCompat.getMainExecutor(context),
                )
                cont.invokeOnCancellation { future.cancel(true) }
            }
        }.onSuccess { cameraProvider = it }
            .onFailure { bindError = it.message ?: "Camera unavailable on this device" }
    }

    // (Re)bind preview + capture whenever the provider, lens, or view changes.
    LaunchedEffect(cameraProvider, lensFacing, previewView) {
        val provider = cameraProvider ?: return@LaunchedEffect
        val view = previewView ?: return@LaunchedEffect
        runCatching {
            provider.unbindAll()
            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(view.surfaceProvider)
            }
            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
            val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
            provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
            imageCapture = capture
            bindError = null
        }.onFailure {
            if (lensFacing == CameraSelector.LENS_FACING_FRONT && !backFallbackUsed) {
                // Front camera missing/broken — try the back lens once.
                backFallbackUsed = true
                lensFacing = CameraSelector.LENS_FACING_BACK
            } else {
                imageCapture = null
                bindError = it.message ?: "Could not start the camera"
            }
        }
    }

    val captureButtonEnabled = !busy && bindError == null && imageCapture != null

    // The sheet binds to the *activity* lifecycle, so dismissing it must
    // unbind explicitly — otherwise the camera stays lit behind the table.
    val latestProvider by rememberUpdatedState(cameraProvider)
    DisposableEffect(Unit) {
        onDispose { latestProvider?.unbindAll() }
    }

    DialogSurface(onDismiss = onDismiss) {
        Column(
            modifier = Modifier.widthIn(min = 280.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = when {
                    bindError != null -> "Camera unavailable"
                    lensFacing == CameraSelector.LENS_FACING_FRONT -> "Take your portrait"
                    else -> "Take a photo"
                },
                style = MaterialTheme.typography.titleMedium,
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 4f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Slate),
                contentAlignment = Alignment.Center,
            ) {
                if (bindError == null) {
                    AndroidView(
                        factory = { ctx ->
                            PreviewView(ctx).also { previewView = it }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        onRelease = { previewView = null },
                    )
                } else {
                    Text(
                        text = bindError ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
                if (busy) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = Color.White)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = onDismiss, enabled = !busy) {
                    Text(if (bindError != null) "Close" else "Cancel")
                }
                Button(
                    onClick = {
                        val capture = imageCapture ?: return@Button
                        busy = true
                        capture.takePicture(
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: ImageProxy) {
                                    try {
                                        decodeCapture(image, mirror = lensFacing == CameraSelector.LENS_FACING_FRONT)
                                            ?.let(onPhoto)
                                    } finally {
                                        image.close()
                                    }
                                    busy = false
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    busy = false
                                    bindError = exception.message ?: "Capture failed"
                                }
                            },
                        )
                    },
                    enabled = captureButtonEnabled,
                ) {
                    Text("Capture")
                }
            }
        }
    }
}

/** Minimal rounded surface used by the capture sheet. */
@Composable
private fun DialogSurface(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                content()
            }
        }
    }
}

/**
 * YUV_420_888 → NV21 → JPEG → Bitmap, then rotation, mirroring and
 * downscaling. Returns null when the frame cannot be decoded; never throws.
 */
private fun decodeCapture(image: ImageProxy, mirror: Boolean): Bitmap? = runCatching {
    val width = image.width
    val height = image.height
    if (width <= 0 || height <= 0) return@runCatching null

    val nv21 = yuv420ToNv21(image)
    val yuv = YuvImage(nv21, ImageFormat.NV21, width, height, null)
    val jpegStream = ByteArrayOutputStream()
    yuv.compressToJpeg(Rect(0, 0, width, height), 92, jpegStream)
    var bitmap = BitmapFactory.decodeByteArray(jpegStream.toByteArray(), 0, jpegStream.size())
        ?: return@runCatching null

    // Orientation: make the frame upright on the way out. The rotation
    // hint lives on the frame's ImageInfo, not the proxy itself.
    val rotation = image.imageInfo.rotationDegrees.toFloat()
    if (rotation != 0f) {
        val matrix = Matrix().apply { postRotate(rotation) }
        bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    // Mirror horizontally so the stored photo matches the mirrored preview.
    if (mirror) {
        val matrix = Matrix().apply { preScale(-1f, 1f) }
        bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    // Downscale: avatars and DM portraits never need more than 1280 px.
    val longest = max(bitmap.width, bitmap.height)
    if (longest > MAX_CAPTURE_DIMENSION) {
        val scale = MAX_CAPTURE_DIMENSION.toFloat() / longest
        bitmap = Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    }
    bitmap
}.getOrNull()

/**
 * Converts a CameraX YUV_420_888 frame to NV21, honouring each plane's
 * rowStride and pixelStride (semi-planar and interleaved layouts both work).
 */
private fun yuv420ToNv21(image: ImageProxy): ByteArray {
    val width = image.width
    val height = image.height
    val ySize = width * height
    val nv21 = ByteArray(ySize + ySize / 2)

    val yPlane = image.planes[0]
    val uPlane = image.planes[1]
    val vPlane = image.planes[2]

    var out = 0
    for (row in 0 until height) {
        val rowStart = row * yPlane.rowStride
        for (col in 0 until width) {
            nv21[out++] = yPlane.buffer.get(rowStart + col)
        }
    }
    val chromaRows = height / 2
    val chromaCols = width / 2
    for (row in 0 until chromaRows) {
        val vRowStart = row * vPlane.rowStride
        val uRowStart = row * uPlane.rowStride
        for (col in 0 until chromaCols) {
            nv21[out++] = vPlane.buffer.get(vRowStart + col * vPlane.pixelStride)
            nv21[out++] = uPlane.buffer.get(uRowStart + col * uPlane.pixelStride)
        }
    }
    return nv21
}

/** Longest edge kept after downscaling a captured frame. */
private const val MAX_CAPTURE_DIMENSION = 1280