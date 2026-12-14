package com.kaagaz.app.data

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.kaagaz.app.actions.ActionBlock
import com.kaagaz.app.actions.ActionPolicy
import com.kaagaz.app.actions.ScanActions
import com.kaagaz.app.ai.ActionType
import java.time.LocalDate
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class DocumentSamplesTest(private val id: String, private val expected: JsonObject) {
    @Test
    fun extractsAllFieldsAndRiskReasons() {
        assertSample(load("$id.txt"), id)
    }

    @Test
    fun keepsTheSameResultWithOcrLayoutNoise() {
        val random = Random(8015)
        val lines = load("$id.txt").trimEnd().lines()
        repeat(40) { variation ->
            val lineBreak = if (variation % 2 == 0) "\r\n" else "\n"
            val noisyText = buildList {
                add("■ ${random.nextInt(1000, 9999)} ॥")
                for (line in lines) {
                    val digitScript = if (random.nextBoolean()) '०' else '0'
                    val converted = line.map { character ->
                        val digit = Character.digit(character, 10)
                        if (digit in 0..9) digitScript + digit else character
                    }.joinToString("")
                    if (random.nextBoolean()) add("\t ")
                    add(" ".repeat(random.nextInt(5)) + converted + "\t".repeat(random.nextInt(3)))
                }
                add("॥ ${random.nextInt(1000, 9999)} ■")
            }.joinToString(lineBreak)
            assertSample(noisyText, "$id / seed 8015 / variation $variation")
        }
    }

    @Test
    fun usesRiskAndExactExtractionToControlUpiDrafts() {
        val result = RuleBasedExtractor.extract(load("$id.txt"))
        val scan = ScanActions(id, result, result, listOf(ActionType.UPI_PAY))
        val actions = ActionPolicy.options(scan, LocalDate.of(2027, 1, 1))
        val paymentAction = actions.singleOrNull { it.type == ActionType.UPI_PAY }
        val draft = ActionPolicy.payment(scan)

        when {
            expected.get("paymentDraft").asBoolean -> {
                requireNotNull(draft) { "$id must offer a UPI draft" }
                requireNotNull(paymentAction) { "$id must offer a UPI action" }
                assertNull(id, paymentAction.block)
                assertEquals(id, expectedField("upi"), draft.id)
                assertEquals(id, expectedField("sender"), draft.payee)
                val expectedAmount = checkNotNull(expectedField("amount")).toBigDecimal()
                assertEquals(id, 0, expectedAmount.compareTo(draft.amount))
            }
            expected.getAsJsonArray("flags").size() > 0 -> {
                assertNull(id, draft)
                assertEquals(id, ActionBlock.RISK, paymentAction?.block)
                assertEquals(id, ActionType.FAMILY_ALERT, actions.firstOrNull()?.type)
            }
            else -> {
                assertNull(id, draft)
                if (expectedField("type") == "UTILITY_BILL") {
                    assertEquals(id, ActionBlock.MISSING_PAYMENT_DETAILS, paymentAction?.block)
                } else {
                    assertNull(id, paymentAction)
                }
            }
        }
    }

    private fun assertSample(text: String, context: String) {
        val actual = RuleBasedExtractor.extract(text)
        val fields = mapOf(
            "type" to actual.type.name,
            "sender" to actual.sender,
            "amount" to actual.amountInr?.toPlainString(),
            "date" to actual.dueDate?.toString(),
            "consumer" to actual.consumerNumber,
            "purpose" to actual.purpose,
            "required" to actual.requiredAction,
            "upi" to actual.upiId,
        )
        for ((field, value) in fields) {
            assertEquals("$context / $field", expectedField(field), value)
        }
        val flags = expected.getAsJsonArray("flags").map { it.asString }.toSet()
        assertEquals("$context / flags", flags, actual.risk.rules.map { it.name }.toSet())
        assertEquals("$context / risky", flags.isNotEmpty(), actual.risk.isRisky)
        assertEquals("$context / KYC", expected.get("kyc").asBoolean, actual.isKycNotice)
    }

    private fun expectedField(name: String): String? =
        checkNotNull(expected.get(name)) { "$id is missing an expectation for $name" }
            .takeUnless { it.isJsonNull }?.asString

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any>> {
            val samples = JsonParser.parseString(load("expected.json")).asJsonArray.map { it.asJsonObject }
            val ids = samples.map { it.get("id").asString }
            check(ids.toSet().size == 6 && ids.size == 6) { "Expected six distinct camera samples" }
            check(listOf("bill-", "notice-", "scam-").all { prefix -> ids.count { it.startsWith(prefix) } == 2 }) {
                "Expected two bills, two genuine notices, and two scams"
            }
            return samples.zip(ids).map { (sample, id) -> arrayOf(id, sample) }
        }

        private fun load(file: String): String =
            checkNotNull(DocumentSamplesTest::class.java.getResource("/document-samples/$file")) {
                "Missing camera sample resource $file"
            }.readText(Charsets.UTF_8)
    }
}
