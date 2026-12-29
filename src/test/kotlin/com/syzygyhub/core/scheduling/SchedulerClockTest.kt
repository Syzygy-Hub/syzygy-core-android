package com.syzygyhub.core.scheduling

import com.syzygyhub.core.ManualClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class SchedulerClockTest {
    private val clock = ManualClock()

    @Test
    fun `a scheduled task waits for the given clock`() =
        runTest {
            var runs = 0
            CoroutineScheduler(this, clock).schedule(100) { runs++ }

            advanceTimeBy(500)
            assertEquals(0, runs)

            clock.millis = 100
            advanceTimeBy(101)
            assertEquals(1, runs)
        }

    @Test
    fun `a debounced action waits for the given clock`() =
        runTest {
            var runs = 0
            Debouncer(100, this, clock).debounce { runs++ }

            advanceTimeBy(500)
            assertEquals(0, runs)

            clock.millis = 100
            advanceTimeBy(101)
            assertEquals(1, runs)
        }

    @Test
    fun `a throttler measures its interval on the given clock`() =
        runTest {
            var runs = 0
            val throttler = Throttler(100, this, clock)

            throttler.throttle { runs++ }
            clock.millis = 99
            throttler.throttle { runs++ }
            clock.millis = 100
            throttler.throttle { runs++ }
            runCurrent()

            assertEquals(2, runs)
        }

    @Test
    fun `moving the clock forward runs what is due within 10 ms`() =
        runTest {
            var scheduled = 0
            var debounced = 0
            CoroutineScheduler(this, clock).schedule(60_000) { scheduled++ }
            Debouncer(60_000, this, clock).debounce { debounced++ }
            advanceTimeBy(25)

            clock.millis = 60_000
            advanceTimeBy(11)

            assertEquals(1, scheduled)
            assertEquals(1, debounced)
        }

    @Test
    fun `a throttler runs again when the clock has moved back`() =
        runTest {
            var runs = 0
            val throttler = Throttler(100, this, clock)
            clock.millis = 1_000
            throttler.throttle { runs++ }

            clock.millis = 500
            throttler.throttle { runs++ }
            throttler.throttle { runs++ }
            runCurrent()

            assertEquals(2, runs)
        }
}
