package com.syzygyhub.core.di

import com.syzygyhub.core.errors.ContainerException
import com.syzygyhub.core.errors.circularDependencyCode
import com.syzygyhub.core.errors.notRegisteredCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlin.reflect.KClass

/**
 * Lifetime scope for a registered dependency.
 */
enum class Lifetime {
    /** One instance, created with the container that registered the factory. */
    SINGLETON,

    /** A new instance on every resolution call. */
    TRANSIENT,

    /** One instance per container that resolves it: a parent and each child get their own. */
    SCOPED,
}

/**
 * Dependency injection container with singleton, transient and scoped lifetimes.
 * It is safe to use from multiple threads and coroutines.
 *
 * Concurrent resolutions of the same singleton or scoped type share one creation. Circular
 * dependencies are detected per resolution chain, which travels in the coroutine context and
 * therefore survives dispatcher changes. A factory that leaves the chain, for example through
 * `runBlocking` or a coroutine launched in an unrelated scope, is not covered.
 *
 * @param parent optional parent container for hierarchical resolution.
 */
class Container(private val parent: Container? = null) {
    private class Registration<T : Any>(
        val lifetime: Lifetime,
        val factory: suspend (Container) -> T,
    )

    private val lock = Any()
    private val registrations = ConcurrentHashMap<KClass<*>, Registration<*>>()

    /** Singletons this container registered and scoped instances it resolved. */
    private val instances = HashMap<KClass<*>, Entry>()

    /**
     * Registers a factory for [type] with the given [lifetime]. Registering a type again
     * replaces the factory and drops the cached instance.
     *
     * The [factory] receives the registering container for singletons, and the resolving
     * container for scoped and transient instances.
     */
    fun <T : Any> register(
        type: KClass<T>,
        lifetime: Lifetime,
        factory: suspend (Container) -> T,
    ) {
        synchronized(lock) {
            registrations[type] = Registration(lifetime, factory)
            instances.remove(type)
        }
    }

    /**
     * Resolves an instance of [type].
     *
     * @throws IllegalStateException if the type is not registered or a circular dependency
     * is detected.
     */
    @Suppress("UNCHECKED_CAST")
    suspend fun <T : Any> resolve(type: KClass<T>): T {
        var owner: Container? = this
        var registration: Registration<*>? = null
        while (owner != null) {
            registration = owner.registrations[type]
            if (registration != null) break
            owner = owner.parent
        }
        if (owner == null || registration == null) {
            throw ContainerException("No registration found for ${type.simpleName}", notRegisteredCode)
        }
        val typed = registration as Registration<T>
        return when (typed.lifetime) {
            Lifetime.SINGLETON -> owner.resolveShared(type, typed)
            Lifetime.SCOPED -> resolveShared(type, typed)
            Lifetime.TRANSIENT -> create(type, typed, null)
        }
    }

    /** Returns the instance cached in this container, creating it if needed. */
    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> resolveShared(
        type: KClass<T>,
        registration: Registration<T>,
    ): T {
        while (true) {
            var isCreator = false
            val entry =
                synchronized(lock) {
                    instances[type]?.takeIf { it.registration === registration }
                        ?: Entry(registration).also {
                            instances[type] = it
                            isCreator = true
                        }
                }
            if (isCreator) return createShared(type, registration, entry)

            when (val outcome = await(type, entry)) {
                is Outcome.Success -> return outcome.value as T
                is Outcome.Failure -> throw outcome.error
                // The creator was cancelled: try again, possibly as the new creator.
                Outcome.Abandoned -> coroutineContext.ensureActive()
            }
        }
    }

    private suspend fun <T : Any> createShared(
        type: KClass<T>,
        registration: Registration<T>,
        entry: Entry,
    ): T {
        try {
            val instance = create(type, registration, entry)
            entry.result.complete(Outcome.Success(instance))
            return instance
        } catch (error: Throwable) {
            synchronized(lock) {
                if (instances[type] === entry) instances.remove(type)
            }
            // A cancellation belongs to the creator alone and must not reach the waiters.
            val cancelled = error is CancellationException
            entry.result.complete(if (cancelled) Outcome.Abandoned else Outcome.Failure(error))
            throw error
        }
    }

    /** Runs the factory with this type added to the resolution chain. */
    private suspend fun <T : Any> create(
        type: KClass<T>,
        registration: Registration<T>,
        entry: Entry?,
    ): T {
        val frames = activeFrames()
        if (frames.any { it.container === this && it.type == type }) throw circular(frames, type)
        val frame = Frame(this, type, entry)
        try {
            return withContext(ResolutionChain(frames + frame)) { registration.factory(this@Container) }
        } finally {
            frame.active = false
        }
    }

    /** The creations that are still running above the current coroutine. */
    private suspend fun activeFrames(): List<Frame> =
        coroutineContext[ResolutionChain]?.frames?.filter { it.active }.orEmpty()

    private suspend fun await(
        type: KClass<*>,
        entry: Entry,
    ): Outcome {
        if (entry.result.isCompleted) return entry.result.await()
        val frames = activeFrames()
        val held = frames.mapNotNull { it.entry }
        if (!WaitGraph.add(held, entry)) throw circular(frames, type)
        try {
            return entry.result.await()
        } finally {
            WaitGraph.remove(held, entry)
        }
    }

    private fun circular(
        frames: List<Frame>,
        type: KClass<*>,
    ): IllegalStateException {
        val path = (frames.map { it.type } + type).joinToString(" -> ") { it.simpleName.toString() }
        val message = "Circular dependency detected for ${type.simpleName}: $path"
        return ContainerException(message, circularDependencyCode)
    }

    /**
     * Removes all registrations and cached instances of this container. Parent and child
     * containers keep their own. Instances already handed out are not affected.
     */
    fun resetRegistrations() {
        synchronized(lock) {
            registrations.clear()
            instances.clear()
        }
    }

    /** Drops this container's instances and registrations. Call it when the scope ends. */
    fun dispose() {
        resetRegistrations()
    }

    /**
     * Creates a child container. It inherits this container's registrations, can override
     * them, and keeps its own [Lifetime.SCOPED] instances.
     */
    fun createChildContainer(): Container = Container(parent = this)

    private sealed class Outcome {
        class Success(val value: Any) : Outcome()

        class Failure(val error: Throwable) : Outcome()

        data object Abandoned : Outcome()
    }

    private class Entry(val registration: Registration<*>) {
        val result = CompletableDeferred<Outcome>()
    }

    private class Frame(
        val container: Container,
        val type: KClass<*>,
        val entry: Entry?,
    ) {
        @Volatile var active = true
    }

    private class ResolutionChain(val frames: List<Frame>) : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<ResolutionChain>
    }

    /**
     * Tracks which unfinished creations wait for which others, so that two chains entering
     * a cycle from both ends fail instead of waiting for each other forever.
     */
    private object WaitGraph {
        private val edges = HashMap<Entry, MutableList<Entry>>()

        /** Records that [held] wait for [target]; returns false if that would be a cycle. */
        @Synchronized
        fun add(
            held: List<Entry>,
            target: Entry,
        ): Boolean {
            if (held.isEmpty()) return true
            val pending = ArrayDeque(listOf(target))
            val seen = HashSet<Entry>()
            while (pending.isNotEmpty()) {
                val next = pending.removeLast()
                if (next in held) return false
                if (seen.add(next)) edges[next]?.let { pending.addAll(it) }
            }
            held.forEach { edges.getOrPut(it) { mutableListOf() }.add(target) }
            return true
        }

        @Synchronized
        fun remove(
            held: List<Entry>,
            target: Entry,
        ) {
            held.forEach { entry ->
                val targets = edges[entry] ?: return@forEach
                targets.remove(target)
                if (targets.isEmpty()) edges.remove(entry)
            }
        }
    }
}

/**
 * Registers a factory using a reified type parameter.
 */
inline fun <reified T : Any> Container.register(
    lifetime: Lifetime,
    noinline factory: suspend (Container) -> T,
) {
    register(T::class, lifetime, factory)
}

/**
 * Resolves an instance using a reified type parameter.
 */
suspend inline fun <reified T : Any> Container.resolve(): T = resolve(T::class)
