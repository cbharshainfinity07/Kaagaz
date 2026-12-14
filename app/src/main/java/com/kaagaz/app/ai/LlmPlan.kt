package com.kaagaz.app.ai

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.kaagaz.app.data.DocumentResult
import com.kaagaz.app.data.DocumentType
import java.io.IOException
import java.io.StringReader
import java.math.BigDecimal
import java.text.BreakIterator
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Locale

internal enum class ActionType { REMINDER, UPI_PAY, SAVE, FAMILY_ALERT }

internal data class SuggestedAction(val type: ActionType, val label: String)

internal data class LlmPlan(
    val docType: DocumentType,
    val sender: String?,
    val amountInr: BigDecimal?,
    val dueDate: LocalDate?,
    val summarySimple: String,
    val requiredAction: String?,
    val riskFlags: List<String>,
    val suggestedActions: List<SuggestedAction>,
) {
    fun agreesWith(rules: DocumentResult): Boolean {
        val amountMatches = amountInr == null || rules.amountInr == null || amountInr.compareTo(rules.amountInr) == 0
        val dateMatches = dueDate == null || rules.dueDate == null || dueDate == rules.dueDate
        val paymentIsGrounded = suggestedActions.none { it.type == ActionType.UPI_PAY } ||
            (docType == DocumentType.UTILITY_BILL && rules.type == DocumentType.UTILITY_BILL &&
                !rules.risk.isRisky && rules.upiId != null && rules.upiWasLabeled &&
                rules.amountWasLabeled && (rules.amountInr?.signum() ?: 0) > 0)
        return amountMatches && dateMatches && paymentIsGrounded
    }

    fun mergeWith(rules: DocumentResult): DocumentResult {
        val risk = rules.risk.withModel(riskFlags, docType == DocumentType.SUSPICIOUS)
        val type = if (risk.isRisky) {
            DocumentType.SUSPICIOUS
        } else {
            docType
        }
        return rules.copy(
            type = type,
            sender = rules.sender ?: sender,
            amountInr = rules.amountInr ?: amountInr,
            dueDate = rules.dueDate ?: dueDate,
            risk = risk,
            requiredAction = if (type == DocumentType.OTHER) null else rules.requiredAction ?: requiredAction,
            isKycNotice = type == DocumentType.BANK_OR_GOVT_NOTICE && rules.isKycNotice,
        )
    }
}

internal object LlmPlanJson {
    private val keys = setOf(
        "doc_type", "sender", "amount_inr", "due_date", "summary_simple", "required_action",
        "risk_flags", "suggested_actions",
    )
    private val actionKeys = setOf("type", "label")
    private val isoDate = Regex("""[0-9]{4}-[0-9]{2}-[0-9]{2}""")
    private val maximumAmount = BigDecimal("1000000000000")

    fun parse(raw: String): LlmPlan? {
        if (raw.length > 4096 || raw.trim().firstOrNull() != '{' || raw.trim().lastOrNull() != '}') return null
        return try {
            JsonReader(StringReader(raw)).use { reader ->
                reader.strictness = Strictness.STRICT
                readPlan(reader)
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: DateTimeParseException) {
            null
        }
    }

    private fun readPlan(reader: JsonReader): LlmPlan {
        var type: DocumentType? = null
        var sender: String? = null
        var amount: BigDecimal? = null
        var date: LocalDate? = null
        var summary: String? = null
        var requiredAction: String? = null
        var flags = emptyList<String>()
        var actions = emptyList<SuggestedAction>()
        reader.readObject(keys) { key ->
            when (key) {
                "doc_type" -> type = DocumentType.valueOf(reader.readText(32))
                "sender" -> sender = reader.readNullable { readText(150) }
                "amount_inr" -> amount = reader.readNullable { readAmount() }
                "due_date" -> date = reader.readNullable { readDate() }
                "summary_simple" -> summary = reader.readText(220).also(::checkSentenceLimit)
                "required_action" -> requiredAction = reader.readNullable { readText(200) }
                "risk_flags" -> flags = reader.readArray(8) { readText(100) }
                "suggested_actions" -> actions = reader.readArray(4) { readAction() }
            }
        }
        check(reader.peek() == JsonToken.END_DOCUMENT)
        val docType = checkNotNull(type)
        check(docType != DocumentType.OTHER || actions.isEmpty())
        check(actions.map(SuggestedAction::type).distinct().size == actions.size)
        check((flags.isEmpty() && docType != DocumentType.SUSPICIOUS) || actions.none { it.type == ActionType.UPI_PAY })
        return LlmPlan(docType, sender, amount, date, checkNotNull(summary), requiredAction, flags, actions)
    }

    private fun JsonReader.readAction(): SuggestedAction {
        var type: ActionType? = null
        var label: String? = null
        readObject(actionKeys) { key ->
            when (key) {
                "type" -> type = ActionType.valueOf(readText(24))
                "label" -> label = readText(80)
            }
        }
        return SuggestedAction(checkNotNull(type), checkNotNull(label))
    }

    private inline fun JsonReader.readObject(expected: Set<String>, consumeField: (String) -> Unit) {
        check(peek() == JsonToken.BEGIN_OBJECT)
        beginObject()
        val seen = mutableSetOf<String>()
        while (hasNext()) {
            val key = nextName()
            check(key in expected && seen.add(key))
            consumeField(key)
        }
        endObject()
        check(seen == expected)
    }

    private inline fun <T> JsonReader.readArray(limit: Int, item: JsonReader.() -> T): List<T> {
        check(peek() == JsonToken.BEGIN_ARRAY)
        beginArray()
        val values = mutableListOf<T>()
        while (hasNext()) {
            check(values.size < limit)
            values.add(item())
        }
        endArray()
        return values
    }

    private inline fun <T> JsonReader.readNullable(value: JsonReader.() -> T): T? {
        if (peek() != JsonToken.NULL) return value()
        nextNull()
        return null
    }

    private fun JsonReader.readText(limit: Int): String {
        check(peek() == JsonToken.STRING)
        val text = nextString().trim()
        check(text.length in 1..limit)
        text.forEachIndexed { index, character ->
            check(!character.isISOControl() && character !in '\u202A'..'\u202E' && character !in '\u2066'..'\u2069')
            if (character.isHighSurrogate()) check(text.getOrNull(index + 1)?.isLowSurrogate() == true)
            if (character.isLowSurrogate()) check(text.getOrNull(index - 1)?.isHighSurrogate() == true)
        }
        return text
    }

    private fun JsonReader.readDate(): LocalDate {
        check(peek() == JsonToken.STRING)
        val date = nextString()
        check(isoDate.matches(date))
        return LocalDate.parse(date).also { check(it.year > 0) }
    }

    private fun JsonReader.readAmount(): BigDecimal {
        check(peek() == JsonToken.NUMBER)
        val literal = nextString()
        check(literal.length <= 32)
        val amount = literal.toBigDecimal()
        check(amount.signum() >= 0 && amount <= maximumAmount)
        val normalized = amount.stripTrailingZeros()
        check(normalized.scale() <= 2)
        return normalized
    }

    private fun checkSentenceLimit(summary: String) {
        val iterator = BreakIterator.getSentenceInstance(Locale.ROOT)
        iterator.setText(summary)
        var count = 0
        while (iterator.next() != BreakIterator.DONE) {
            check(++count <= 2)
        }
    }
}
