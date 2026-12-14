package com.kaagaz.app.actions

import com.kaagaz.app.ai.ActionType
import com.kaagaz.app.data.DocumentResult
import com.kaagaz.app.data.DocumentType
import com.kaagaz.app.data.RuleBasedExtractor
import com.kaagaz.app.risk.DocumentRisk
import com.kaagaz.app.risk.RuleRiskFlag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class ActionPolicyTest {
    private val today = LocalDate.of(2026, 12, 14)
    private val verifiedBill = RuleBasedExtractor.extract(
        "Sender: Example Electricity\nElectricity bill\nAmount due: ₹1,250.50\nDue date: 15 Jan 2027\nUPI ID: test.bill@exampleupi",
    )

    @Test
    fun draftsOnlyTheExactBilledAmountAndLabeledAddress() {
        val payment = checkNotNull(ActionPolicy.payment(scan(verifiedBill)))
        assertEquals("test.bill@exampleupi", payment.id)
        assertEquals("Example Electricity", payment.payee)
        assertEquals("1250.5", payment.amount.toPlainString())
        assertNull(ActionPolicy.payment(scan(verifiedBill.copy(upiId = "different@exampleupi"), verifiedBill)))
        assertNull(ActionPolicy.payment(scan(verifiedBill.copy(amountInr = BigDecimal.ONE), verifiedBill)))
    }

    @Test
    fun modelAloneCannotSupplyPaymentAmountOrAddress() {
        val missingAmount = verifiedBill.copy(amountInr = null)
        val missingAddress = verifiedBill.copy(upiId = null, upiWasLabeled = false)
        assertNull(ActionPolicy.payment(scan(verifiedBill, missingAmount)))
        assertNull(ActionPolicy.payment(scan(verifiedBill, missingAddress)))
        assertNull(ActionPolicy.payment(scan(verifiedBill.copy(upiWasLabeled = false))))
        assertNull(ActionPolicy.payment(scan(verifiedBill.copy(amountWasLabeled = false))))
        assertNull(ActionPolicy.payment(scan(verifiedBill.copy(sender = null))))
        assertNull(ActionPolicy.payment(scan(verifiedBill.copy(upiId = "bad@upi&am=1"))))
    }

    @Test
    fun bothRiskSourcesIndependentlyBlockPaymentsEvenIfThePlanPrefersUpi() {
        val modelRisk = verifiedBill.copy(risk = DocumentRisk(modelFlags = listOf("suspicious request")))
        val ruleRisk = verifiedBill.copy(risk = DocumentRisk(rules = setOf(RuleRiskFlag.LINK)))
        val cases = listOf(scan(modelRisk, verifiedBill), scan(verifiedBill, ruleRisk))
        cases.forEach { flagged ->
            assertNull(ActionPolicy.payment(flagged))
            val options = ActionPolicy.options(flagged, today)
            assertEquals(ActionType.FAMILY_ALERT, options.first().type)
            assertEquals(ActionBlock.RISK, options.single { it.type == ActionType.UPI_PAY }.block)
        }
    }

    @Test
    fun paymentRejectsZeroAndNonRupeeFractionAndAllowsOnePaisa() {
        assertNull(ActionPolicy.payment(scan(verifiedBill.copy(amountInr = BigDecimal.ZERO))))
        assertNull(ActionPolicy.payment(scan(verifiedBill.copy(amountInr = BigDecimal("0.001")))))
        assertNotNull(ActionPolicy.payment(scan(verifiedBill.copy(amountInr = BigDecimal("0.01")))))
    }

    @Test
    fun unknownDocumentsHaveNoActionsAndLateRemindersAreBlocked() {
        val unknown = RuleBasedExtractor.extract("A club flyer")
        assertEquals(emptyList<ActionOption>(), ActionPolicy.options(scan(unknown), today))
        val pastBill = verifiedBill.copy(dueDate = today.minusDays(1))
        val pastOption = ActionPolicy.options(scan(pastBill), today).single { it.type == ActionType.REMINDER }
        assertEquals(ActionBlock.PAST_DEADLINE, pastOption.block)
        val todayOption = ActionPolicy.options(scan(verifiedBill.copy(dueDate = today)), today).single {
            it.type == ActionType.REMINDER
        }
        assertNull(todayOption.block)
        assertNull(ActionPolicy.payment(scan(verifiedBill.copy(type = DocumentType.BANK_OR_GOVT_NOTICE))))
    }

    @Test
    fun trustedNumbersNormalizeWithoutAcceptingDialStringsOrRecipientLists() {
        assertEquals("+919876543210", normalizeTrustedPhone("९८७६५ ४३२१०"))
        assertEquals("+919876543210", normalizeTrustedPhone("09876543210"))
        assertEquals("+919876543210", normalizeTrustedPhone("+91 (98765) 43210"))
        assertEquals("+447700900123", normalizeTrustedPhone("+44 7700 900123"))
        for (invalid in listOf("+91123", "123", "*123#", "9876543210;9876543211", "9876543210 ext 2", "smsto:9876543210")) {
            assertNull(invalid, normalizeTrustedPhone(invalid))
        }
    }

    private fun scan(document: DocumentResult, rules: DocumentResult = document) =
        ScanActions("sample", document, rules, listOf(ActionType.UPI_PAY))
}
