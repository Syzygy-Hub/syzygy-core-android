package com.syzygyhub.core.lifecycle

import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class AppLifecycleTrackerTest {
    @Test
    fun `initial state is active`() {
        val tracker = AppLifecycleTracker()
        assertEquals(AppLifecycleState.ACTIVE, tracker.currentState)
    }

    @Test
    fun `transition updates current state`() {
        val tracker = AppLifecycleTracker()
        tracker.transition(AppLifecycleState.BACKGROUND)
        assertEquals(AppLifecycleState.BACKGROUND, tracker.currentState)
    }

    @Test
    fun `observers are notified on transition`() {
        val tracker = AppLifecycleTracker()
        val received = mutableListOf<AppLifecycleState>()
        tracker.addObserver(
            object : AppLifecycleObserver {
                override fun onLifecycleChange(state: AppLifecycleState) {
                    received.add(state)
                }
            },
        )
        tracker.transition(AppLifecycleState.INACTIVE)
        tracker.transition(AppLifecycleState.BACKGROUND)
        assertEquals(listOf(AppLifecycleState.INACTIVE, AppLifecycleState.BACKGROUND), received)
    }

    @Test
    fun `removed observer is not notified`() {
        val tracker = AppLifecycleTracker()
        var called = false
        val observer =
            object : AppLifecycleObserver {
                override fun onLifecycleChange(state: AppLifecycleState) {
                    called = true
                }
            }
        tracker.addObserver(observer)
        tracker.removeObserver(observer)
        tracker.transition(AppLifecycleState.TERMINATED)
        assertEquals(false, called)
    }

    // -------------------------------------------------------------------------
    // ITEM 4 — fromProcessLifecycle factory
    // -------------------------------------------------------------------------

    @Test
    fun `starts from the given initial state`() {
        val tracker = AppLifecycleTracker(AppLifecycleState.BACKGROUND)
        assertEquals(AppLifecycleState.BACKGROUND, tracker.currentState)
    }

    @Test
    fun `fromProcessLifecycle onWire callback receives tracker and can drive transitions`() {
        var wired: AppLifecycleTracker? = null
        val tracker =
            AppLifecycleTracker.fromProcessLifecycle { t ->
                wired = t
                t.transition(AppLifecycleState.BACKGROUND)
            }
        assertNotNull(wired)
        assertEquals(AppLifecycleState.BACKGROUND, tracker.currentState)
    }

    @Test
    fun `same state transition is a no-op`() {
        val tracker = AppLifecycleTracker()
        var callCount = 0
        tracker.addObserver(
            object : AppLifecycleObserver {
                override fun onLifecycleChange(state: AppLifecycleState) {
                    callCount++
                }
            },
        )
        tracker.transition(AppLifecycleState.ACTIVE)
        assertEquals(0, callCount)
    }

    @Test
    fun `concurrent transitions to one state notify once`() {
        val tracker = AppLifecycleTracker()
        val calls = AtomicInteger()
        tracker.addObserver(
            object : AppLifecycleObserver {
                override fun onLifecycleChange(state: AppLifecycleState) {
                    calls.incrementAndGet()
                }
            },
        )
        val threads = (1..8).map { Thread { tracker.transition(AppLifecycleState.BACKGROUND) } }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals(1, calls.get())
    }
}
