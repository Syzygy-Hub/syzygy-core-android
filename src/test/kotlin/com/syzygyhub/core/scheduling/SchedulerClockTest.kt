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
}
