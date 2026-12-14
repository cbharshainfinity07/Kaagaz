package com.kaagaz.app.ai

import com.kaagaz.app.data.RuleBasedExtractor
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LlmRequestTest {
    private val rules = RuleBasedExtractor.extract("Electricity bill\nAmount due ₹850\nDue date: 15/01/2027")
    private val timeout = LlmOutcome.Fallback(FallbackReason.TIMEOUT)

    @Test
    fun oneValidResponseSkipsRetry() = runTest {
        val attempts = mutableListOf<Boolean>()
        val result = validateWithRetry(rules) { attempts.add(it); VALID_BILL }
        assertTrue(result is LlmOutcome.Success)
        assertEquals(listOf(false), attempts)
    }

    @Test
    fun invalidOrConflictingOutputGetsExactlyOneRetry() = runTest {
        for (response in listOf("{}", VALID_BILL.replace(":850,", ":900,"), VALID_BILL.replace("2027-01-15", "2027-01-16"))) {
            val attempts = mutableListOf<Boolean>()
            val result = validateWithRetry(rules) { retry ->
                attempts.add(retry)
                if (retry) VALID_BILL else response
            }
            assertTrue(result is LlmOutcome.Success)
            assertEquals(listOf(false, true), attempts)
        }
    }

    @Test
    fun twiceInvalidFallsBackWithoutAThirdAttempt() = runTest {
        val attempts = mutableListOf<Boolean>()
        val result = validateWithRetry(rules) { attempts.add(it); "{}" }
        assertEquals(LlmOutcome.Fallback(FallbackReason.INVALID_RESPONSE), result)
        assertEquals(listOf(false, true), attempts)
    }

    @Test
    fun paymentPlanNeedsGroundedUpiAndNoRuleWarning() = runTest {
        val payment = VALID_BILL.replace("REMINDER", "UPI_PAY")
        val fallback = LlmOutcome.Fallback(FallbackReason.INVALID_RESPONSE)
        assertEquals(fallback, validateWithRetry(rules) { payment })
        val labeled = RuleBasedExtractor.extract("Electricity bill\nAmount due ₹850\nUPI ID: sample@exampleupi")
        val unlabeled = RuleBasedExtractor.extract("Electricity bill\nAmount due ₹850\nContact sample@exampleupi")
        assertTrue(validateWithRetry(labeled) { payment } is LlmOutcome.Success)
        assertEquals(fallback, validateWithRetry(unlabeled) { payment })
        val suspicious = RuleBasedExtractor.extract("Electricity bill\nUPI ID: sample@exampleupi\nSend us your OTP.")
        assertEquals(fallback, validateWithRetry(suspicious) { payment })
    }

    @Test
    fun deadlineIncludesColdLoadAndRetryAndIgnoresLateCompletion() = runTest {
        val request = request()
        val attempts = mutableListOf<Boolean>()
        val caller = async {
            request.awaitResult {
                backgroundScope.launch {
                    delay(9_000)
                    request.reply.complete(validateWithRetry(rules) { retry ->
                        if (request.isStopped()) return@validateWithRetry null
                        attempts.add(retry)
                        delay(if (retry) 2_000 else 5_000)
                        if (retry) VALID_BILL else "{}"
                    })
                }
            }
        }
        advanceTimeBy(14_999)
        assertFalse(caller.isCompleted)
        assertEquals(listOf(false, true), attempts)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(timeout, caller.await())
        assertEquals(15_000L, currentTime)
        assertTrue(request.stop.isCompleted)
        assertFalse(request.reply.isCompleted)
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(request.reply.isCompleted)
        assertEquals(timeout, caller.await())
    }

    @Test
    fun justBeforeDeadlineSucceedsAndExactDeadlineFallsBack() = runTest {
        suspend fun schedule(elapsed: Long): LlmOutcome {
            val request = request()
            val result = LlmOutcome.Success(checkNotNull(LlmPlanJson.parse(VALID_BILL)))
            return request.awaitResult { backgroundScope.launch { delay(elapsed); request.reply.complete(result) } }
        }
        assertTrue(schedule(14_999) is LlmOutcome.Success)
        assertEquals(timeout, schedule(15_000))
    }

    @Test
    fun abandoningScanSignalsAnIndependentWorker() = runTest {
        val request = request()
        val caller = async { request.awaitResult {} }
        runCurrent()
        caller.cancelAndJoin()
        assertTrue(request.stop.isCompleted)
        assertFalse(request.reply.isCompleted)
    }

    @Test
    fun expiredQueuedRequestDoesNotStartNativeWork() = runTest {
        val request = request()
        advanceTimeBy(15_000)
        assertEquals(timeout, request.awaitResult { error("Expired work started") })
        assertTrue(request.isStopped())
    }

    private fun TestScope.request() = LlmRequest { testScheduler.currentTime }
}
