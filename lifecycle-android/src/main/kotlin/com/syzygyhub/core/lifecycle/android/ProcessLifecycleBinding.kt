package com.syzygyhub.core.lifecycle.android

import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.syzygyhub.core.eventbus.SubscriptionToken
import com.syzygyhub.core.lifecycle.AppLifecycleState
import com.syzygyhub.core.lifecycle.AppLifecycleTracker

/**
 * Keeps this tracker in step with [lifecycleOwner], by default the whole app process.
 *
 * The tracker first takes the owner's current state: resumed is ACTIVE, started is INACTIVE
 * and created (no visible activity) is BACKGROUND. An owner that is not yet initialised
 * leaves the tracker unchanged. The process lifecycle never reports TERMINATED.
 *
 * Call this, and [SubscriptionToken.cancel] on the result, on the main thread.
 *
 * @return a token that stops the updates when cancelled.
 */
fun AppLifecycleTracker.bindToProcessLifecycle(
    lifecycleOwner: LifecycleOwner = ProcessLifecycleOwner.get(),
): SubscriptionToken {
    val lifecycle = lifecycleOwner.lifecycle
    stateFor(lifecycle.currentState)?.let(::transition)
    val observer = TrackerObserver(this)
    lifecycle.addObserver(observer)
    return SubscriptionToken { lifecycle.removeObserver(observer) }
}

private fun stateFor(state: Lifecycle.State): AppLifecycleState? =
    when (state) {
        Lifecycle.State.RESUMED -> AppLifecycleState.ACTIVE
        Lifecycle.State.STARTED -> AppLifecycleState.INACTIVE
        Lifecycle.State.CREATED -> AppLifecycleState.BACKGROUND
        Lifecycle.State.DESTROYED -> AppLifecycleState.TERMINATED
        Lifecycle.State.INITIALIZED -> null
    }

private class TrackerObserver(private val tracker: AppLifecycleTracker) : DefaultLifecycleObserver {
    override fun onResume(owner: LifecycleOwner) = tracker.transition(AppLifecycleState.ACTIVE)

    override fun onPause(owner: LifecycleOwner) = tracker.transition(AppLifecycleState.INACTIVE)

    override fun onStop(owner: LifecycleOwner) = tracker.transition(AppLifecycleState.BACKGROUND)

    override fun onDestroy(owner: LifecycleOwner) = tracker.transition(AppLifecycleState.TERMINATED)
}
