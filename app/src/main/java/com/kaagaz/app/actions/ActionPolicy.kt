package com.kaagaz.app.actions

import com.kaagaz.app.ai.ActionType
import com.kaagaz.app.data.DocumentResult
import com.kaagaz.app.data.DocumentType
import java.math.BigDecimal
import java.time.LocalDate

internal enum class ActionBlock { RISK, MISSING_PAYMENT_DETAILS, PAST_DEADLINE }

internal data class ActionOption(val type: ActionType, val block: ActionBlock? = null)

internal data class UpiDraft(val id: String, val payee: String, val amount: BigDecimal)

internal data class ScanActions(
    val scanId: String,
    val document: DocumentResult,
    val rules: DocumentResult,
    val preferred: List<ActionType>,
)

internal object ActionPolicy {
    private val upiAddress = Regex("""[A-Za-z0-9][A-Za-z0-9._-]{1,255}@[A-Za-z][A-Za-z0-9]{1,63}""")

    fun options(scan: ScanActions, today: LocalDate): List<ActionOption> {
        val document = scan.document
        if (risky(scan)) {
            return listOf(
                ActionOption(ActionType.FAMILY_ALERT),
                ActionOption(ActionType.SAVE),
                ActionOption(ActionType.UPI_PAY, ActionBlock.RISK),
            )
        }
        if (document.type == DocumentType.OTHER) return emptyList()

        val options = buildList {
            document.dueDate?.let { date ->
                add(ActionOption(ActionType.REMINDER, if (date < today) ActionBlock.PAST_DEADLINE else null))
            }
            if (document.type == DocumentType.UTILITY_BILL) {
                add(ActionOption(ActionType.UPI_PAY,
                    if (payment(scan) == null) ActionBlock.MISSING_PAYMENT_DETAILS else null))
            }
            add(ActionOption(ActionType.SAVE))
            add(ActionOption(ActionType.FAMILY_ALERT))
        }
        return options.sortedBy { option ->
            if (option.block != null) return@sortedBy Int.MAX_VALUE
            scan.preferred.indexOf(option.type).takeIf { it >= 0 } ?: scan.preferred.size
        }
    }

    fun payment(scan: ScanActions): UpiDraft? {
        if (risky(scan) || scan.document.type != DocumentType.UTILITY_BILL ||
            scan.rules.type != DocumentType.UTILITY_BILL || !scan.rules.upiWasLabeled || !scan.rules.amountWasLabeled
        ) return null

        val id = scan.rules.upiId?.takeIf(upiAddress::matches) ?: return null
        val name = safeContactName(scan.rules.sender.orEmpty()) ?: return null
        val amount = scan.rules.amountInr?.stripTrailingZeros() ?: return null
        if (amount.signum() <= 0 || amount.scale() > 2 ||
            scan.document.amountInr?.compareTo(amount) != 0 || scan.document.upiId != id
        ) return null
        return UpiDraft(id, name, amount)
    }

    private fun risky(scan: ScanActions) = scan.document.risk.isRisky || scan.rules.risk.isRisky ||
        scan.document.type == DocumentType.SUSPICIOUS || scan.rules.type == DocumentType.SUSPICIOUS
}

internal fun safeContactName(input: String): String? = input.trim().takeIf { text ->
    text.length in 1..80 && text.any(Char::isLetter) && text.none {
        it.isISOControl() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069'
    }
}

internal fun normalizeTrustedPhone(input: String): String? {
    val number = buildString {
        for (char in input.trim()) {
            val digit = Character.digit(char, 10)
            when {
                digit >= 0 -> append(digit)
                char == '+' && isEmpty() -> append(char)
                char in " -()" -> Unit
                else -> return null
            }
        }
    }
    val indian = Regex("""(?:\+91|0)?([6-9]\d{9})""").matchEntire(number)
    if (indian != null) return "+91" + indian.groupValues[1]
    if (number.startsWith("+91")) return null
    return number.takeIf { Regex("""\+[1-9]\d{7,14}""").matches(it) }
}
