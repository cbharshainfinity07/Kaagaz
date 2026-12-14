package com.kaagaz.app.risk

import com.kaagaz.app.ai.LlmPlanJson
import com.kaagaz.app.data.DocumentType
import com.kaagaz.app.data.RuleBasedExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScamRulesTest {
    @Test
    fun similarPhrasesHaveDifferentRiskOutcomes() {
        val pairs = listOf(
            Triple("Do not reply with your OTP.", "Reply with your OTP.", RuleRiskFlag.CREDENTIAL_REQUEST),
            Triple("ओटीपी साझा करें नहीं।", "ओटीपी साझा करें।", RuleRiskFlag.CREDENTIAL_REQUEST),
            Triple("Your account will not be blocked.", "Your account will be blocked.", RuleRiskFlag.THREAT),
            Triple("Respond within 24 hours.", "Pay within 24 hours.", RuleRiskFlag.URGENT_PAYMENT),
            Triple("Payment support: 11-00000000", "Pay to: 11-00000000", RuleRiskFlag.OFFICIAL_DIRECT_PAYMENT),
            Triple("Email: help@service.example.in", "Go to service.example.in", RuleRiskFlag.LINK),
        )
        for ((benign, risky, flag) in pairs) {
            assertEquals(benign, emptySet<RuleRiskFlag>(), ScamRules.inspect(listOf(benign), true).rules)
            assertEquals(risky, setOf(flag), ScamRules.inspect(listOf(risky), true).rules)
        }
    }

    @Test
    fun wrappedPaymentDestinationsDependOnWhoClaimsToSendTheNotice() {
        for (destination in listOf("demo.agent@exampleupi", "11-00000000")) {
            val lines = listOf("Payment via:", destination)
            assertEquals(destination, emptySet<RuleRiskFlag>(), ScamRules.inspect(lines, false).rules)
            assertEquals(destination, setOf(RuleRiskFlag.OFFICIAL_DIRECT_PAYMENT), ScamRules.inspect(lines, true).rules)
        }
    }

    @Test(timeout = 5000)
    fun findsEveryRiskReasonAtTheEndOfLongOcrInput() {
        val text = buildList {
            add("Sender: Example Meadow Bank")
            add("Account notice")
            repeat(400) { add("Reference #$it ■ Never share your OTP. Email: help@example.invalid") }
        }
        val clean = RuleBasedExtractor.extract(text.joinToString("\n"))
        assertEquals(DocumentType.BANK_OR_GOVT_NOTICE, clean.type)
        assertFalse(clean.risk.isRisky)
        val suspicious = RuleBasedExtractor.extract(
            (text + listOf(
                "Pay within 24 hours or your account will be blocked.",
                "Payment via:", "demo.recovery@exampleupi",
                "Provide your password.",
                "Visit https://example.invalid/check",
            )).joinToString("\n"),
        )
        assertEquals(DocumentType.SUSPICIOUS, suspicious.type)
        assertEquals(RuleRiskFlag.entries.toSet(), suspicious.risk.rules)
    }

    @Test
    fun combinesIndependentWarningReasonsFromOneNotice() {
        val text = """
            From: Sample Bank
            Account notice
            Pay within 24 hours to 98765 43210 or your account will be blocked.
            Send us your OTP.
            Visit bit.ly/sample
        """.trimIndent()
        val document = RuleBasedExtractor.extract(text)
        assertEquals(DocumentType.SUSPICIOUS, document.type)
        assertEquals(RuleRiskFlag.entries.toSet(), document.risk.rules)
    }

    @Test
    fun identifiesHindiPaymentPressureAcrossOcrLines() {
        val document = RuleBasedExtractor.extract("बैंक नोटिस\n२४ घंटे के अंदर\nभुगतान करें।")
        assertEquals(setOf(RuleRiskFlag.URGENT_PAYMENT), document.risk.rules)
    }

    @Test
    fun identifiesGovernmentUpiPaymentWithoutUrgency() {
        val document = RuleBasedExtractor.extract("Sender: Example Municipal Department\nPay by UPI demo@sampleupi")
        assertEquals(setOf(RuleRiskFlag.OFFICIAL_DIRECT_PAYMENT), document.risk.rules)
    }

    @Test
    fun everydayBillWithUpiAndFutureDeadlineStaysUnflagged() {
        val text = "Sample Electricity\nAmount due ₹300\nDue date 1 Feb 2027\nPay by UPI demo@sampleupi"
        assertFalse(RuleBasedExtractor.extract(text).risk.isRisky)
    }

    @Test
    fun footerEmailAndSupportNumberAloneAreNotPaymentDestinations() {
        val text = "Sample Bank Notice\nPlease submit your KYC documents.\nEmail: help@example.org\nSupport: 98765 43210\nNever share your OTP."
        assertFalse(RuleBasedExtractor.extract(text).risk.isRisky)
    }

    @Test
    fun findsBareAndShortenedLinksWithoutFlaggingPlainEmail() {
        for (link in listOf("https://payments.example.com", "payment.example.in", "tinyurl.com/demo")) {
            assertEquals(setOf(RuleRiskFlag.LINK), ScamRules.inspect(listOf(link), false).rules)
        }
        assertFalse(ScamRules.inspect(listOf("example@payment.example.in"), false).isRisky)
    }

    @Test
    fun genuineWarningsAboutSecretsStayUnflagged() {
        assertFalse(ScamRules.inspect(listOf("Never enter your PIN. Do not share your OTP."), true).isRisky)
        assertFalse(ScamRules.inspect(listOf("Your account will not be blocked."), true).isRisky)
        assertFalse(ScamRules.inspect(listOf("ओटीपी साझा करें नहीं।"), true).isRisky)
    }

    @Test
    fun modelAddsReasonsAndCannotClearDeterministicWarning() {
        val rules = RuleBasedExtractor.extract("Sample Bank Notice.\nSend us your OTP.")
        val ai = checkNotNull(LlmPlanJson.parse(
            """{"doc_type":"OTHER","sender":null,"amount_inr":null,"due_date":null,"summary_simple":"Paperwork.","required_action":null,"risk_flags":["Suspicious payer","suspicious payer"],"suggested_actions":[]}""",
        ))
        val merged = ai.mergeWith(rules)
        assertEquals(DocumentType.SUSPICIOUS, merged.type)
        assertEquals(setOf(RuleRiskFlag.CREDENTIAL_REQUEST), merged.risk.rules)
        assertEquals(listOf("Suspicious payer"), merged.risk.modelFlags)
        assertTrue(ai.copy(riskFlags = emptyList()).mergeWith(rules).risk.isRisky)
    }

    @Test
    fun modelClassificationAloneCanTriggerWarning() {
        val rules = RuleBasedExtractor.extract("A page without enough detail")
        val ai = checkNotNull(LlmPlanJson.parse(
            """{"doc_type":"SUSPICIOUS","sender":null,"amount_inr":null,"due_date":null,"summary_simple":"Verify this page.","required_action":null,"risk_flags":[],"suggested_actions":[]}""",
        ))
        assertTrue(ai.mergeWith(rules).risk.modelMarkedSuspicious)
        assertEquals(DocumentType.SUSPICIOUS, ai.mergeWith(rules).type)
    }
}
