package com.syzygyhub.core.scheduling

import com.syzygyhub.foundation.primitives.time.SyzygyTimestamp
import com.syzygyhub.foundation.primitives.time.TimeProvider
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

/** How often, in milliseconds, an app-supplied clock is read while something is waiting for it. */
private const val CLOCK_POLL_MS = 10L

/**
 * Waits [delayMs]. With a [timeProvider], waits instead until that clock has moved [delayMs] on
 * from [start], reading it every [CLOCK_POLL_MS].
 */
private suspend fun delayOn(
    timeProvider: TimeProvider?,
    start: SyzygyTimestamp?,
    delayMs: Long,
) {
    if (timeProvider == null || start == null) {
        delay(delayMs)
        return
    }
    do {
        val remaining = delayMs - (timeProvider.now().millisecondsSinceEpoch - start.millisecondsSinceEpoch)
        // A delay of zero or less still suspends nothing, so a due task runs at once.
        delay(remaining.coerceAtMost(CLOCK_POLL_MS))
    } while (timeProvider.now().millisecondsSinceEpoch - start.millisecondsSinceEpoch < delayMs)
}

/**
 * [Scheduler] implementation backed by Kotlin coroutines.
 *
 * @param scope the [CoroutineScope] in which tasks are launched.
 */
class CoroutineScheduler(private val scope: CoroutineScope) : Scheduler {
    private var timeProvider: TimeProvider? = null

    /** A scheduler whose tasks run once [timeProvider] shows that their delay has passed. */
    constructor(scope: CoroutineScope, timeProvider: TimeProvider) : this(scope) {
        this.timeProvider = timeProvider
    }

    override fun schedule(
        delayMs: Long,
        action: suspend () -> Unit,
    ): CancellableTask {
        val start = timeProvider?.now()
        val job =
            scope.launch {
                delayOn(timeProvider, start, delayMs)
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
    private var timeProvider: TimeProvider? = null

    /** A debouncer that measures its window on [timeProvider]. */
    constructor(delayMs: Long, scope: CoroutineScope, timeProvider: TimeProvider) : this(delayMs, scope) {
        this.timeProvider = timeProvider
    }

    /**
     * Schedules [action] to run after [delayMs], cancelling any previously scheduled action.
     */
    fun debounce(action: suspend () -> Unit) {
        synchronized(this) {
            job?.cancel()
            val start = timeProvider?.now()
            job =
                scope.launch {
                    delayOn(timeProvider, start, delayMs)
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
 * [intervalMs] of it are dropped, unless the clock has moved back since. Dropped calls
 * are never queued or run later.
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

    /** A throttler that measures its interval on [timeProvider]. */
    constructor(intervalMs: Long, scope: CoroutineScope, timeProvider: TimeProvider) :
        this(intervalMs, scope, { timeProvider.now().millisecondsSinceEpoch })

    /**
     * Runs [action] unless the previous accepted call was less than [intervalMs] ago on the clock.
     * A clock that has moved back since then does not block the call.
     * The interval is measured from when calls are made, not from when actions finish.
     */
    fun throttle(action: suspend () -> Unit) {
        synchronized(this) {
            val now = clock()
            val last = lastAccepted
            if (last != null && now >= last && now - last < intervalMs) return
            lastAccepted = now
        }
        scope.launch { action() }
    }
}
