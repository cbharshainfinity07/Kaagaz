package com.kaagaz.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kaagaz.app.OcrState
import com.kaagaz.app.R
import com.kaagaz.app.ai.FallbackReason
import com.kaagaz.app.ai.LlmOutcome
import com.kaagaz.app.data.DocumentResult
import com.kaagaz.app.data.DocumentType
import com.kaagaz.app.risk.RuleRiskFlag

@Composable
internal fun ResultScreen(
    ocrState: OcrState,
    hasPhoto: Boolean,
    onBack: () -> Unit,
    onReview: () -> Unit,
    onRetake: () -> Unit,
) {
    val ready = ocrState as? OcrState.Ready
    val document = ready?.document
    val showFailedPhoto = hasPhoto && document == null && (ready != null || ocrState == OcrState.Failed)
    MessageScreen(R.string.result_heading, onBack, showBack = document == null && !showFailedPhoto) {
        if (document != null) {
            val locale = LocalConfiguration.current.locales[0]
            val modelSummary = (ready.analysis as? LlmOutcome.Success)?.plan?.summarySimple
            val copy = documentCopy(LocalResources.current, locale, document, modelSummary)
            DocumentSummary(document, copy.summary)
            ResultSpeech(document)
            ready.analysis?.let { AnalysisSource(it) }
            if (ready.result.isPartial) StatusText(R.string.ocr_partial, isError = true)
            val reviewLabel = if (document.type != DocumentType.OTHER) R.string.review_and_actions else R.string.result_review
            PrimaryButton(reviewLabel, onReview)
            RiskDetails(document)
            DocumentFields(document, copy.amount, copy.date)
        } else {
            val message = when (ocrState) {
                OcrState.Reading -> R.string.ocr_reading
                OcrState.Analyzing -> R.string.llm_reading
                is OcrState.Ready -> R.string.ocr_empty
                OcrState.Idle, OcrState.Failed -> R.string.ocr_failed
            }
            StatusText(message, isError = ocrState == OcrState.Failed)
            if (showFailedPhoto) PrimaryButton(R.string.result_review, onReview)
            PrimaryButton(R.string.retake, onRetake)
        }
    }
}

@Composable
private fun DocumentSummary(document: DocumentResult, summary: String) {
    val status = when {
        document.type == DocumentType.SUSPICIOUS -> R.string.result_status_risk
        document.mentionsAction -> R.string.result_status_action
        else -> R.string.result_status_clear
    }
    val background = when (status) {
        R.string.result_status_risk -> Color(0xFFFFDFDA)
        R.string.result_status_action -> Color(0xFFFFEDC2)
        else -> Color(0xFFDCEEDF)
    }
    val textColor = when (status) {
        R.string.result_status_risk -> Color(0xFF691B16)
        R.string.result_status_action -> Color(0xFF513600)
        else -> Color(0xFF153B27)
    }
    val type = when (document.type) {
        DocumentType.UTILITY_BILL -> R.string.result_type_bill
        DocumentType.BANK_OR_GOVT_NOTICE -> R.string.result_type_notice
        DocumentType.SUSPICIOUS -> R.string.result_type_suspicious
        DocumentType.OTHER -> R.string.result_type_other
    }
    Surface(
        color = background,
        contentColor = textColor,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = stringResource(status),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(16.dp).semantics { heading() },
        )
    }
    Text(
        text = stringResource(type),
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier.semantics { heading() },
    )
    Text(summary, style = MaterialTheme.typography.bodyLarge)
    if (document.risk.isRisky) {
        Text(stringResource(R.string.risk_caution), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.action_upi_risk_block), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun RiskDetails(document: DocumentResult) {
    document.risk.rules.forEach { flag ->
        Text(stringResource(flag.label()), style = MaterialTheme.typography.bodyLarge)
    }
    if (document.risk.modelFlags.isNotEmpty() || document.risk.modelMarkedSuspicious) {
        Text(stringResource(R.string.risk_model_flagged), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun AnalysisSource(outcome: LlmOutcome) {
    val label = when (outcome) {
        is LlmOutcome.Success -> R.string.llm_source_model
        is LlmOutcome.Fallback -> outcome.reason.summaryLabel()
    }
    Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
}

internal fun FallbackReason.summaryLabel(): Int = when (this) {
    FallbackReason.MISSING_MODEL -> R.string.llm_source_missing
    FallbackReason.TIMEOUT -> R.string.llm_source_timeout
    FallbackReason.INVALID_RESPONSE -> R.string.llm_source_invalid
    FallbackReason.UNAVAILABLE -> R.string.llm_source_unavailable
    FallbackReason.BUSY -> R.string.llm_source_busy
}

@Composable
private fun DocumentFields(document: DocumentResult, amount: String?, date: String?) {
    if (document.type == DocumentType.OTHER) {
        ResultField(R.string.result_field_purpose, document.purpose)
        return
    }
    ResultField(
        label = if (document.type == DocumentType.UTILITY_BILL) R.string.result_field_provider else R.string.result_field_sender,
        value = document.sender,
    )
    ResultField(R.string.result_field_amount, amount)
    ResultField(
        if (document.type == DocumentType.UTILITY_BILL) R.string.result_field_due else R.string.result_field_deadline,
        date,
    )
    if (document.type == DocumentType.SUSPICIOUS) return

    ResultField(R.string.result_field_purpose, document.purpose)
    if (document.type == DocumentType.UTILITY_BILL) {
        ResultField(R.string.result_field_consumer, document.consumerNumber)
        ResultField(R.string.result_field_upi, document.upiId)
    }
    ResultField(R.string.result_field_action, document.requiredAction)
}

@Composable
private fun ResultField(label: Int, value: String?) {
    if (value == null) return
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.titleLarge)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
