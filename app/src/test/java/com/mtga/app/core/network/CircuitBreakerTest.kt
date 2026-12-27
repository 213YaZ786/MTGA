package com.mtga.app.core.network

import com.mtga.app.core.common.AppError
import com.mtga.app.core.network.CircuitBreaker.OpeningStrategy
import com.mtga.app.core.network.CircuitBreaker.State
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource

// Test protocol: JUnit 4 (https://github.com/junit-team/junit4), the cases of Arrow's own test (Apache-2.0):
// https://raw.githubusercontent.com/arrow-kt/arrow/main/arrow-libs/resilience/arrow-resilience/src/commonTest/kotlin/arrow/resilience/CircuitBreakerTest.kt
/** The breaker's states on a clock the test moves: nothing waits. */
class CircuitBreakerTest {

    private val dummy = RuntimeException("dummy")
    private val maxFailures = 5
    private val resetTimeout = 500.milliseconds
    private val maxTimeout = 1500.milliseconds
    private val timeSource = TestTimeSource()

    private val cb = CircuitBreaker(
        resetTimeout = resetTimeout,
        openingStrategy = OpeningStrategy.Count(maxFailures),
        exponentialBackoffFactor = 2.0,
        maxResetTimeout = maxTimeout,
        timeSource = timeSource,
        ignoreException = FailedRead.ignoreException
    )

    private suspend fun failing(error: Throwable = dummy) {
        val thrown = runCatching { cb.protectOrThrow { throw error } }.exceptionOrNull()
        assertTrue("$thrown", thrown === error)
    }

    private suspend fun assertRejected() {
        val thrown = runCatching { cb.protectOrThrow { fail("a rejected call ran") } }.exceptionOrNull()
        assertTrue("$thrown", thrown is CircuitBreaker.ExecutionRejected)
    }

    private suspend fun open() = repeat(maxFailures + 1) { failing() }

    private fun openFor(): Duration = (cb.state() as State.Open).resetTimeout

    @Test
    fun staysClosedAfterLessThanMaxFailures() = runBlocking {
        repeat(maxFailures) { failing() }
        assertTrue(cb.state() is State.Closed)
    }

    @Test
    fun closedCircuitBreakerResetsFailureCountAfterSuccess() = runBlocking {
        repeat(maxFailures) { failing() }
        assertEquals(1, cb.protectOrThrow { 1 })
        repeat(maxFailures) { failing() }
        assertTrue(cb.state() is State.Closed)
    }

    @Test
    fun circuitBreakerOpensAfterMaxFailures() = runBlocking {
        repeat(maxFailures) { failing() }
        assertTrue(cb.state() is State.Closed)
        failing()
        assertEquals(resetTimeout, openFor())
        assertRejected()
        // Still open right before its time.
        timeSource += resetTimeout - 1.milliseconds
        assertRejected()
    }

    @Test
    fun circuitBreakerCanBeClosedAgainAfterWaitingResetTimeOut() = runBlocking {
        open()
        timeSource += resetTimeout + 10.milliseconds
        assertEquals(resetTimeout, openFor())

        val delayProtectLatch = CompletableDeferred<Unit>()
        val test = async(start = CoroutineStart.UNDISPATCHED) { cb.protectOrThrow { delayProtectLatch.await(); 7 } }
        assertTrue(cb.state() is State.HalfOpen)
        // One test at a time: every other call is rejected.
        assertRejected()
        assertRejected()

        delayProtectLatch.complete(Unit)
        assertEquals(7, test.await())
        assertTrue(cb.state() is State.Closed)
        // The count started again.
        repeat(maxFailures) { failing() }
        assertTrue(cb.state() is State.Closed)
    }

    @Test
    fun circuitBreakerStaysOpenWithFailureAfterResetTimeOut() = runBlocking {
        open()
        timeSource += resetTimeout + 10.milliseconds
        failing()
        assertEquals(resetTimeout * 2, openFor())
        assertRejected()
        timeSource += resetTimeout + 10.milliseconds
        assertRejected()
        // Past the longer time, one more failure: no longer than the maximum.
        timeSource += resetTimeout
        failing()
        assertEquals(maxTimeout, openFor())
        // A success closes it, and the next opening starts from the first timeout.
        timeSource += maxTimeout + 10.milliseconds
        cb.protectOrThrow { }
        open()
        assertEquals(resetTimeout, openFor())
    }

    @Test
    fun aCancelledTestCallGoesBackToOpen() = runBlocking {
        open()
        timeSource += resetTimeout + 10.milliseconds
        val test = launch(start = CoroutineStart.UNDISPATCHED) { cb.protectOrThrow { CompletableDeferred<Unit>().await() } }
        assertTrue(cb.state() is State.HalfOpen)
        test.cancelAndJoin()
        // Its time is neither longer nor started again: the next call is the test.
        assertEquals(resetTimeout, openFor())
        assertEquals(1, cb.protectOrThrow { 1 })
        assertTrue(cb.state() is State.Closed)
    }

    @Test
    fun aCancelledCallIsNoFailure() = runBlocking {
        repeat(maxFailures) { failing() }
        repeat(3) {
            launch(start = CoroutineStart.UNDISPATCHED) { cb.protectOrThrow { CompletableDeferred<Unit>().await() } }.cancelAndJoin()
        }
        assertTrue(cb.state() is State.Closed)
        failing()
        assertTrue(cb.state() is State.Open)
    }

    @Test
    fun anIgnoredExceptionIsNeitherAFailureNorASuccess() = runBlocking {
        val unreached = FailedRead(AppError.Offline, counted = false)
        repeat(maxFailures) { failing() }
        repeat(3) { failing(unreached) }
        assertTrue(cb.state() is State.Closed)
        failing(FailedRead(AppError.Offline))
        assertEquals(resetTimeout, openFor())
        timeSource += resetTimeout + 10.milliseconds
        failing(unreached)
        assertEquals(resetTimeout, openFor())
        cb.protectOrThrow { }
        assertTrue(cb.state() is State.Closed)
    }

    @Test
    fun shouldRequireValidConstructorValues() {
        assertThrows(IllegalArgumentException::class.java) { OpeningStrategy.Count(-1) }
        for (timeout in listOf(Duration.ZERO, (-1).seconds)) {
            assertThrows(IllegalArgumentException::class.java) { CircuitBreaker(timeout, OpeningStrategy.Count(1)) }
            assertThrows(IllegalArgumentException::class.java) { CircuitBreaker(1.seconds, OpeningStrategy.Count(1), maxResetTimeout = timeout) }
        }
        for (factor in listOf(0.0, -1.0)) {
            assertThrows(IllegalArgumentException::class.java) { CircuitBreaker(1.seconds, OpeningStrategy.Count(1), exponentialBackoffFactor = factor) }
        }
    }
}
