package com.kaagaz.app.data

import com.kaagaz.app.risk.DocumentRisk
import java.math.BigDecimal
import java.time.LocalDate

internal enum class DocumentType {
    UTILITY_BILL,
    BANK_OR_GOVT_NOTICE,
    SUSPICIOUS,
    OTHER,
}

internal data class DocumentResult(
    val type: DocumentType,
    val sender: String?,
    val amountInr: BigDecimal?,
    val dueDate: LocalDate?,
    val consumerNumber: String?,
    val purpose: String?,
    val requiredAction: String?,
    val upiId: String?,
    val isKycNotice: Boolean,
    val risk: DocumentRisk = DocumentRisk(),
    val upiWasLabeled: Boolean = false,
    val amountWasLabeled: Boolean = false,
) {
    val mentionsAction: Boolean
        get() = type != DocumentType.OTHER &&
            (dueDate != null || requiredAction != null || (amountInr?.signum() ?: 0) > 0 || isKycNotice)
}
