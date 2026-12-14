package com.kaagaz.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kaagaz.app.OcrState
import com.kaagaz.app.R
import com.kaagaz.app.camera.decodeDocumentBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun ReviewScreen(
    photoName: String?,
    ocrState: OcrState,
    onBack: () -> Unit,
    onRetake: () -> Unit,
    onActions: (() -> Unit)?,
) {
    val cacheDir = LocalContext.current.cacheDir
    val photo = photoName?.let { File(cacheDir, it) }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onActions == null) {
            ScreenHeader(R.string.review_heading, onBack)
        } else {
            Text(
                stringResource(R.string.review_heading),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
        }
        Column(
            modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DocumentPhoto(photo)
            OcrDetails(ocrState)
        }
        if (onActions != null) PrimaryButton(R.string.actions_title, onActions)
        PrimaryButton(R.string.retake, onRetake)
    }
}

@Composable
internal fun DocumentPhoto(file: File?) {
    val preview by key(file) {
        produceState<PhotoPreviewState>(PhotoPreviewState.Loading) {
            val image = withContext(Dispatchers.IO) {
                try {
                    file?.let { decodeDocumentBitmap(it)?.asImageBitmap() }
                } catch (_: RuntimeException) {
                    null
                }
            }
            value = if (image == null) PhotoPreviewState.Unavailable else PhotoPreviewState.Ready(image)
        }
    }
    Box(
        Modifier.fillMaxWidth().height(256.dp).clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        when (val photo = preview) {
            PhotoPreviewState.Loading ->
                StatusText(R.string.photo_loading, isError = false, modifier = Modifier.padding(16.dp))
            PhotoPreviewState.Unavailable ->
                StatusText(R.string.photo_unavailable, isError = true, modifier = Modifier.padding(16.dp))
            is PhotoPreviewState.Ready ->
                Image(
                    bitmap = photo.bitmap,
                    contentDescription = stringResource(R.string.captured_photo),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                )
        }
    }
}

@Composable
private fun OcrDetails(state: OcrState) {
    Text(
        text = stringResource(R.string.ocr_heading),
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.semantics { heading() },
    )
    when (state) {
        OcrState.Idle -> Unit
        OcrState.Reading -> StatusText(R.string.ocr_reading, isError = false)
        OcrState.Analyzing -> StatusText(R.string.llm_reading, isError = false)
        OcrState.Failed -> StatusText(R.string.ocr_failed, isError = true)
        is OcrState.Ready -> {
            Text(
                text = stringResource(R.string.ocr_time, state.result.elapsedMillis),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (state.result.isPartial) StatusText(R.string.ocr_partial, isError = true)
            if (state.result.text.isBlank()) {
                StatusText(R.string.ocr_empty, isError = false)
            } else {
                SelectionContainer {
                    Text(state.result.text, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

private sealed interface PhotoPreviewState {
    data object Loading : PhotoPreviewState
    data object Unavailable : PhotoPreviewState
    data class Ready(val bitmap: ImageBitmap) : PhotoPreviewState
}
