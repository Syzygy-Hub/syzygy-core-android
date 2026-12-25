package com.syzygyhub.core.navigation

import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RouterTest {
    @Test
    fun `push and pop routes`() {
        val router = Router()
        router.push(SimpleRoute("/home"))
        router.push(SimpleRoute("/settings"))
        assertEquals(2, router.stackDepth)
        assertEquals("/settings", router.currentRoute?.path)
        val popped = router.pop()
        assertEquals("/settings", popped?.path)
        assertEquals("/home", router.currentRoute?.path)
    }

    @Test
    fun `popToRoot keeps only first route`() {
        val router = Router()
        router.push(SimpleRoute("/root"))
        router.push(SimpleRoute("/a"))
        router.push(SimpleRoute("/b"))
        router.popToRoot()
        assertEquals(1, router.stackDepth)
        assertEquals("/root", router.currentRoute?.path)
    }

    @Test
    fun `guard blocks navigation`() {
        val router = Router()
        router.addGuard(
            object : RouteGuard {
                override fun canNavigate(to: Route) = to.path != "/admin"
            },
        )
        assertTrue(router.push(SimpleRoute("/home")))
        assertFalse(router.push(SimpleRoute("/admin")))
        assertEquals(1, router.stackDepth)
    }

    @Test
    fun `replace swaps top of stack`() {
        val router = Router()
        router.push(SimpleRoute("/a"))
        router.replace(SimpleRoute("/b"))
        assertEquals(1, router.stackDepth)
        assertEquals("/b", router.currentRoute?.path)
    }

    @Test
    fun `replace on empty stack pushes and returns true`() {
        val router = Router()
        assertTrue(router.replace(SimpleRoute("/first")))
        assertEquals(1, router.stackDepth)
        assertEquals("/first", router.currentRoute?.path)
    }

    @Test
    fun `popping an empty router returns null`() {
        val router = Router()
        assertNull(router.pop())
        router.popToRoot()
        assertEquals(0, router.stackDepth)
    }

    @Test
    fun `a guard can read the router and navigate`() {
        val router = Router()
        router.push(SimpleRoute("/home"))
        router.addGuard(
            object : RouteGuard {
                override fun canNavigate(to: Route): Boolean {
                    if (to.path != "/admin") return true
                    // Another thread must be able to use the router while a guard runs.
                    val other = Thread { router.push(SimpleRoute("/login-${router.stackDepth}")) }
                    other.start()
                    other.join(2_000)
                    return !other.isAlive && router.currentRoute?.path == "/home"
                }
            },
        )
        assertFalse(router.push(SimpleRoute("/admin")))
        assertEquals("/login-1", router.currentRoute?.path)
    }

    @Test
    fun `concurrent pops do not throw`() {
        val router = Router()
        repeat(1_000) { router.push(SimpleRoute("/$it")) }
        val popped = AtomicInteger()
        val threads = (1..8).map { Thread { while (router.pop() != null) popped.incrementAndGet() } }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals(1_000, popped.get())
    }

    private fun userId(
        url: String,
        pattern: String = "/user/:id",
        ignoredHosts: List<String> = emptyList(),
    ): String? {
        val parser = DeepLinkParser(ignoredHosts)
        parser.register(pattern) { SimpleRoute("/user", it) }
        return parser.parse(url)?.parameters?.get("id")
    }

    @Test
    fun `custom scheme authority is the first segment`() {
        assertEquals("42", userId("myapp://user/42"))
        assertNull(userId("myapp://host/user/42"))
        assertEquals("42", userId("myapp://host/user/42", pattern = "/host/user/:id"))
        assertEquals("42", userId("myapp://host/user/42", ignoredHosts = listOf("host")))
        assertEquals("42", userId("myapp://HOST/user/42", ignoredHosts = listOf("Host")))
        assertEquals("42", userId("myapp:///user/42"))
    }

    @Test
    fun `web host, query, fragment and trailing slash are dropped`() {
        assertEquals("42", userId("https://ex.com/user/42?ref=x#a"))
        assertEquals("42", userId("HTTP://ex.com:8080/user/42/"))
        assertEquals("42", userId("/user/42?ref=x"))
        assertEquals("42", userId("/user/42/"))
        assertEquals("42", userId("/user/42#top?x"))
        assertNull(userId("https://ex.com?next=/user/42"))
    }

    @Test
    fun `segments are percent decoded after splitting`() {
        assertEquals("a b", userId("/user/a%20b"))
        assertEquals("a/b", userId("/user/a%2Fb"))
        assertEquals("é+", userId("/user/%C3%A9+"))
        assertEquals("100%", userId("/user/100%"))
        assertEquals("%zz", userId("/user/%zz"))
    }

    @Test
    fun `a URL inside a path is not read as a scheme`() {
        val parser = DeepLinkParser()
        parser.register("/go/:target") { SimpleRoute("/go", it) }
        assertEquals("https://ex.com", parser.parse("/go/https%3A%2F%2Fex.com")?.parameters?.get("target"))
        assertNull(parser.parse("/other"))
    }

    @Test
    fun `patterns are literal apart from parameters`() {
        val parser = DeepLinkParser()
        parser.register("/a.b/:x/:y") { SimpleRoute("/ab", it) }
        assertEquals(mapOf("x" to "1", "y" to "2"), parser.parse("/a.b/1/2")?.parameters)
        assertNull(parser.parse("/axb/1/2"))
        assertNull(parser.parse("/a.b/1"))
    }

    @Test
    fun `brace parameters are rejected`() {
        assertFailsWith<IllegalArgumentException> {
            DeepLinkParser().register("/user/{id}") { SimpleRoute("/user", it) }
        }
    }
}
