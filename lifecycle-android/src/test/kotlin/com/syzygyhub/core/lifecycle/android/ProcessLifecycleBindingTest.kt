package com.syzygyhub.core.lifecycle.android

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.syzygyhub.core.lifecycle.AppLifecycleObserver
import com.syzygyhub.core.lifecycle.AppLifecycleState
import com.syzygyhub.core.lifecycle.AppLifecycleState.ACTIVE
import com.syzygyhub.core.lifecycle.AppLifecycleState.BACKGROUND
import com.syzygyhub.core.lifecycle.AppLifecycleState.INACTIVE
import com.syzygyhub.core.lifecycle.AppLifecycleTracker
import kotlin.test.Test
import kotlin.test.assertEquals

class ProcessLifecycleBindingTest {
    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry

        fun handle(vararg events: Lifecycle.Event) = events.forEach(registry::handleLifecycleEvent)
    }

    private fun recording(tracker: AppLifecycleTracker): List<AppLifecycleState> {
        val states = mutableListOf<AppLifecycleState>()
        tracker.addObserver(
            object : AppLifecycleObserver {
                override fun onLifecycleChange(state: AppLifecycleState) {
                    states.add(state)
                }
            },
        )
        return states
    }

    @Test
    fun `follows the lifecycle including resume after pause`() {
        val owner = Owner()
        owner.handle(Lifecycle.Event.ON_CREATE, Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME)
        val tracker = AppLifecycleTracker()
        val states = recording(tracker)
        tracker.bindToProcessLifecycle(owner)

        owner.handle(Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_RESUME)
        owner.handle(Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP)
        owner.handle(Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME)

        assertEquals(listOf(INACTIVE, ACTIVE, INACTIVE, BACKGROUND, ACTIVE), states)
    }

    @Test
    fun `seeds background when nothing is visible`() {
        val owner = Owner()
        owner.handle(Lifecycle.Event.ON_CREATE)
        val tracker = AppLifecycleTracker()
        tracker.bindToProcessLifecycle(owner)
        assertEquals(BACKGROUND, tracker.currentState)
    }

    @Test
    fun `seeds inactive when started but not resumed`() {
        val owner = Owner()
        owner.handle(Lifecycle.Event.ON_CREATE, Lifecycle.Event.ON_START)
        val tracker = AppLifecycleTracker()
        tracker.bindToProcessLifecycle(owner)
        assertEquals(INACTIVE, tracker.currentState)
    }

    @Test
    fun `stays active when the owner is not initialised`() {
        val tracker = AppLifecycleTracker()
        tracker.bindToProcessLifecycle(Owner())
        assertEquals(ACTIVE, tracker.currentState)
    }

    @Test
    fun `cancel stops updates`() {
        val owner = Owner()
        owner.handle(Lifecycle.Event.ON_CREATE, Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME)
        val tracker = AppLifecycleTracker()
        val token = tracker.bindToProcessLifecycle(owner)
        token.cancel()
        owner.handle(Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP)
        assertEquals(ACTIVE, tracker.currentState)
    }
}
