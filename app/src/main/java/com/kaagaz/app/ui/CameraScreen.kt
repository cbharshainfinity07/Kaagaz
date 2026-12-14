package com.kaagaz.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kaagaz.app.R
import com.kaagaz.app.camera.DocumentCamera
import kotlinx.coroutines.delay
import java.io.File

@Composable
internal fun CameraScreen(onBack: () -> Unit, onCaptureStart: () -> Unit, onCaptured: (File) -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var hasPermission by remember { mutableStateOf(context.hasCameraPermission()) }
    var requested by rememberSaveable { mutableStateOf(false) }
    var settingsNeeded by rememberSaveable { mutableStateOf(false) }
    var settingsUnavailable by remember { mutableStateOf(false) }

    val requestCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPermission = granted
        settingsNeeded = !granted &&
            activity?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == false
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasPermission = context.hasCameraPermission()
    }
    LaunchedEffect(Unit) {
        if (!hasPermission && !requested) {
            requested = true
            requestCamera.launch(Manifest.permission.CAMERA)
        }
    }

    if (hasPermission) {
        CameraWithPermission(onBack, onCaptureStart, onCaptured)
    } else {
        MessageScreen(R.string.camera_heading, onBack) {
            val message = if (settingsNeeded) R.string.camera_permission_settings else R.string.camera_permission
            Text(stringResource(message), style = MaterialTheme.typography.bodyLarge)
            if (settingsNeeded) {
                PrimaryButton(R.string.open_settings, onClick = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    )
                    try {
                        context.startActivity(intent)
                    } catch (_: ActivityNotFoundException) {
                        settingsUnavailable = true
                    } catch (_: SecurityException) {
                        settingsUnavailable = true
                    }
                })
                if (settingsUnavailable) {
                    StatusText(R.string.settings_unavailable, isError = true)
                }
            } else {
                PrimaryButton(R.string.allow_camera, onClick = {
                    requested = true
                    requestCamera.launch(Manifest.permission.CAMERA)
                })
            }
        }
    }
}

@Composable
private fun CameraWithPermission(onBack: () -> Unit, onCaptureStart: () -> Unit, onCaptured: (File) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var cameraFailed by remember(attempt) { mutableStateOf(false) }
    if (cameraFailed) {
        MessageScreen(R.string.camera_heading, onBack) {
            StatusText(R.string.camera_unavailable, isError = true)
            PrimaryButton(R.string.try_again, onClick = { attempt++ })
        }
    } else {
        LiveCamera(onBack, onCaptureStart, onCaptured, onCameraError = { cameraFailed = true })
    }
}

@Composable
private fun LiveCamera(
    onBack: () -> Unit,
    onCaptureStart: () -> Unit,
    onCaptured: (File) -> Unit,
    onCameraError: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val captured by rememberUpdatedState(onCaptured)
    val cameraError by rememberUpdatedState(onCameraError)
    val preview = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FIT_CENTER
        }
    }
    val camera = remember(preview, lifecycleOwner) { DocumentCamera(preview, lifecycleOwner) }
    var streaming by remember(camera) { mutableStateOf(false) }
    var capturing by remember(camera) { mutableStateOf(false) }
    var captureFailed by remember(camera) { mutableStateOf(false) }
    var resumed by remember(camera) { mutableStateOf(false) }

    LifecycleResumeEffect(camera) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    LaunchedEffect(resumed, streaming, capturing) {
        if (resumed && !streaming && !capturing) {
            delay(10_000)
            if (resumed && !streaming && !capturing) cameraError()
        }
    }

    DisposableEffect(camera) {
        val streamObserver = Observer<PreviewView.StreamState> {
            streaming = it == PreviewView.StreamState.STREAMING
        }
        preview.previewStreamState.observe(lifecycleOwner, streamObserver)
        camera.open { cameraError() }
        onDispose {
            preview.previewStreamState.removeObserver(streamObserver)
            camera.close()
        }
    }

    PhotoScreenLayout(
        title = R.string.camera_heading,
        onBack = onBack,
        media = { modifier ->
            Box(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF14211B))) {
                AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
                if (!streaming) {
                    Text(
                        text = stringResource(R.string.camera_starting),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White,
                        modifier = Modifier.align(Alignment.Center).padding(16.dp),
                    )
                }
            }
        },
        details = {
            if (captureFailed) {
                StatusText(R.string.capture_error, isError = true)
            } else {
                Text(stringResource(R.string.camera_hint), style = MaterialTheme.typography.bodyLarge)
            }
            PrimaryButton(
                label = if (capturing) R.string.capturing else R.string.capture,
                enabled = streaming && !capturing,
                onClick = {
                    if (streaming && !capturing) {
                        capturing = true
                        captureFailed = false
                        onCaptureStart()
                        camera.capture(
                            onCaptured = { file -> captured(file) },
                            onError = {
                                capturing = false
                                captureFailed = true
                            },
                        )
                    }
                },
            )
        },
    )
}

@Composable
internal fun StatusText(label: Int, isError: Boolean, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(label),
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyLarge,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
    )
}

private fun Context.hasCameraPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
