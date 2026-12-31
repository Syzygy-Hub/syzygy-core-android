package com.syzygyhub.core.navigation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

class DeepLinkTimingTest {
    private val parser =
        DeepLinkParser().apply {
            register("") { SimpleRoute("root") }
            register("/:id") { SimpleRoute("item", it) }
        }

    private fun parseQuickly(url: String): Route? {
        val (route, elapsed) = measureTimedValue { parser.parse(url) }
        assertTrue(elapsed < 1.seconds, "took $elapsed")
        return route
    }

    @Test
    fun `a very long segment followed by a line break is one parameter`() {
        val segment = "a".repeat(100_000) + "\n"

        assertEquals(SimpleRoute("item", mapOf("id" to segment)), parseQuickly("myapp://$segment"))
    }

    @Test
    fun `many slashes leave only the line break`() {
        val url = "myapp://" + "/".repeat(100_000) + "\n"

        assertEquals(SimpleRoute("item", mapOf("id" to "\n")), parseQuickly(url))
    }

    @Test
    fun `everything after many question marks or hashes is dropped`() {
        for (mark in listOf("?", "#")) {
            assertEquals(SimpleRoute("root"), parseQuickly("myapp://" + mark.repeat(100_000) + "\n"))
        }
    }
}
