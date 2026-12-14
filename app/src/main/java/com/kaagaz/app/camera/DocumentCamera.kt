package com.kaagaz.app.camera

import androidx.camera.core.CameraState
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import java.io.File
import java.util.UUID

internal class DocumentCamera(
    private val previewView: PreviewView,
    private val lifecycleOwner: LifecycleOwner,
) {
    private val context = previewView.context
    private val mainExecutor = ContextCompat.getMainExecutor(context)
    private val preview = Preview.Builder().build()
    private val imageCapture = ImageCapture.Builder()
        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
        .build()

    private var provider: ProcessCameraProvider? = null
    private var cameraState: LiveData<CameraState>? = null
    private var closed = false

    fun open(onError: () -> Unit) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            if (!closed) {
                try {
                    val cameraProvider = providerFuture.get()
                    provider = cameraProvider
                    preview.setSurfaceProvider(previewView.surfaceProvider)
                    val camera = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        imageCapture,
                    )
                    cameraState = camera.cameraInfo.cameraState
                    cameraState?.observe(lifecycleOwner) { state ->
                        if (state.error != null) onError()
                    }
                } catch (_: Exception) {
                    onError()
                }
            }
        }, mainExecutor)
    }

    fun capture(onCaptured: (File) -> Unit, onError: () -> Unit) {
        val file = File(context.cacheDir, "kaagaz-scan-${UUID.randomUUID()}.jpg")
        try {
            previewView.display?.let { imageCapture.targetRotation = it.rotation }
            val output = ImageCapture.OutputFileOptions.Builder(file).build()
            imageCapture.takePicture(output, mainExecutor, object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    if (closed) file.delete() else onCaptured(file)
                }

                override fun onError(exception: ImageCaptureException) {
                    file.delete()
                    if (!closed) onError()
                }
            })
        } catch (_: RuntimeException) {
            file.delete()
            if (!closed) onError()
        }
    }

    fun close() {
        closed = true
        cameraState?.removeObservers(lifecycleOwner)
        provider?.unbind(preview, imageCapture)
    }
}
