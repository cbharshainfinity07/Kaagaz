package com.kaagaz.app.speech

import android.content.Context
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal enum class SpeechState { INITIALIZING, READY, SPEAKING_HINDI, SPEAKING_ENGLISH, ENGLISH_DONE, UNAVAILABLE }

internal class OfflineSpeech {
    var state by mutableStateOf(SpeechState.INITIALIZING)
        private set

    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var voices = emptyList<Voice>()
    private var active: Utterance? = null
    private var nextId = 0L
    private var closed = false

    fun start(context: Context) {
        if (closed || engine != null) return
        try {
            // Post even synchronous init failures so the constructor has assigned the engine.
            engine = TextToSpeech(context.applicationContext) { status -> main.post { initialized(status) } }
            main.postDelayed({
                if (state == SpeechState.INITIALIZING) state = SpeechState.UNAVAILABLE
            }, START_TIMEOUT_MS)
        } catch (_: RuntimeException) {
            state = SpeechState.UNAVAILABLE
        }
    }

    fun speak(hindi: String, english: String, englishOnly: Boolean = false) {
        if (closed || voices.isEmpty()) return
        play(hindi, english, englishOnly)
    }

    fun stop() {
        active = null
        runCatching { engine?.stop() }
        if (state == SpeechState.SPEAKING_HINDI || state == SpeechState.SPEAKING_ENGLISH) {
            state = SpeechState.READY
        }
    }

    fun close() {
        closed = true
        main.removeCallbacksAndMessages(null)
        stop()
        runCatching { engine?.shutdown() }
        engine = null
        voices = emptyList()
    }

    private fun initialized(status: Int) {
        val tts = engine ?: return
        if (closed) return
        if (status != TextToSpeech.SUCCESS) {
            state = SpeechState.UNAVAILABLE
            return
        }
        try {
            voices = tts.voices.orEmpty()
                .mapNotNull { voice -> priority(voice)?.let { it to voice } }
                .sortedWith(compareBy<Pair<Int, Voice>> { it.first }.thenBy { it.second.name })
                .map { it.second }
            val listener = tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String) {
                    main.post { if (active?.id == utteranceId) active?.started = true }
                }

                override fun onDone(utteranceId: String) {
                    main.post {
                        val current = active?.takeIf { it.id == utteranceId } ?: return@post
                        active = null
                        state = if (current.inEnglish) SpeechState.ENGLISH_DONE else SpeechState.READY
                    }
                }

                @Suppress("OVERRIDE_DEPRECATION")
                override fun onError(utteranceId: String) {
                    main.post { failed(utteranceId) }
                }
            })
            if (listener != TextToSpeech.SUCCESS) voices = emptyList()
            tts.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
            )
            tts.setSpeechRate(0.9f)
            state = if (voices.isEmpty()) SpeechState.UNAVAILABLE else SpeechState.READY
        } catch (_: RuntimeException) {
            voices = emptyList()
            state = SpeechState.UNAVAILABLE
        }
    }

    private fun play(hindi: String, english: String, englishOnly: Boolean) {
        val tts = engine ?: return
        active = null
        for (candidate in voices) {
            val inEnglish = candidate.locale.language == SpeechLanguage.ENGLISH.locale.language
            if (englishOnly && !inEnglish) continue
            val request = Utterance("kaagaz-${++nextId}", inEnglish, english)
            val accepted = runCatching {
                if (tts.setVoice(candidate) != TextToSpeech.SUCCESS) return@runCatching false
                val selected = tts.voice ?: return@runCatching false
                if (selected.name != candidate.name || selected.locale.language != candidate.locale.language ||
                    priority(selected) == null
                ) return@runCatching false
                active = request
                val text = if (inEnglish) english else hindi
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, request.id) == TextToSpeech.SUCCESS
            }.getOrDefault(false)
            if (accepted) {
                state = if (inEnglish) SpeechState.SPEAKING_ENGLISH else SpeechState.SPEAKING_HINDI
                main.postDelayed({
                    if (active === request && !request.started) failed(request.id)
                }, START_TIMEOUT_MS)
                return
            }
            active = null
        }
        runCatching { tts.stop() }
        state = SpeechState.UNAVAILABLE
    }

    private fun failed(id: String) {
        val current = active?.takeIf { it.id == id } ?: return
        stop()
        if (current.inEnglish) {
            state = SpeechState.UNAVAILABLE
        } else {
            play(hindi = "", english = current.english, englishOnly = true)
        }
    }

    private fun priority(voice: Voice): Int? = voicePriority(
        voice.locale,
        voice.isNetworkConnectionRequired,
        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in voice.features.orEmpty(),
    )

    private data class Utterance(
        val id: String,
        val inEnglish: Boolean,
        val english: String,
        var started: Boolean = false,
    )

    private companion object {
        const val START_TIMEOUT_MS = 5_000L
    }
}
