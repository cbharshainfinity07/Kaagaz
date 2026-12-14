package com.kaagaz.app.data

import com.kaagaz.app.risk.ScamRules
import java.math.BigDecimal
import java.time.DateTimeException
import java.time.LocalDate
import java.util.Locale

internal object RuleBasedExtractor {
    private const val FIELD_SEPARATOR = """\h*[:：=-]\h*"""
    private val senderLabel = pattern("""^\h*(?:provider|sender|from|issued by|bill(?:ed)? by|प्रदाता|प्रेषक|जारीकर्ता|जारी करने वाला)$FIELD_SEPARATOR""")
    private val purposeLabel = pattern("""^\h*(?:subject|purpose|re|विषय|उद्देश्य)$FIELD_SEPARATOR""")
    private val actionLabel = pattern("""^\h*(?:required action|action required|what(?: you)? (?:must|need to) do|ज़रूरी कार्रवाई|आवश्यक कार्रवाई|क्या करें)$FIELD_SEPARATOR""")
    private val consumerLabel = pattern(
        """(?:\b(?:consumer|customer|subscriber|service connection)\h*(?:no\.?|number|id|#)|(?:उपभोक्ता|ग्राहक|कनेक्शन)\h*(?:संख्या|क्रमांक|नंबर|नं\.?))\h*[:：#=-]?\h*""",
    )
    private val consumerId = Regex("""^[\w/-]{3,32}(?![\w/-])""")
    private val service = pattern(
        """\b(?:utility bill|electricity|electric|power|discom|energy charges|water supply|gas|piped gas|mobile|telephone|telecom|postpaid|broadband|bsnl|airtel|jio|vi postpaid)\b|बिजली|विद्युत|गैस|दूरसंचार|फोन बिल|फ़ोन बिल|पानी का बिल""",
    )
    private val bill = pattern("""\b(?:utility bill|bill(?:ing)?|invoice|meter(?:ed)?|amount payable|amount due)\b|बिल|देय राशि|मीटर|भुगतान योग्य""")
    private val institution = pattern(
        """\b(?:bank(?:ing)?|branch|sbi|hdfc|icici|axis bank|rbi|department|government|govt\.?|municipal|municipality|panchayat|collector(?:ate)?|ministry|income tax)\b|बैंक|शाखा|भारतीय स्टेट|एसबीआई|सरकार|विभाग|नगर निगम|नगर पालिका|पंचायत|मंत्रालय|आयकर""",
    )
    private val notice = pattern("""\b(?:notice|letter|notification|penalty|fine|deadline|verification|update|submit)\b|नोटिस|सूचना|पत्र|जुर्माना|दंड|अंतिम तिथि|अंतिम तारीख|सत्यापन|जमा करें""")
    private val kyc = pattern("""\bK\h*\.?\h*Y\h*\.?\h*C\b|के\s*वाई\s*सी|केवाईसी""")
    private val genericHeading = pattern(
        """^(?:(?:electricity|water|gas|mobile|phone|telephone|utility|postpaid|बिजली|गैस)\h+)?(?:bill|invoice|notice|statement|बिल|नोटिस|सूचना)(?:\h+(?:statement|copy))?$""",
    )

    private const val MONEY = """(?:₹|(?<![\p{L}])(?:INR|Rs\.?|रु\.?|रुपये|रुपए)(?![\p{L}]))"""
    private const val NUMBER = """((?:\d{1,2}(?:,\d{2}){1,4},\d{3}|\d{1,3}(?:,\d{3}){1,4}|\d{1,13})(?:\.\d{1,2})?)(?![.,]\d|[\d/-])"""
    private val amount = pattern("""$MONEY\h*[:：]?\h*$NUMBER|(?<![\d,./-])$NUMBER\h*$MONEY""")
    private val bareAmount = Regex("""^\h*[:：=]?\h*$NUMBER\h*$""")
    private val preferredAmount = pattern(
        """\b(?:total(?:\h+(?:amount|bill))?\h+(?:due|payable)|(?:net|current)\h+(?:amount|bill)(?:\h+(?:due|payable))?|amount\h+(?:due|payable)|bill\h+amount|balance\h+due|please pay|pay)\b|कुल देय|देय राशि|भुगतान योग्य|बिल राशि|जमा करें|भुगतान करें""",
    )
    private val incidentalAmount = pattern(
        """\b(?:late (?:fee|charge)|after (?:the )?due date|previous (?:balance|bill)|arrears?|surcharge|minimum (?:amount|payment)|tax(?:es)?|discount|rebate|deposit|penalty|gst)\b|विलंब शुल्क|देरी शुल्क|पिछला बकाया|(?<![\p{L}\p{M}])कर(?![\p{L}\p{M}])|छूट|जुर्माना""",
    )

    private val deadline = pattern(
        """\b(?:due date|date due|(?:payment|submission) due|due on|due(?=\h*[:：])|pay by|pay before|last date|deadline|on or before|before or on|(?:submit|respond|complete|update|renew)\b[^.!?:]{0,64}\bby)\b|अंतिम (?:तिथि|तारीख|दिनांक)|देय (?:तिथि|तारीख|दिनांक)|भुगतान की (?:अंतिम )?(?:तिथि|तारीख|दिनांक)|जमा करने की (?:अंतिम )?(?:तिथि|तारीख|दिनांक)""",
    )
    private val afterDueDate = pattern("""\bafter\h+(?:the\h+)?$""")
    private val deadlineValuePrefix = pattern("""^(?:(?:on|by|before)\b|दिनांक|तारीख)\h+""")
    private val hindiUntil = Regex("""^\h*तक(?![\p{L}\p{M}])""")
    private val numericDate = Regex("""(?<![\d/-])(\d{1,2})([/.-])(\d{1,2})\2(\d{4}|\d{2})(?![\d/-])""")
    private val months = mapOf(
        "jan" to 1, "january" to 1, "जनवरी" to 1,
        "feb" to 2, "february" to 2, "फरवरी" to 2, "फ़रवरी" to 2,
        "mar" to 3, "march" to 3, "मार्च" to 3,
        "apr" to 4, "april" to 4, "अप्रैल" to 4,
        "may" to 5, "मई" to 5,
        "jun" to 6, "june" to 6, "जून" to 6,
        "jul" to 7, "july" to 7, "जुलाई" to 7,
        "aug" to 8, "august" to 8, "अगस्त" to 8,
        "sep" to 9, "sept" to 9, "september" to 9, "सितंबर" to 9, "सितम्बर" to 9,
        "oct" to 10, "october" to 10, "अक्टूबर" to 10, "अक्तूबर" to 10,
        "nov" to 11, "november" to 11, "नवंबर" to 11, "नवम्बर" to 11,
        "dec" to 12, "december" to 12, "दिसंबर" to 12, "दिसम्बर" to 12,
    )
    private val namedDate = pattern(
        """(?<![\d/-])(\d{1,2})(?:st|nd|rd|th)?[\h-]+(${months.keys.joinToString("|")})[.]?[\h,-]+(\d{4}|\d{2})(?![\d/-])""",
    )

    private val upi = pattern("""(?<![a-z0-9._+@-])[a-z0-9][a-z0-9._-]{1,255}@[a-z][a-z0-9]{1,63}(?![a-z0-9_@-]|\.[a-z0-9])""")
    private val upiLabel = pattern("""\b(?:upi|vpa|pay to)\b|यूपीआई|भुगतान करें""")
    private val request = pattern(
        """^\h*(?:please\h+|you (?:must|need to)\h+)?(?:submit|provide|visit|bring|upload|complete|update|verify|respond|contact|pay|send|share)\b|(?:जमा|अपडेट|सत्यापित|संपर्क|भुगतान|पूरा)\h+करें|भेजें""",
    )

    fun extract(rawText: String): DocumentResult {
        val lines = normalize(rawText).lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        val text = lines.joinToString("\n")
        val consumerNumber = lines.indices.firstNotNullOfOrNull { index ->
            val line = lines[index]
            val label = consumerLabel.find(line) ?: return@firstNotNullOfOrNull null
            val value = line.substring(label.range.last + 1).ifBlank { lines.getOrNull(index + 1).orEmpty() }
            consumerId.find(value)?.value?.takeIf { it.any(Char::isDigit) }
        }
        val labeledUpi = lines.firstNotNullOfOrNull { line ->
            val label = upiLabel.find(line) ?: return@firstNotNullOfOrNull null
            upi.find(line, label.range.last + 1)?.value
        }
        val isKyc = kyc.containsMatchIn(text)
        val classifiedType = when {
            service.containsMatchIn(text) && (bill.containsMatchIn(text) || consumerNumber != null) ->
                DocumentType.UTILITY_BILL
            isKyc || institution.containsMatchIn(text) && notice.containsMatchIn(text) ->
                DocumentType.BANK_OR_GOVT_NOTICE
            else -> DocumentType.OTHER
        }
        val sender = labeledValue(lines, senderLabel) ?: findHeader(lines, classifiedType)
        val authority = classifiedType == DocumentType.BANK_OR_GOVT_NOTICE ||
            sender?.let(institution::containsMatchIn) == true ||
            (classifiedType == DocumentType.OTHER && lines.take(2).any(institution::containsMatchIn))
        val risk = ScamRules.inspect(lines, claimsBankOrGovernment = authority)
        val type = if (risk.isRisky) DocumentType.SUSPICIOUS else classifiedType
        val amountMatch = findAmount(lines, classifiedType)
        return DocumentResult(
            type = type,
            sender = sender,
            amountInr = amountMatch?.value,
            dueDate = findDeadline(lines),
            consumerNumber = consumerNumber,
            purpose = labeledValue(lines, purposeLabel),
            requiredAction = labeledValue(lines, actionLabel) ?: lines.firstOrNull(request::containsMatchIn)?.take(200),
            upiId = labeledUpi ?: upi.find(text)?.value,
            isKycNotice = type == DocumentType.BANK_OR_GOVT_NOTICE && isKyc,
            risk = risk,
            upiWasLabeled = labeledUpi != null,
            amountWasLabeled = amountMatch?.labeled == true,
        )
    }

    private fun findHeader(lines: List<String>, type: DocumentType): String? {
        val organization = when (type) {
            DocumentType.UTILITY_BILL -> service
            DocumentType.BANK_OR_GOVT_NOTICE, DocumentType.SUSPICIOUS -> institution
            DocumentType.OTHER -> return null
        }
        return lines.take(6).firstOrNull { line ->
            line.length in 4..80 && organization.containsMatchIn(line) &&
                !genericHeading.matches(line) && !notice.containsMatchIn(line) &&
                !preferredAmount.containsMatchIn(line) && !request.containsMatchIn(line)
        }
    }

    private fun labeledValue(lines: List<String>, label: Regex): String? =
        lines.firstNotNullOfOrNull { line ->
            label.find(line)?.let { line.substring(it.range.last + 1).trim().take(200).ifBlank { null } }
        }

    private fun findAmount(lines: List<String>, type: DocumentType): BillAmount? {
        var selected: BigDecimal? = null
        var bestScore = 0
        for ((index, line) in lines.withIndex()) {
            if (bestScore < 2 && !incidentalAmount.containsMatchIn(line)) {
                val label = preferredAmount.find(line)
                val match = label?.let { bareAmount.matchEntire(line.substring(it.range.last + 1)) }
                val value = match?.groupValues?.get(1)?.replace(",", "")?.toBigDecimalOrNull()
                if (value != null) {
                    selected = value
                    bestScore = 2
                }
            }
            var precedingAmountEnd = 0
            for (match in amount.findAll(line)) {
                val precedingText = line.substring(precedingAmountEnd, match.range.first)
                precedingAmountEnd = match.range.last + 1
                val value = (match.groups[1]?.value ?: match.groups[2]?.value)
                    ?.replace(",", "")?.toBigDecimalOrNull() ?: continue
                val previousLine = lines.getOrNull(index - 1).orEmpty()
                val score = when {
                    incidentalAmount.containsMatchIn(precedingText) -> 0
                    preferredAmount.containsMatchIn(precedingText) -> 3
                    precedingText.isBlank() && !amount.containsMatchIn(previousLine) &&
                        incidentalAmount.containsMatchIn(previousLine) -> 0
                    precedingText.isBlank() && !amount.containsMatchIn(previousLine) &&
                        preferredAmount.containsMatchIn(previousLine) && !incidentalAmount.containsMatchIn(previousLine) -> 2
                    type == DocumentType.UTILITY_BILL -> 1
                    else -> 0
                }
                if (score > bestScore) {
                    selected = value
                    bestScore = score
                }
            }
        }
        return selected?.let { BillAmount(it, labeled = bestScore >= 2) }
    }

    private fun findDeadline(lines: List<String>): LocalDate? {
        for ((index, line) in lines.withIndex()) {
            val label = deadline.find(line)
            if (label != null && !afterDueDate.containsMatchIn(line.substring(0, label.range.first))) {
                val afterLabel = line.substring(label.range.last + 1).trimStart(' ', '\t', ':', '=', '-', '：')
                val fieldValue = afterLabel.replaceFirst(deadlineValuePrefix, "")
                findDate(fieldValue)?.takeIf { it.start == 0 }?.let { return it.date }
                if (afterLabel.isEmpty()) {
                    val next = lines.getOrNull(index + 1).orEmpty()
                    findDate(next)?.takeIf { it.start == 0 }?.let { return it.date }
                }
            }
            val datedText = findDate(line)
            if (datedText != null && hindiUntil.containsMatchIn(line.substring(datedText.endExclusive))) {
                return datedText.date
            }
        }
        return null
    }

    private fun findDate(text: String): DatedText? {
        val numeric = numericDate.findAll(text).firstNotNullOfOrNull { match ->
            val (day, _, month, year) = match.destructured
            validDate(day, month.toInt(), year)?.let { DatedText(it, match.range.first, match.range.last + 1) }
        }
        val named = namedDate.findAll(text).firstNotNullOfOrNull { match ->
            val (day, month, year) = match.destructured
            val number = months[month.lowercase(Locale.ROOT)] ?: return@firstNotNullOfOrNull null
            validDate(day, number, year)?.let { DatedText(it, match.range.first, match.range.last + 1) }
        }
        return listOfNotNull(numeric, named).minByOrNull { it.start }
    }

    private fun validDate(day: String, month: Int, year: String): LocalDate? {
        val fullYear = year.toInt() + if (year.length == 2) 2000 else 0
        if (fullYear !in 1900..2199) return null
        return try {
            LocalDate.of(fullYear, month, day.toInt())
        } catch (_: DateTimeException) {
            null
        }
    }

    private fun normalize(rawText: String): String = buildString(rawText.length) {
        for (character in rawText) {
            val digit = Character.digit(character, 10)
            append(
                when {
                    digit >= 0 -> '0' + digit
                    character in "–—−" -> '-'
                    else -> character
                },
            )
        }
    }

    private data class DatedText(val date: LocalDate, val start: Int, val endExclusive: Int)
    private data class BillAmount(val value: BigDecimal, val labeled: Boolean)
}

private fun pattern(value: String) = Regex(value, RegexOption.IGNORE_CASE)
