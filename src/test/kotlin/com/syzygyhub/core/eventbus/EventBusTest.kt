package com.syzygyhub.core.eventbus

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class EventBusTest {
    data class UserEvent(val name: String)

    data class SystemEvent(val code: Int)

    @Test
    fun `flow receives only its type`() =
        runTest {
            val bus = EventBus()
            val received = mutableListOf<SystemEvent>()
            val job =
                launch(UnconfinedTestDispatcher(testScheduler)) {
                    bus.events<SystemEvent>().take(2).toList(received)
                }
            bus.publish(UserEvent("ignored"))
            bus.publish(SystemEvent(1))
            bus.publish(SystemEvent(2))
            job.join()
            assertEquals(listOf(SystemEvent(1), SystemEvent(2)), received)
        }

    @Test
    fun `handler gets events in publish order`() =
        runTest {
            val bus = EventBus(UnconfinedTestDispatcher(testScheduler))
            val received = mutableListOf<Int>()
            bus.subscribe<Int> {
                delay(1)
                received.add(it)
            }
            (1..200).forEach(bus::publish)
            testScheduler.advanceUntilIdle()
            assertEquals((1..200).toList(), received)
        }

    @Test
    fun `order is kept on a multi threaded dispatcher`() =
        runBlocking {
            val bus = EventBus(Dispatchers.Default)
            val received = mutableListOf<Int>()
            val done = CompletableDeferred<Unit>()
            bus.subscribe<Int> {
                received.add(it)
                if (received.size == 1_000) done.complete(Unit)
            }
            (1..1_000).forEach(bus::publish)
            withTimeout(5_000) { done.await() }
            assertEquals((1..1_000).toList(), received)
        }

    @Test
    fun `nothing is delivered after cancel`() =
        runTest {
            val bus = EventBus(UnconfinedTestDispatcher(testScheduler))
            val gate = CompletableDeferred<Unit>()
            val received = mutableListOf<Int>()
            val token =
                bus.subscribe<Int> {
                    received.add(it)
                    gate.await()
                }
            bus.publish(1)
            bus.publish(2)
            token.cancel()
            bus.publish(3)
            gate.complete(Unit)
            testScheduler.advanceUntilIdle()
            assertEquals(listOf(1), received)
        }

    @Test
    fun `cancelling twice does not remove another subscriber`() =
        runTest {
            val bus = EventBus(UnconfinedTestDispatcher(testScheduler))
            val first = mutableListOf<Int>()
            val second = mutableListOf<Int>()
            val token = bus.subscribe<Int> { first.add(it) }
            bus.subscribe<Int> { second.add(it) }
            token.cancel()
            token.cancel()
            bus.publish(1)
            assertEquals(emptyList(), first)
            assertEquals(listOf(1), second)
        }

    @Test
    fun `a slow subscriber causes no drops`() =
        runTest {
            val bus = EventBus(UnconfinedTestDispatcher(testScheduler))
            val slow = mutableListOf<Int>()
            val fast = mutableListOf<Int>()
            val gate = CompletableDeferred<Unit>()
            bus.subscribe<Int> {
                gate.await()
                slow.add(it)
            }
            bus.subscribe<Int> { fast.add(it) }
            (1..500).forEach(bus::publish)
            assertEquals(500, fast.size)
            gate.complete(Unit)
            testScheduler.advanceUntilIdle()
            assertEquals((1..500).toList(), slow)
        }

    @Test
    fun `handler errors are reported and isolated`() =
        runTest {
            val errors = mutableListOf<Pair<String?, Any>>()
            val bus =
                EventBus(UnconfinedTestDispatcher(testScheduler)) { error, event -> errors.add(error.message to event) }
            val failing = mutableListOf<Int>()
            val healthy = mutableListOf<Int>()
            bus.subscribe<Int> {
                failing.add(it)
                if (it == 1) throw AssertionError("boom")
                if (it == 2) withTimeout(1) { delay(10) }
            }
            bus.subscribe<Int> { healthy.add(it) }
            (1..3).forEach(bus::publish)
            testScheduler.advanceUntilIdle()
            assertEquals(listOf(1, 2, 3), failing)
            assertEquals(listOf(1, 2, 3), healthy)
            assertEquals(listOf<Any>(1, 2), errors.map { it.second })
            assertEquals("boom", errors.first().first)
        }

    @Test
    fun `handler errors go to the console log by default`() =
        runTest {
            val original = System.out
            val output = ByteArrayOutputStream()
            System.setOut(PrintStream(output))
            try {
                val bus = EventBus(UnconfinedTestDispatcher(testScheduler))
                bus.subscribe<Int> { error("broken handler") }
                bus.publish(1)
            } finally {
                System.setOut(original)
            }
            assertTrue(output.toString().contains("broken handler"), output.toString())
        }
}
