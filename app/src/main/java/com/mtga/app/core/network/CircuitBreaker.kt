package com.mtga.app.core.network

import android.os.SystemClock
import com.mtga.app.core.common.AppError
import com.mtga.app.core.network.CircuitBreaker.State.Closed
import com.mtga.app.core.network.CircuitBreaker.State.HalfOpen
import com.mtga.app.core.network.CircuitBreaker.State.Open
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.net.ConnectException
import java.net.UnknownHostException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.AbstractLongTimeSource
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Leaves alone a route that keeps failing, so no read waits on it.
 *
 *  1. [Closed]: the calls go through. A failure adds one to the count, a success sets it back to zero; past
 *     [OpeningStrategy.Count.maxFailures] the breaker opens.
 *  2. [Open]: every call is rejected at once with [ExecutionRejected]. After its reset timeout, one call goes through
 *     as a test.
 *  3. [HalfOpen]: the test call is under way, every other call is rejected. Its success closes the breaker, its
 *     failure opens it again for the timeout times [exponentialBackoffFactor], up to [maxResetTimeout].
 *
 * A cancelled call is neither a success nor a failure, nor is one [ignoreException] names.
 *
 * Ported from Arrow (Apache-2.0), its Either, Atomic, contracts and guaranteeCase replaced by the standard library and
 * MutableStateFlow:
 * https://raw.githubusercontent.com/arrow-kt/arrow/main/arrow-libs/resilience/arrow-resilience/src/commonMain/kotlin/arrow/resilience/CircuitBreaker.kt#CircuitBreaker
 * not ported: protectEither (platform: Either needs arrow-core), copy, doOnRejectedTask, doOnClosed, doOnHalfOpen, doOnOpen, awaitClose (point 101), slide (point 101)
 *
 * [ignoreException] is resilience4j's ignoreExceptionPredicate (Apache-2.0): the call's permission is given back,
 * nothing is recorded:
 * https://raw.githubusercontent.com/resilience4j/resilience4j/master/resilience4j-circuitbreaker/src/main/java/io/github/resilience4j/circuitbreaker/internal/CircuitBreakerStateMachine.java#handleThrowable
 * not ported: handleThrowable (platform: its events and metrics need resilience4j's own classes)
 */
class CircuitBreaker private constructor(
    private val state: MutableStateFlow<State>,
    private val resetTimeout: Duration,
    private val exponentialBackoffFactor: Double,
    private val maxResetTimeout: Duration,
    private val timeSource: TimeSource,
    private val ignoreException: (Throwable) -> Boolean
) {

    /** The current [State]. */
    fun state(): State = state.value

    /** Runs [fa] under this breaker, or throws [ExecutionRejected]. What [fa] throws is thrown again. */
    tailrec suspend fun <A> protectOrThrow(fa: suspend () -> A): A =
        when (val curr = state.value) {
            is Closed -> markOrResetFailures(fa)
            is Open -> {
                if (curr.expiresAt.hasPassedNow()) {
                    // The Open state has expired: HalfOpen, and an attempt to close.
                    if (!state.compareAndSet(curr, HalfOpen(curr.openingStrategy, curr.resetTimeout))) protectOrThrow(fa)
                    else attemptReset(fa, curr.resetTimeout, curr.startedAt)
                } else {
                    val expiresInMillis = curr.expiresAt.elapsedNow().absoluteValue.inWholeMilliseconds
                    curr.rejectExecution("Rejected because the CircuitBreaker is in the Open state, attempting to close in $expiresInMillis millis")
                }
            }

            is HalfOpen -> curr.rejectExecution("Rejected because the CircuitBreaker is in the HalfOpen state")
        }

    private fun State.rejectExecution(message: String): Nothing = throw ExecutionRejected(message, this)

    private suspend fun <A> markOrResetFailures(fa: suspend () -> A): A {
        val result = try {
            fa()
        } catch (error: Throwable) {
            if (error is CancellationException || ignoreException(error)) throw error
            state.update {
                if (it !is Closed) throw error
                val newStrategy = it.openingStrategy.trackFailure()
                if (newStrategy.shouldOpen()) {
                    // Over the permitted failures: the breaker opens.
                    Open(newStrategy, timeSource.markNow(), resetTimeout)
                } else {
                    Closed(newStrategy)
                }
            }
            throw error
        }
        state.update {
            if (it !is Closed) return result
            Closed(it.openingStrategy.resetFailuresCount())
        }
        return result
    }

    /**
     * The test call of [HalfOpen]: [Closed] when it succeeds, [Open] again when it fails.
     *
     * @param resetTimeout the last timeout applied to the previous [Open] state, multiplied by the backoff factor when
     * the attempt fails
     */
    private suspend fun <A> attemptReset(task: suspend () -> A, resetTimeout: Duration, lastStartedAt: TimeMark): A {
        val result = try {
            task()
        } catch (error: Throwable) {
            val (value, timeout) = if (error is CancellationException || ignoreException(error)) {
                // Back to Open, else the breaker stays stuck in HalfOpen (https://github.com/monix/monix/issues/1080).
                lastStartedAt to resetTimeout
            } else {
                val value = resetTimeout * exponentialBackoffFactor
                val nextTimeout = if (maxResetTimeout.isFinite() && value > maxResetTimeout) maxResetTimeout else value
                timeSource.markNow() to nextTimeout
            }
            state.value = Open(state.value.openingStrategy, value, timeout)
            throw error
        }
        // In HalfOpen only the reset attempt updates the state: setting it is safe.
        state.value = Closed(state.value.openingStrategy.resetFailuresCount())
        return result
    }

    sealed class State {
        abstract val openingStrategy: OpeningStrategy

        /** The calls go through. The breaker starts here. */
        class Closed(override val openingStrategy: OpeningStrategy) : State()

        /**
         * The calls are rejected.
         *
         * @param startedAt when the breaker opened
         * @param resetTimeout how long it stays open, multiplied by the backoff factor at the next opening from [HalfOpen]
         */
        class Open internal constructor(
            override val openingStrategy: OpeningStrategy,
            val startedAt: TimeMark,
            val resetTimeout: Duration
        ) : State() {

            /** When a test call may go through: `startedAt + resetTimeout`. */
            val expiresAt: TimeMark = startedAt + resetTimeout

            override fun equals(other: Any?): Boolean =
                other is Open && this.startedAt == other.startedAt && this.resetTimeout == other.resetTimeout

            override fun hashCode(): Int = 31 * startedAt.hashCode() + resetTimeout.hashCode()

            override fun toString(): String =
                "CircuitBreaker.State.Open(startedAt=$startedAt, resetTimeoutNanos=$resetTimeout, expiresAt=$expiresAt)"
        }

        /** The test call is under way, the others are rejected. */
        class HalfOpen(override val openingStrategy: OpeningStrategy, val resetTimeout: Duration) : State() {
            override fun toString(): String = "HalfOpen(resetTimeoutNanos=$resetTimeout)"
        }
    }

    class ExecutionRejected(val reason: String, val state: State) : Throwable(reason)

    companion object {
        /**
         * @param resetTimeout how long the breaker stays [Open] before a test call, without the backoff factor
         * @param openingStrategy when the breaker opens
         * @param exponentialBackoffFactor what multiplies the timeout when the test call fails
         * @param maxResetTimeout the longest timeout the factor may give
         * @param ignoreException the exceptions that are neither a failure nor a success
         */
        operator fun invoke(
            resetTimeout: Duration,
            openingStrategy: OpeningStrategy,
            exponentialBackoffFactor: Double = 1.0,
            maxResetTimeout: Duration = Duration.INFINITE,
            timeSource: TimeSource = RealtimeMonotonicTimeSource,
            ignoreException: (Throwable) -> Boolean = { false }
        ): CircuitBreaker {
            require(resetTimeout > Duration.ZERO) {
                "resetTimeout expected to be greater than ${Duration.ZERO}, but was $resetTimeout"
            }
            require(exponentialBackoffFactor > 0) {
                "exponentialBackoffFactor expected to be greater than 0, but was $exponentialBackoffFactor"
            }
            require(maxResetTimeout > Duration.ZERO) {
                "maxResetTimeout expected to be greater than ${Duration.ZERO}, but was $maxResetTimeout"
            }
            return CircuitBreaker(
                state = MutableStateFlow(Closed(openingStrategy)),
                resetTimeout = resetTimeout,
                exponentialBackoffFactor = exponentialBackoffFactor,
                maxResetTimeout = maxResetTimeout,
                timeSource = timeSource,
                ignoreException = ignoreException
            )
        }
    }

    sealed class OpeningStrategy {
        internal fun resetFailuresCount(): OpeningStrategy = when (this) {
            is Count -> copy(failuresCount = 0)
        }

        internal abstract fun shouldOpen(): Boolean
        internal abstract fun trackFailure(): OpeningStrategy

        /** [maxFailures] in a row are let by, the next one opens the breaker. */
        data class Count(val maxFailures: Int, val failuresCount: Int = 0) : OpeningStrategy() {

            init {
                require(maxFailures >= 0) { "maxFailures expected to be greater than or equal to 0, but was $maxFailures" }
            }

            override fun shouldOpen(): Boolean = failuresCount > maxFailures

            override fun trackFailure(): OpeningStrategy = copy(failuresCount = failuresCount + 1)
        }
    }
}

/**
 * Time that goes on while the phone sleeps, which System.nanoTime() does not count.
 * https://raw.githubusercontent.com/JetBrains/kotlin-web-site/master/docs/topics/time-measurement.md#RealtimeMonotonicTimeSource
 */
object RealtimeMonotonicTimeSource : AbstractLongTimeSource(DurationUnit.NANOSECONDS) {
    override fun read(): Long = SystemClock.elapsedRealtimeNanos()
}

/**
 * What a call under a [CircuitBreaker] throws in place of its answer. [counted] is false when it says nothing of the
 * route: no network, or a host not asked because it cools down.
 */
class FailedRead(val error: AppError, val counted: Boolean = true) : Exception(error.toString()) {
    companion object {
        /** [t] as [ErrorMapper] names it, not counted when the request never reached [host]. */
        fun fromThrowable(host: String, t: Throwable) =
            FailedRead(ErrorMapper.fromThrowable(host, t), counted = t !is UnknownHostException && t !is ConnectException)

        /** The breakers' ignoreException. */
        val ignoreException: (Throwable) -> Boolean = { it is FailedRead && !it.counted }
    }
}
