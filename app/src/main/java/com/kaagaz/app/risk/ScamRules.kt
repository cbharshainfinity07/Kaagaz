package com.kaagaz.app.risk

import java.util.Locale

internal enum class RuleRiskFlag {
    CREDENTIAL_REQUEST,
    URGENT_PAYMENT,
    THREAT,
    OFFICIAL_DIRECT_PAYMENT,
    LINK,
}

internal data class DocumentRisk(
    val rules: Set<RuleRiskFlag> = emptySet(),
    val modelFlags: List<String> = emptyList(),
    val modelMarkedSuspicious: Boolean = false,
) {
    val isRisky: Boolean
        get() = rules.isNotEmpty() || modelFlags.isNotEmpty() || modelMarkedSuspicious

    fun withModel(flags: List<String>, markedSuspicious: Boolean): DocumentRisk = copy(
        modelFlags = (modelFlags + flags).distinctBy { it.trim().lowercase(Locale.ROOT) },
        modelMarkedSuspicious = modelMarkedSuspicious || markedSuspicious,
    )
}

internal object ScamRules {
    private val credentialRequest = rule(
        """\b(?:share|send|provide|tell|give|enter|submit|confirm|reply with)\h+(?:(?:us|me|your|the|a|with)\h+){0,4}(?:otp|(?:upi[- ]?)?pin|password|one[- ]time password)\b|(?:ओटीपी|ओ\.टी\.पी\.|पिन|पासवर्ड)\h+(?:हमें\h+)?(?:भेजें|बताएँ|बताएं|साझा करें|दर्ज करें)""",
    )
    private val negation = rule("""\b(?:never|do not|don['’]t|not|will not)\b|कभी नहीं|नहीं|मत""")
    private val payment = rule(
        """\b(?:pay(?!\h+attention)|send money|transfer (?:money|funds)|make (?:a |the )?payment|payment (?:must|is required|required|to release)|payment via|payable via)\b|(?:भुगतान|पैसे जमा|राशि जमा)\h+करें|पैसे भेजें|भुगतान करना होगा""",
    )
    private val urgency = rule(
        """\b(?:immediately|right now|within\h+(?:24|12|2|1)\h+hours?|within\h+(?:15|30|60)\h+minutes?)\b|तुरंत|फ़ौरन|फौरन|तत्काल|(?:24|12|2|1)\h*घंट(?:ा|े|ों)\h*के\h*(?:भीतर|अंदर)""",
    )
    private val threat = rule(
        """\b(?:arrest(?:ed)?|police\h+(?:case|action|complaint)|(?:police|officers)\h+will|report you to (?:the )?police|legal action|(?:your\h+)?account\b[^.!?]{0,35}\b(?:blocked|suspended|frozen|closed))\b|गिर[फ़फ]्तार|पुलिस\h+(?:केस|कार्रवाई)|कानूनी कार्रवाई|खाता[^।.!?]{0,26}(?:बंद|ब्लॉक|फ्रीज)""",
    )
    private val url = rule(
        """\b(?:https?://|www\.|(?:bit\.ly|tinyurl\.com|t\.co|goo\.gl|ow\.ly|is\.gd|cutt\.ly|rebrand\.ly|rb\.gy)/)[^<>\s।]+""",
    )
    private val bareDomain = rule(
        """(?<![@\p{L}\p{N}._-])(?:[a-z0-9-]+\.)+(?:com|in|net|org|gov|co|app)(?![a-z0-9_-]|\.[a-z0-9])""",
    )
    private val address = rule(
        """(?<![a-z0-9._+@-])[a-z0-9][a-z0-9._-]{1,255}@[a-z][a-z0-9]{1,63}(?![a-z0-9_@-]|\.[a-z0-9])""",
    )
    private val phoneNumber = Regex(
        """(?<![\d-])(?:(?:\+91|0)[ -]?)?(?:[6-9]\d{4}[ -]?\d{5}|1[68]00[ -]?\d{3}[ -]?\d{4}|[1-5]\d{1,3}[ -]\d{6,8})(?![\d-])""",
    )
    private val paymentContact = rule("""\b(?:pay|payment|transfer|send money|upi|vpa)\b|भुगतान|यूपीआई|पैसे भेजें""")
    private val supportContact = rule("""\b(?:helpline|customer (?:care|service)|support|enquiries|inquiries)\b|हेल्पलाइन|ग्राहक सेवा|सहायता""")

    fun inspect(lines: List<String>, claimsBankOrGovernment: Boolean): DocumentRisk {
        // Keep neighboring lines together so OCR line wrapping does not hide short demands.
        val text = lines.joinToString(" ")
        val urgentPayment = (lines.any { payment.hasAffirmativeMatch(it) } || payment.hasAffirmativeMatch(text)) &&
            urgency.containsMatchIn(text)
        return DocumentRisk(
            rules = buildSet {
                if (lines.any { credentialRequest.hasAffirmativeMatch(it) } || credentialRequest.hasAffirmativeMatch(text)) {
                    add(RuleRiskFlag.CREDENTIAL_REQUEST)
                }
                if (urgentPayment) add(RuleRiskFlag.URGENT_PAYMENT)
                if (lines.any { threat.hasAffirmativeMatch(it) } || threat.hasAffirmativeMatch(text)) add(RuleRiskFlag.THREAT)
                if (claimsBankOrGovernment && lines.indices.any { asksForDirectPayment(lines, it) }) {
                    add(RuleRiskFlag.OFFICIAL_DIRECT_PAYMENT)
                }
                if (url.containsMatchIn(text) || bareDomain.containsMatchIn(text)) add(RuleRiskFlag.LINK)
            },
        )
    }

    private fun asksForDirectPayment(lines: List<String>, index: Int): Boolean {
        val line = lines[index]
        if (supportContact.containsMatchIn(line)) return false
        if (!address.containsMatchIn(line) && !phoneNumber.containsMatchIn(line)) return false
        if (paymentContact.hasAffirmativeMatch(line)) return true

        val previous = lines.getOrNull(index - 1).orEmpty().trimEnd()
        val contact = line.trimEnd('.', '!', '।')
        val contactOnly = address.matches(contact) || phoneNumber.matches(contact)
        return contactOnly && previous.endsWith(':') && paymentContact.hasAffirmativeMatch(previous)
    }

    private fun Regex.hasAffirmativeMatch(text: String): Boolean = findAll(text).any { match ->
        val before = text.substring((match.range.first - 55).coerceAtLeast(0), match.range.first)
            .substringAfterLastClause()
        val after = text.substring(match.range.last + 1, (match.range.last + 20).coerceAtMost(text.length))
            .trimStart()
        !negation.containsMatchIn(before) && !negation.containsMatchIn(match.value) &&
            !after.startsWith("नहीं") && !after.startsWith("न करें")
    }

    private fun String.substringAfterLastClause(): String =
        substring(indexOfLast { it in ".!?;\n।" } + 1)

    private fun rule(text: String) = Regex(text, RegexOption.IGNORE_CASE)
}
