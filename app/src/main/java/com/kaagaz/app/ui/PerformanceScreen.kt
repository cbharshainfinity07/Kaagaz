package com.kaagaz.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.kaagaz.app.R
import com.kaagaz.app.ScanMetrics
import com.kaagaz.app.ScanPath

@Composable
internal fun PerformanceScreen(metrics: ScanMetrics?, onBack: () -> Unit, onModelSetup: (() -> Unit)?) {
    MessageScreen(R.string.debug_title, onBack) {
        if (metrics == null) {
            StatusText(R.string.debug_empty, isError = false)
        } else {
            val unavailable = stringResource(R.string.debug_unavailable)
            val skipped = stringResource(R.string.debug_skipped)
            val path = when (metrics.path) {
                ScanPath.MODEL -> R.string.debug_path_llm
                ScanPath.RULES -> R.string.debug_path_rules
                ScanPath.NO_RESULT -> R.string.debug_path_no_result
            }
            Metric(R.string.debug_path, stringResource(path))
            metrics.fallbackReason?.let { reason -> Metric(R.string.debug_fallback, stringResource(reason.summaryLabel())) }
            Metric(R.string.debug_ocr, metrics.ocrMillis?.let { stringResource(R.string.debug_milliseconds, it) } ?: unavailable)
            Metric(R.string.debug_llm, metrics.llmMillis?.let { stringResource(R.string.debug_milliseconds, it) } ?: skipped)
            Metric(R.string.debug_total, stringResource(R.string.debug_milliseconds, metrics.totalMillis))
            Metric(R.string.debug_tokens, metrics.outputTokens?.toString() ?: unavailable)
            Metric(R.string.debug_battery_before, metrics.batteryBefore?.let { stringResource(R.string.debug_percent, it) } ?: unavailable)
            Metric(R.string.debug_battery_after, metrics.batteryAfter?.let { stringResource(R.string.debug_percent, it) } ?: unavailable)
            Text(stringResource(R.string.debug_note), style = MaterialTheme.typography.bodyLarge)
        }
        if (onModelSetup != null) PrimaryButton(R.string.llm_setup_title, onModelSetup)
    }
}

@Composable
private fun Metric(label: Int, value: String) {
    Text(stringResource(label), style = MaterialTheme.typography.titleLarge)
    Text(value, style = MaterialTheme.typography.bodyLarge)
}
