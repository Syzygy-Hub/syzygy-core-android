package com.syzygyhub.core.di

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Each test runs under a timeout, so that a hang fails instead of blocking the build. */
class ContainerConcurrencyTest {
    private class A

    private class B

    private fun timed(block: suspend CoroutineScope.() -> Unit) = runBlocking { withTimeout(5_000) { block() } }

    @Test
    fun `concurrent singleton resolves on one thread share one creation`() =
        timed {
            val calls = AtomicInteger()
            val container = Container()
            container.register(Lifetime.SINGLETON) {
                calls.incrementAndGet()
                delay(20)
                A()
            }
            val results = List(5) { async { container.resolve<A>() } }.awaitAll()
            assertEquals(1, calls.get())
            results.forEach { assertSame(results.first(), it) }
        }

    @Test
    fun `concurrent transient resolves are not a cycle`() =
        timed {
            val container = Container()
            container.register(Lifetime.TRANSIENT) {
                delay(20)
                A()
            }
            val (first, second) = List(2) { async { container.resolve<A>() } }.awaitAll()
            assertNotSame(first, second)
        }

    @Test
    fun `a cycle is found across dispatcher changes`() =
        timed {
            Lifetime.entries.forEach { lifetime ->
                val container = Container()
                container.register(lifetime) {
                    withContext(Dispatchers.IO) { it.resolve<B>() }
                    A()
                }
                container.register(lifetime) {
                    coroutineScope { async(Dispatchers.Default) { it.resolve<A>() }.await() }
                    B()
                }
                val error = assertFailsWith<IllegalStateException> { container.resolve<A>() }
                assertTrue(error.message!!.contains("Circular dependency"), error.message)
            }
        }

    @Test
    fun `a cycle entered from both ends fails instead of hanging`() =
        timed {
            val container = Container()
            val aStarted = CompletableDeferred<Unit>()
            val bStarted = CompletableDeferred<Unit>()
            container.register(Lifetime.SINGLETON) {
                aStarted.complete(Unit)
                bStarted.await()
                it.resolve<B>()
                A()
            }
            container.register(Lifetime.SINGLETON) {
                bStarted.complete(Unit)
                aStarted.await()
                it.resolve<A>()
                B()
            }
            val a = async(Dispatchers.Default) { runCatching { container.resolve<A>() } }
            val b = async(Dispatchers.Default) { runCatching { container.resolve<B>() } }
            assertTrue(a.await().exceptionOrNull() is IllegalStateException)
            assertTrue(b.await().exceptionOrNull() is IllegalStateException)
        }

    @Test
    fun `a decorator may resolve the same type from its parent`() =
        timed {
            val parent = Container()
            parent.register(Lifetime.SINGLETON) { "base" }
            val child = parent.createChildContainer()
            child.register(Lifetime.SINGLETON) { "wrapped " + parent.resolve<String>() }
            assertEquals("wrapped base", child.resolve<String>())
        }

    @Test
    fun `a failed factory does not leave an entry behind`() =
        timed {
            listOf<Throwable>(RuntimeException("boom"), AssertionError("boom")).forEach { failure ->
                val calls = AtomicInteger()
                val container = Container()
                container.register(Lifetime.SINGLETON) {
                    delay(20)
                    if (calls.incrementAndGet() == 1) throw failure
                    A()
                }
                val both = List(2) { async { runCatching { container.resolve<A>() } } }.awaitAll()
                assertTrue(both.all { it.exceptionOrNull()?.message == "boom" })
                container.resolve<A>()
                assertEquals(2, calls.get())
            }
        }

    @Test
    fun `a cancelled creator does not cancel the waiters`() =
        timed {
            val calls = AtomicInteger()
            val started = CompletableDeferred<Unit>()
            val container = Container()
            container.register(Lifetime.SINGLETON) {
                if (calls.incrementAndGet() == 1) {
                    started.complete(Unit)
                    delay(10_000)
                }
                A()
            }
            val creator = launch(Dispatchers.Default) { container.resolve<A>() }
            started.await()
            val waiters = List(3) { async(Dispatchers.Default) { container.resolve<A>() } }
            delay(20)
            creator.cancel()
            val results = waiters.awaitAll()
            assertEquals(2, calls.get())
            results.forEach { assertSame(results.first(), it) }
        }

    @Test
    fun `registering again replaces the factory and the cached instance`() =
        timed {
            val parent = Container()
            val child = parent.createChildContainer()
            parent.register(Lifetime.SINGLETON) { "old" }
            parent.register(Lifetime.SCOPED) { StringBuilder("old") }
            assertEquals("old", child.resolve<String>())
            assertEquals("old", child.resolve<StringBuilder>().toString())

            parent.register(Lifetime.SINGLETON) { "new" }
            parent.register(Lifetime.SCOPED) { StringBuilder("new") }
            assertEquals("new", child.resolve<String>())
            assertEquals("new", child.resolve<StringBuilder>().toString())
        }

    @Test
    fun `singletons use the registering container and scoped instances the resolving one`() =
        timed {
            val parent = Container()
            parent.register(Lifetime.SINGLETON) { "parent" }
            parent.register(Lifetime.SINGLETON) { StringBuilder(it.resolve<String>()) }
            parent.register(Lifetime.SCOPED) { StringBuffer(it.resolve<String>()) }
            val child = parent.createChildContainer()
            child.register(Lifetime.SINGLETON) { "child" }

            assertEquals("parent", child.resolve<StringBuilder>().toString())
            assertEquals("child", child.resolve<StringBuffer>().toString())
        }

    @Test
    fun `dispose drops registrations and instances but not the parent's`() =
        timed {
            val parent = Container()
            parent.register(Lifetime.SINGLETON) { "parent" }
            val child = parent.createChildContainer()
            child.register(Lifetime.SINGLETON) { A() }
            child.resolve<A>()
            child.dispose()
            assertFailsWith<IllegalStateException> { child.resolve<A>() }
            assertEquals("parent", child.resolve<String>())
        }
}
