package com.syzygyhub.core.lifecycle

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Application lifecycle state.
 */
enum class AppLifecycleState {
    ACTIVE,
    INACTIVE,
    BACKGROUND,
    TERMINATED,
}

/**
 * Observes app lifecycle transitions.
 */
interface AppLifecycleObserver {
    /** Called when the app lifecycle changes to [state]. */
    fun onLifecycleChange(state: AppLifecycleState)
}

/**
 * Tracks the app's current lifecycle state and notifies registered observers
 * on transitions.
 *
 * On Android, the `lifecycle-android` module connects a tracker to the process lifecycle
 * with `tracker.bindToProcessLifecycle()`.
 *
 * @param initialState the state to start from; pass the app's real state if you know it.
 */
class AppLifecycleTracker(initialState: AppLifecycleState = AppLifecycleState.ACTIVE) {
    companion object {
        /**
         * Creates an [AppLifecycleTracker] and hands it to [onWire] so that the caller can
         * connect it to a source of lifecycle events.
         *
         * This module is plain Kotlin/JVM. On Android use `bindToProcessLifecycle()` from
         * the `lifecycle-android` module, or wire a `LifecycleOwner` by hand:
         *
         * ```kotlin
         * val tracker = AppLifecycleTracker()
         * lifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
         *     override fun onResume(owner: LifecycleOwner)  = tracker.transition(AppLifecycleState.ACTIVE)
         *     override fun onPause(owner: LifecycleOwner)   = tracker.transition(AppLifecycleState.INACTIVE)
         *     override fun onStop(owner: LifecycleOwner)    = tracker.transition(AppLifecycleState.BACKGROUND)
         *     override fun onDestroy(owner: LifecycleOwner) = tracker.transition(AppLifecycleState.TERMINATED)
         * })
         * ```
         */
        fun fromProcessLifecycle(onWire: (AppLifecycleTracker) -> Unit = {}): AppLifecycleTracker {
            val tracker = AppLifecycleTracker()
            onWire(tracker)
            return tracker
        }
    }

    private val observers: MutableList<AppLifecycleObserver> = CopyOnWriteArrayList()

    /** The current lifecycle state. */
    @Volatile
    var currentState: AppLifecycleState = initialState
        private set

    /** Registers an [observer] for lifecycle change notifications. */
    fun addObserver(observer: AppLifecycleObserver) {
        observers.add(observer)
    }

    /** Removes a previously registered [observer]. */
    fun removeObserver(observer: AppLifecycleObserver) {
        observers.remove(observer)
    }

    /**
     * Transitions the lifecycle to [to] and notifies all observers on the calling thread.
     * Does nothing if [to] is already the current state.
     */
    fun transition(to: AppLifecycleState) {
        synchronized(this) {
            if (currentState == to) return
            currentState = to
        }
        for (observer in observers) {
            observer.onLifecycleChange(to)
        }
    }
}
