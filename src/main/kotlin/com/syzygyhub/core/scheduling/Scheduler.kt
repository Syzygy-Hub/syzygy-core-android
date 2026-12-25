package com.syzygyhub.core.scheduling

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A handle to a scheduled operation that can be cancelled.
 */
interface CancellableTask {
    /** Cancels the scheduled task. */
    fun cancel()

    /** Whether this task has been cancelled. */
    val isCancelled: Boolean
}

/**
 * Schedules tasks for delayed execution.
 */
interface Scheduler {
    /**
     * Schedules [action] to run after [delayMs] milliseconds.
     * @return a [CancellableTask] handle.
     */
    fun schedule(
        delayMs: Long,
        action: suspend () -> Unit,
    ): CancellableTask
}

/**
 * [Scheduler] implementation backed by Kotlin coroutines.
 *
 * @param scope the [CoroutineScope] in which tasks are launched.
 */
class CoroutineScheduler(private val scope: CoroutineScope) : Scheduler {
    override fun schedule(
        delayMs: Long,
        action: suspend () -> Unit,
    ): CancellableTask {
        val job =
            scope.launch {
                delay(delayMs)
                action()
            }
        return JobCancellableTask(job)
    }

    private class JobCancellableTask(private val job: Job) : CancellableTask {
        override fun cancel() = job.cancel()

        override val isCancelled: Boolean get() = job.isCancelled
    }
}

/**
 * Debounces calls so that only the last invocation within a [delayMs] window executes.
 * It is safe to call from multiple threads.
 *
 * @param delayMs the debounce window in milliseconds.
 * @param scope the [CoroutineScope] for launching the debounced action.
 */
class Debouncer(
    private val delayMs: Long,
    private val scope: CoroutineScope,
) {
    private var job: Job? = null

    /**
     * Schedules [action] to run after [delayMs], cancelling any previously scheduled action.
     */
    fun debounce(action: suspend () -> Unit) {
        synchronized(this) {
            job?.cancel()
            job =
                scope.launch {
                    delay(delayMs)
                    action()
                }
        }
    }

    /** Cancels the pending action, if any. */
    fun cancel() {
        synchronized(this) {
            job?.cancel()
            job = null
        }
    }
}

/**
 * Leading-edge throttle: a call runs its action at once, and further calls within
 * [intervalMs] of it are dropped. Dropped calls are never queued or run later.
 * It is safe to call from multiple threads.
 *
 * @param intervalMs the minimum interval between accepted calls in milliseconds.
 * @param scope the [CoroutineScope] for launching accepted actions.
 * @param clock a function that returns the current time in milliseconds since the Unix epoch.
 *   Defaults to [System.currentTimeMillis]. Inject a fake clock in tests to achieve
 *   deterministic time-based assertions without real wall-clock delays.
 */
class Throttler(
    private val intervalMs: Long,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private var lastAccepted: Long? = null

    /**
     * Runs [action] unless the previous accepted call was less than [intervalMs] ago.
     * The interval is measured from when calls are made, not from when actions finish.
     */
    fun throttle(action: suspend () -> Unit) {
        synchronized(this) {
            val now = clock()
            val last = lastAccepted
            if (last != null && now - last < intervalMs) return
            lastAccepted = now
        }
        scope.launch { action() }
    }
}
