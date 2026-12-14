package com.kaagaz.app.data

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import kotlin.random.Random

@RunWith(Parameterized::class)
class ExtractorCorpusTest(private val id: String, private val fixture: JsonObject) {
    @Test
    fun extractsExpectedFields() {
        val actual = RuleBasedExtractor.extract(fixture.get("text").asString)
        assertEquals(id, fixture.get("type").asString, actual.type.name)
        checkField("amount", actual.amountInr?.toPlainString())
        checkField("date", actual.dueDate?.toString())
        checkField("sender", actual.sender)
        checkField("consumer", actual.consumerNumber)
        checkField("upi", actual.upiId)
        checkField("purpose", actual.purpose)
        checkField("required", actual.requiredAction)
        checkField("warning", actual.risk.rules.firstOrNull()?.name)
        if (fixture.has("action")) assertEquals(id, fixture.get("action").asBoolean, actual.mentionsAction)
    }

    private fun checkField(name: String, actual: String?) {
        if (!fixture.has(name)) return
        val expected = fixture.get(name).takeUnless { it.isJsonNull }?.asString
        assertEquals("$id / $name", expected, actual)
    }

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun cases(): List<Array<Any>> =
            checkNotNull(ExtractorCorpusTest::class.java.getResourceAsStream("/document-corpus.json"))
                .bufferedReader(Charsets.UTF_8).use { reader ->
                    JsonParser.parseReader(reader).asJsonArray.map {
                        val item = it.asJsonObject
                        arrayOf(item.get("id").asString, item)
                    }
                }
    }
}

class ExtractorStressTest {
    @Test
    fun malformedAmountsNeverCreatePartialPaymentValues() {
        val malformed = listOf("₹1,23.45", "INR 1,23,456.789", "Rs. 500.000", "₹12345678912345", "INR 10/12/2027")
        for (value in malformed) {
            val actual = RuleBasedExtractor.extract("Electricity bill\nAmount due: $value\nGST: ₹90")
            assertEquals(value, null, actual.amountInr)
            assertFalse(value, actual.amountWasLabeled)
        }
    }

    @Test
    fun deadlineBoundariesDoNotBorrowDatesFromOtherFields() {
        val cases = mapOf(
            "29/02/1900" to null,
            "29/02/2000" to "2000-02-29",
            "29/02/2100" to null,
            "२९–०२–२०२८" to "2028-02-29",
            "３１/０４/２０２７" to null,
            "30/04-2027" to null,
            "31 Dec 2200" to null,
        )
        for ((date, expected) in cases) {
            val bill = "Mobile bill\nIssued: 28/02/2027\nDue date: $date\nAfter due date: 15/05/2027"
            assertEquals(date, expected, RuleBasedExtractor.extract(bill).dueDate?.toString())
        }
    }

    @Test
    fun irrelevantOcrNoiseDoesNotChangeKnownBill() {
        val rng = Random(17)
        val bill = "Electricity bill\nConsumer Number: 0004125\nAmount due: INR 1,246.10\nDue date: 29/02/2028"
        val known = RuleBasedExtractor.extract(bill)
        repeat(300) {
            val noise = List(rng.nextInt(1, 40)) { "॥ " + rng.nextInt(1_000_000) + " — पृष्ठ ■" }
            val noisy = (noise + bill + noise.reversed()).joinToString("\r\n")
            val actual = RuleBasedExtractor.extract(noisy)
            assertEquals("seed 17, case $it", known, actual)
        }
    }

    @Test(timeout = 5000)
    fun pathologicalOcrDoesNotCrashOrTurnGibberishIntoMoney() {
        val brokenGrouping = "₹1" + ",12".repeat(16_000) + ",xxx"
        val actual = RuleBasedExtractor.extract("Electricity bill\nAmount due: $brokenGrouping\nDue date: 00/00/2027")
        assertEquals(null, actual.amountInr)
        assertEquals(null, actual.dueDate)
        assertFalse(actual.mentionsAction)
    }

    @Test
    fun dateParsingMatchesCalendarAcrossLeapAndNonLeapYears() {
        val rng = Random(1807)
        repeat(500) { sample ->
            val year = rng.nextInt(2019, 2035)
            val month = rng.nextInt(1, 13)
            val day = rng.nextInt(1, 35)
            val maxDay = java.time.YearMonth.of(year, month).lengthOfMonth()
            val actual = RuleBasedExtractor.extract("Electricity bill\nDue date: $day/$month/$year").dueDate
            assertEquals("sample $sample", day <= maxDay, actual != null)
            if (actual != null) assertTrue(actual.dayOfMonth == day && actual.monthValue == month && actual.year == year)
        }
    }
}
