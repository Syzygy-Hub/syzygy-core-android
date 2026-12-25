package com.syzygyhub.core.scheduling

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class SchedulerTest {
    @Test
    fun `scheduled task runs after delay`() =
        runTest {
            val scheduler = CoroutineScheduler(this)
            var executed = false
            scheduler.schedule(100) { executed = true }
            advanceTimeBy(101)
            assertTrue(executed)
        }

    @Test
    fun `cancelled task does not run`() =
        runTest {
            val scheduler = CoroutineScheduler(this)
            var executed = false
            val task = scheduler.schedule(100) { executed = true }
            task.cancel()
            advanceTimeBy(200)
            assertEquals(false, executed)
            assertTrue(task.isCancelled)
        }

    @Test
    fun `debouncer only runs last call`() =
        runTest {
            val debouncer = Debouncer(100, this)
            var value = ""
            debouncer.debounce { value = "first" }
            advanceTimeBy(50)
            debouncer.debounce { value = "second" }
            advanceTimeBy(101)
            assertEquals("second", value)
        }

    @Test
    fun `throttler respects interval with injected clock`() =
        runTest {
            // Start fakeTime at 1 000 ms so the first call passes the
            // `now - lastExecutionTime(0) >= intervalMs(1000)` guard.
            var fakeTime = 1000L
            val throttler = Throttler(1000, this, clock = { fakeTime })
            var count = 0

            // First call at t=1000 — should execute.
            throttler.throttle { count++ }
            advanceTimeBy(1)
            assertEquals(1, count)

            // Second call at t=1500 — only 500 ms since last execution, should be suppressed.
            fakeTime = 1500L
            throttler.throttle { count++ }
            advanceTimeBy(1)
            assertEquals(1, count)
        }

    @Test
    fun `throttler allows call after cooldown elapses`() =
        runTest {
            // Start fakeTime at 1 000 ms so the first call passes the guard.
            var fakeTime = 1000L
            val throttler = Throttler(1000, this, clock = { fakeTime })
            var count = 0

            // First call at t=1000 — executes.
            throttler.throttle { count++ }
            advanceTimeBy(1)
            assertEquals(1, count)

            // Call at t=2001 — 1 001 ms since last execution, interval has elapsed.
            fakeTime = 2001L
            throttler.throttle { count++ }
            advanceTimeBy(1)
            assertEquals(2, count)
        }

    @Test
    fun `a new debounce call replaces the pending action`() =
        runTest {
            val debouncer = Debouncer(100, this)
            var fired = false
            debouncer.debounce { fired = true }
            debouncer.debounce { /* no-op replacement */ }
            advanceTimeBy(200)
            assertEquals(false, fired)
        }

    @Test
    fun `throttler second call within interval does not execute`() =
        runTest {
            var fakeTime = 1000L
            val throttler = Throttler(1000, this, clock = { fakeTime })
            var count = 0

            // First call — executes.
            throttler.throttle { count++ }
            advanceTimeBy(1)
            assertEquals(1, count)

            // Second call at t=1001 — only 1 ms elapsed, still within cooldown.
            fakeTime = 1001L
            throttler.throttle { count++ }
            advanceTimeBy(1)
            assertEquals(1, count)
        }

    @Test
    fun `throttler drops calls made during a slow action and never runs them later`() =
        runTest {
            var now = 0L
            val throttler = Throttler(100, this, clock = { now })
            var count = 0
            throttler.throttle {
                count++
                delay(1_000)
            }
            throttler.throttle { count += 10 }
            runCurrent()
            assertEquals(1, count)
            now = 100
            throttler.throttle { count += 100 }
            runCurrent()
            assertEquals(101, count, "a call after the interval runs although the first action is still busy")
            advanceUntilIdle()
            assertEquals(101, count)
        }

    @Test
    fun `debouncer cancel drops the pending action`() =
        runTest {
            val debouncer = Debouncer(100, this)
            var fired = false
            debouncer.debounce { fired = true }
            debouncer.cancel()
            debouncer.cancel()
            advanceUntilIdle()
            assertEquals(false, fired)
        }
}
