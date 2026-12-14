package com.kaagaz.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.kaagaz.app.R
import com.kaagaz.app.data.DocumentResult
import com.kaagaz.app.speech.OfflineSpeech
import com.kaagaz.app.speech.SpeechLanguage
import com.kaagaz.app.speech.SpeechState

@Composable
internal fun ResultSpeech(document: DocumentResult) {
    val context = LocalContext.current
    val speech = remember { OfflineSpeech() }
    val hindi = remember(context, document) { speechCopy(context, document, SpeechLanguage.HINDI) }
    val english = remember(context, document) { speechCopy(context, document, SpeechLanguage.ENGLISH) }
    var resumed by remember { mutableStateOf(false) }
    var autoSpoken by rememberSaveable { mutableStateOf(false) }
    val state = speech.state
    val englishSelected = selectedAppLanguage() == AppLanguage.ENGLISH
    DisposableEffect(speech) {
        speech.start(context)
        onDispose { speech.close() }
    }
    LifecycleResumeEffect(speech) {
        resumed = true
        onPauseOrDispose {
            resumed = false
            speech.stop()
        }
    }
    LaunchedEffect(resumed, state, englishSelected) {
        if (resumed && state == SpeechState.READY && !autoSpoken) {
            autoSpoken = true
            speech.speak(hindi, english, englishOnly = englishSelected)
        }
    }

    PrimaryButton(
        R.string.speech_replay,
        onClick = {
            autoSpoken = true
            speech.speak(hindi, english, englishOnly = englishSelected)
        },
        enabled = resumed && state != SpeechState.INITIALIZING && state != SpeechState.UNAVAILABLE,
    )
    when (state) {
        SpeechState.INITIALIZING -> StatusText(R.string.speech_loading, isError = false)
        SpeechState.SPEAKING_ENGLISH, SpeechState.ENGLISH_DONE -> if (!englishSelected) {
            StatusText(R.string.speech_english_fallback, isError = false)
        }
        SpeechState.UNAVAILABLE -> StatusText(R.string.speech_unavailable, isError = false)
        SpeechState.READY, SpeechState.SPEAKING_HINDI -> Unit
    }
}
