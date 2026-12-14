package com.kaagaz.app.ai

import com.kaagaz.app.data.DocumentResult

internal enum class FallbackReason { MISSING_MODEL, TIMEOUT, INVALID_RESPONSE, UNAVAILABLE, BUSY }

internal sealed interface LlmOutcome {
    data class Success(val plan: LlmPlan) : LlmOutcome
    data class Fallback(val reason: FallbackReason) : LlmOutcome
}

internal suspend fun validateWithRetry(
    rules: DocumentResult,
    generate: suspend (retry: Boolean) -> String?,
): LlmOutcome {
    for (retry in listOf(false, true)) {
        val response = generate(retry) ?: break
        val accepted = LlmPlanJson.parse(response)?.takeIf { it.agreesWith(rules) }
        if (accepted != null) return LlmOutcome.Success(accepted)
    }
    return LlmOutcome.Fallback(FallbackReason.INVALID_RESPONSE)
}
