package com.syzygyhub.core.eventbus

import com.syzygyhub.core.logging.ConsoleLogDestination
import com.syzygyhub.foundation.contracts.logging.LogLevel
import com.syzygyhub.foundation.primitives.time.SyzygyTimestamp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.reflect.KClass

/**
 * A handle to a subscription.
 *
 * @param onCancel run once, on the first call to [cancel].
 */
class SubscriptionToken(private val onCancel: () -> Unit) {
    private val cancelled = AtomicBoolean(false)

    /** Ends this subscription. Later calls do nothing. */
    fun cancel() {
        if (cancelled.compareAndSet(false, true)) onCancel()
    }
}

/**
 * A typed publish/subscribe bus. It is safe to use from multiple threads.
 *
 * Every subscriber has its own queue: it receives events in publish order, and a slow
 * subscriber neither delays the others nor causes events to be dropped. The queues are
 * unbounded, so a subscriber that never keeps up holds on to memory.
 *
 * @param dispatcher where handlers passed to [subscribe] run.
 * @param onHandlerError receives anything a handler throws. By default it is written to
 * the console log.
 */
class EventBus(
    private val dispatcher: CoroutineContext = Dispatchers.Default,
    private val onHandlerError: (error: Throwable, event: Any) -> Unit = ::logHandlerError,
) {
    private class Subscriber(val type: KClass<*>) {
        val queue = Channel<Any>(Channel.UNLIMITED)

        @Volatile var active = true
    }

    private val lock = Any()
    private val subscribers = LinkedHashSet<Subscriber>()
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    /** Queues [event] for every current subscriber whose type matches. Never blocks. */
    fun <E : Any> publish(event: E) {
        synchronized(lock) {
            for (subscriber in subscribers) {
                if (subscriber.type.isInstance(event)) subscriber.queue.trySend(event)
            }
        }
    }

    /**
     * Calls [handler] for each event of [eventType] published from now on, one at a time.
     *
     * After [SubscriptionToken.cancel] no further event is delivered; a handler that is
     * already running is left to finish.
     */
    @Suppress("UNCHECKED_CAST")
    fun <E : Any> subscribe(
        eventType: KClass<E>,
        handler: suspend (E) -> Unit,
    ): SubscriptionToken {
        val subscriber = add(eventType)
        scope.launch {
            for (event in subscriber.queue) {
                if (!subscriber.active) break
                try {
                    handler(event as E)
                } catch (error: Throwable) {
                    if (error is CancellationException) ensureActive()
                    runCatching { onHandlerError(error, event) }
                }
            }
        }
        return SubscriptionToken { remove(subscriber) }
    }

    /** Reified form of [subscribe]. */
    inline fun <reified E : Any> subscribe(noinline handler: suspend (E) -> Unit): SubscriptionToken =
        subscribe(E::class, handler)

    /**
     * The events of [eventType] as a [Flow]. Each collection is its own subscription: it
     * starts when collection starts and ends when the collector is cancelled.
     */
    @Suppress("UNCHECKED_CAST")
    fun <E : Any> events(eventType: KClass<E>): Flow<E> =
        flow {
            val subscriber = add(eventType)
            try {
                for (event in subscriber.queue) emit(event as E)
            } finally {
                remove(subscriber)
            }
        }

    /** Reified form of [events]. */
    inline fun <reified E : Any> events(): Flow<E> = events(E::class)

    private fun add(type: KClass<*>): Subscriber {
        val subscriber = Subscriber(type)
        synchronized(lock) { subscribers.add(subscriber) }
        return subscriber
    }

    private fun remove(subscriber: Subscriber) {
        subscriber.active = false
        synchronized(lock) { subscribers.remove(subscriber) }
        subscriber.queue.cancel()
    }
}

private fun logHandlerError(
    error: Throwable,
    event: Any,
) {
    ConsoleLogDestination().write(
        LogLevel.ERROR,
        "EventBus handler failed for ${event::class.simpleName}",
        emptyMap(),
        SyzygyTimestamp.now(),
        error,
    )
}
