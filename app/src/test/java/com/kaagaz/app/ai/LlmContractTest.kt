package com.kaagaz.app.ai

import com.kaagaz.app.data.DocumentType
import com.kaagaz.app.data.RuleBasedExtractor
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.random.Random

internal const val VALID_BILL = """{"doc_type":"UTILITY_BILL","sender":"Demo Power","amount_inr":850,"due_date":"2027-01-15","summary_simple":"The bill shows ₹850 due on 15 January.","required_action":null,"risk_flags":[],"suggested_actions":[{"type":"REMINDER","label":"Set a reminder"}]}"""

@RunWith(Parameterized::class)
class InvalidLlmResponseTest(private val name: String, private val json: String) {
    @Test
    fun rejectsInvalidSchema() {
        assertNull(name, LlmPlanJson.parse(json))
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<String>> = listOf(
            "empty" to "",
            "prose before JSON" to "Here you go:\n$VALID_BILL",
            "markdown fences" to ("\u0060\u0060\u0060json\n$VALID_BILL\n\u0060\u0060\u0060"),
            "second object" to "$VALID_BILL{}",
            "nonstandard comment" to "{ /*note*/ " + VALID_BILL.substring(1),
            "trailing comma" to VALID_BILL.dropLast(1) + ",}",
            "missing required nullable field" to VALID_BILL.replace("\"required_action\":null,", ""),
            "unknown field" to VALID_BILL.replace("\"sender\":\"Demo Power\"", "\"sender\":\"Demo Power\",\"destination\":\"example\""),
            "duplicate escaped key" to VALID_BILL.replace("\"sender\":\"Demo Power\"", "\"sender\":\"Demo Power\",\"s\\u0065nder\":null"),
            "duplicate inside action" to VALID_BILL.replace("\"label\":\"Set a reminder\"", "\"label\":\"Set a reminder\",\"label\":\"again\""),
            "unknown nested field" to VALID_BILL.replace("\"label\":\"Set a reminder\"", "\"label\":\"Set a reminder\",\"link\":\"sample\""),
            "unknown type" to VALID_BILL.replace("UTILITY_BILL", "ELECTRICITY"),
            "other with actions" to VALID_BILL.replace("UTILITY_BILL", "OTHER"),
            "unknown action" to VALID_BILL.replace("REMINDER", "AUTO_SEND"),
            "null array" to VALID_BILL.replace("\"risk_flags\":[]", "\"risk_flags\":null"),
            "wrong array element type" to VALID_BILL.replace("\"risk_flags\":[]", "\"risk_flags\":[true]"),
            "too many flags" to VALID_BILL.replace("\"risk_flags\":[]", "\"risk_flags\":[" + List(9) { "\"flag\"" }.joinToString() + "]"),
            "flagged payment" to VALID_BILL.replace("\"risk_flags\":[]", "\"risk_flags\":[\"threat\"]").replace("REMINDER", "UPI_PAY"),
            "duplicate action types" to VALID_BILL.replace("}]", "},{\"type\":\"REMINDER\",\"label\":\"Again\"}]"),
            "number as string" to VALID_BILL.replace(":850,", ":\"850\","),
            "non-finite number" to VALID_BILL.replace(":850,", ":NaN,"),
            "extreme exponent" to VALID_BILL.replace(":850,", ":1e9999999999,"),
            "negative amount" to VALID_BILL.replace(":850,", ":-1,"),
            "fraction of a paisa" to VALID_BILL.replace(":850,", ":0.001,"),
            "impossible date" to VALID_BILL.replace("2027-01-15", "2027-02-29"),
            "non-ISO date" to VALID_BILL.replace("2027-01-15", "15/01/2027"),
            "blank summary" to VALID_BILL.replace("The bill shows ₹850 due on 15 January.", " "),
            "three Hindi sentences" to VALID_BILL.replace("The bill shows ₹850 due on 15 January.", "एक बात। दो बातें। तीन बातें।"),
            "unpaired escaped surrogate" to VALID_BILL.replace("Demo Power", "Demo \\uD800 Power"),
            "bidi override" to VALID_BILL.replace("Demo Power", "Demo \\u202E Power"),
            "huge response" to VALID_BILL.replace("Demo Power", "x".repeat(5000)),
        ).map { (name, response) -> arrayOf(name, response) }
    }
}

class LlmContractTest {
    @Test
    fun acceptsNullableEnglishAndHindiFields() {
        val valid = VALID_BILL.replace("Demo Power", "नमूना बिजली").replace("2027-01-15", "2028-02-29")
        val parsed = checkNotNull(LlmPlanJson.parse(valid))
        assertEquals("नमूना बिजली", parsed.sender)
        assertEquals("2028-02-29", parsed.dueDate.toString())
        assertNull(parsed.requiredAction)
        assertNotNull(LlmPlanJson.parse(valid.replace("The bill shows ₹850 due on 15 January.", "यह बिजली का बिल है। राशि ₹850 है।")))
        assertNotNull(LlmPlanJson.parse(valid.replace("नमूना बिजली", "बिल 🧾")))
    }

    @Test
    fun rejectsSeededTrailingGarbage() {
        assertNotNull(LlmPlanJson.parse(VALID_BILL))
        val rng = Random(803)
        repeat(500) { sample ->
            val characters = "अ9[({}#x"
            val suffix = List(rng.nextInt(1, 40)) { characters[rng.nextInt(characters.length)] }.joinToString("")
            assertNull("seed 803, case $sample", LlmPlanJson.parse(VALID_BILL + suffix))
        }
    }

    @Test
    fun cannotDowngradeDeterministicWarning() {
        val rules = RuleBasedExtractor.extract("Send us your OTP immediately.")
        val merged = checkNotNull(LlmPlanJson.parse(VALID_BILL)).mergeWith(rules)
        assertEquals(DocumentType.SUSPICIOUS, merged.type)
        assertTrue(merged.risk.isRisky)
    }
}
