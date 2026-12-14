package com.kaagaz.app.ai

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

internal const val LLM_TIMEOUT_MILLIS = 15_000L

internal class LlmRequest(private val elapsedMillis: () -> Long) {
    private val deadline = elapsedMillis() + LLM_TIMEOUT_MILLIS
    val reply = CompletableDeferred<LlmOutcome>()
    val stop = CompletableDeferred<Unit>()

    fun isStopped(): Boolean = stop.isCompleted || elapsedMillis() >= deadline

    suspend fun awaitResult(start: () -> Unit): LlmOutcome = try {
        // Native work can outlive the caller. Its worker owns session cleanup.
        withTimeoutOrNull((deadline - elapsedMillis()).coerceAtLeast(0L)) {
            start()
            reply.await()
        }?.takeIf { elapsedMillis() < deadline }
            ?: LlmOutcome.Fallback(FallbackReason.TIMEOUT)
    } finally {
        stop.complete(Unit)
    }
}
