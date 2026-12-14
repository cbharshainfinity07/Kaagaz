package com.kaagaz.app.ui

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import com.kaagaz.app.R
import com.kaagaz.app.data.DocumentResult
import com.kaagaz.app.data.DocumentType
import com.kaagaz.app.risk.RuleRiskFlag
import com.kaagaz.app.speech.SpeechLanguage
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Currency
import java.util.Locale

internal data class DocumentCopy(val summary: String, val amount: String?, val date: String?)

internal fun documentCopy(
    resources: Resources,
    locale: Locale,
    document: DocumentResult,
    modelSummary: String? = null,
): DocumentCopy {
    val amount = document.amountInr?.let {
        NumberFormat.getCurrencyInstance(locale).apply {
            currency = Currency.getInstance("INR")
            minimumFractionDigits = 0
            maximumFractionDigits = 2
        }.format(it)
    }
    val date = document.dueDate?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
    val summary = when {
        RuleRiskFlag.CREDENTIAL_REQUEST in document.risk.rules -> resources.getString(R.string.result_summary_secret)
        RuleRiskFlag.URGENT_PAYMENT in document.risk.rules && RuleRiskFlag.THREAT in document.risk.rules ->
            resources.getString(R.string.result_summary_coercion)
        document.risk.rules.isNotEmpty() -> resources.getString(document.risk.rules.first().label())
        document.risk.isRisky -> resources.getString(R.string.llm_suspicious_summary)
        modelSummary != null -> modelSummary
        document.type == DocumentType.UTILITY_BILL -> when {
            amount != null && date != null -> resources.getString(R.string.result_summary_bill_due, amount, date)
            amount != null -> resources.getString(R.string.result_summary_bill_amount, amount)
            date != null -> resources.getString(R.string.result_summary_bill_date, date)
            else -> resources.getString(R.string.result_summary_bill)
        }
        document.isKycNotice -> resources.getString(R.string.result_summary_kyc)
        document.type == DocumentType.BANK_OR_GOVT_NOTICE -> resources.getString(R.string.result_summary_notice)
        else -> resources.getString(R.string.result_summary_other)
    }
    return DocumentCopy(summary, amount, date)
}

internal fun RuleRiskFlag.label(): Int = when (this) {
    RuleRiskFlag.CREDENTIAL_REQUEST -> R.string.risk_credentials
    RuleRiskFlag.URGENT_PAYMENT -> R.string.risk_urgent_payment
    RuleRiskFlag.THREAT -> R.string.risk_threat
    RuleRiskFlag.OFFICIAL_DIRECT_PAYMENT -> R.string.risk_direct_payment
    RuleRiskFlag.LINK -> R.string.risk_link
}

internal fun speechCopy(context: Context, document: DocumentResult, language: SpeechLanguage): String {
    val configuration = Configuration(context.resources.configuration).apply { setLocale(language.locale) }
    val resources = context.createConfigurationContext(configuration).resources
    val copy = documentCopy(resources, language.locale, document)
    return when {
        document.risk.isRisky -> copy.summary + " " + resources.getString(R.string.risk_caution)
        copy.date != null && document.type == DocumentType.BANK_OR_GOVT_NOTICE ->
            copy.summary + " " + resources.getString(R.string.speech_notice_deadline, copy.date)
        else -> copy.summary
    }
}
