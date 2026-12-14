package com.kaagaz.app

import com.kaagaz.app.ai.FallbackReason

internal enum class ScanPath { MODEL, RULES, NO_RESULT }

internal data class ScanStart(val elapsedMillis: Long, val batteryPercent: Int?)

internal data class ScanMetrics(
    val ocrMillis: Long?,
    val llmMillis: Long?,
    val totalMillis: Long,
    val outputTokens: Int?,
    val path: ScanPath,
    val fallbackReason: FallbackReason?,
    val batteryBefore: Int?,
    val batteryAfter: Int?,
)

internal fun batteryPercentage(reading: Int): Int? = reading.takeIf { it in 0..100 }
