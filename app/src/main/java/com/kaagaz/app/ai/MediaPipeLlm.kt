@file:Suppress("DEPRECATION") // This prototype uses the requested MediaPipe LLM Inference API.

package com.kaagaz.app.ai

import android.content.Context
import android.os.SystemClock
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession
import com.kaagaz.app.data.DocumentResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

internal const val MODEL_FILENAME = "gemma3-1b-it-int4.task"
private const val CONTEXT_TOKENS = 2048
private const val OUTPUT_TOKEN_RESERVE = 256

internal data class MeasuredLlm(val outcome: LlmOutcome, val elapsedMillis: Long?, val outputTokens: Int?)

private class GenerationTally {
    // null means one or more attempts have incomplete or unavailable token counts.
    @Volatile var tokens: Int? = 0
}

internal class MediaPipeLlm(private val context: Context) {
    private val model = File(context.filesDir, MODEL_FILENAME)
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val engineLock = Mutex()
    private val closeWhenIdle = AtomicBoolean()
    private val disposed = AtomicBoolean()

    // Accessed only while engineLock is held.
    private var engine: LlmInference? = null

    fun hasModel(): Boolean = model.isFile && model.canRead() && model.length() > 0L

    suspend fun analyze(text: String, inHindi: Boolean, rules: DocumentResult): MeasuredLlm {
        if (!hasModel()) return MeasuredLlm(LlmOutcome.Fallback(FallbackReason.MISSING_MODEL), null, 0)
        val started = SystemClock.elapsedRealtime()
        val request = LlmRequest(SystemClock::elapsedRealtime)
        val tally = GenerationTally()
        val outcome = request.awaitResult {
            worker.launch { process(request, text, inHindi, rules, tally) }
        }
        return MeasuredLlm(outcome, SystemClock.elapsedRealtime() - started, tally.tokens)
    }

    fun releaseWhenIdle() {
        closeWhenIdle.set(true)
        worker.launch {
            if (engineLock.tryLock()) {
                try {
                    releaseIfRequested()
                } finally {
                    engineLock.unlock()
                }
            }
        }
    }

    fun dispose() {
        disposed.set(true)
        releaseWhenIdle()
    }

    private suspend fun process(
        request: LlmRequest,
        text: String,
        inHindi: Boolean,
        rules: DocumentResult,
        tally: GenerationTally,
    ) {
        if (request.isStopped()) return
        if (!engineLock.tryLock()) {
            request.reply.complete(LlmOutcome.Fallback(FallbackReason.BUSY))
            return
        }
        try {
            if (disposed.get()) return
            if (!hasModel()) {
                request.reply.complete(LlmOutcome.Fallback(FallbackReason.MISSING_MODEL))
                return
            }
            val loaded = engine ?: loadEngine().also { engine = it }
            if (request.isStopped()) return
            val outcome = validateWithRetry(rules) { retry ->
                if (request.isStopped()) null
                else generate(loaded, DocumentPrompt.build(text, inHindi, retry), request, tally)
            }
            if (!request.isStopped()) request.reply.complete(outcome)
        } catch (_: Exception) {
            fail(request)
        } catch (_: LinkageError) {
            fail(request)
        } catch (_: OutOfMemoryError) {
            fail(request)
        } finally {
            try {
                releaseIfRequested()
            } finally {
                engineLock.unlock()
            }
        }
    }

    private fun loadEngine(): LlmInference {
        // Reject a partial transfer or the wrong bundle format before passing it to native code.
        ZipFile(model).use { archive ->
            check(listOf("TF_LITE_PREFILL_DECODE", "TOKENIZER_MODEL", "METADATA").all { name ->
                archive.getEntry(name)?.let { it.size > 0 && it.method == ZipEntry.STORED } == true
            })
        }
        return LlmInference.createFromOptions(
            context,
            LlmInference.LlmInferenceOptions.builder()
                .setModelPath(model.absolutePath)
                .setMaxTokens(CONTEXT_TOKENS)
                .setPreferredBackend(LlmInference.Backend.CPU)
                .build(),
        )
    }

    private suspend fun generate(
        loaded: LlmInference,
        prompt: String,
        request: LlmRequest,
        tally: GenerationTally,
    ): String? {
        val options = LlmInferenceSession.LlmInferenceSessionOptions.builder()
            .setTopK(1)
            .setTemperature(0f)
            .build()
        return LlmInferenceSession.createFromOptions(loaded, options).use { session ->
            if (session.sizeInTokens(prompt) > CONTEXT_TOKENS - OUTPUT_TOKEN_RESERVE) return@use null
            if (request.isStopped()) return@use null
            session.addQueryChunk(prompt)
            if (request.isStopped()) return@use null

            val previousTokens = tally.tokens
            tally.tokens = null
            val future = session.generateResponseAsync()
            val result = CompletableDeferred<String>()
            future.addListener({
                try {
                    result.complete(future.get())
                } catch (error: Exception) {
                    result.completeExceptionally(error)
                }
            }, Executor { it.run() })

            val response = select {
                result.onAwait { it }
                request.stop.onAwait {
                    if (!future.isDone) {
                        runCatching { session.cancelGenerateResponseAsync() }
                    }
                    // Wait for MediaPipe to release its task lock before closing or reusing native state.
                    result.await()
                    null
                }
            }
            if (response != null && previousTokens != null && !request.isStopped()) {
                val count = runCatching { session.sizeInTokens(response) }.getOrNull()?.takeIf { it >= 0 }
                tally.tokens = count?.let { previousTokens + it }
            }
            response
        }
    }

    private fun fail(request: LlmRequest) {
        closeWhenIdle.set(true)
        if (!request.isStopped()) request.reply.complete(LlmOutcome.Fallback(FallbackReason.UNAVAILABLE))
    }

    private fun releaseIfRequested() {
        if (!closeWhenIdle.getAndSet(false) && !disposed.get()) return
        val previous = engine
        engine = null
        runCatching { previous?.close() }
    }

}
