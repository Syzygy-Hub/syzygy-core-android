package com.syzygyhub.core.navigation

import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A navigable route with a [path] and optional [parameters].
 */
interface Route {
    /** The path component of the route, e.g. "/home" or "/user/42". */
    val path: String

    /** Key-value parameters extracted from the route. */
    val parameters: Map<String, String> get() = emptyMap()
}

/**
 * A simple data-class implementation of [Route].
 */
data class SimpleRoute(
    override val path: String,
    override val parameters: Map<String, String> = emptyMap(),
) : Route

/**
 * Guard that can prevent navigation to a route.
 */
interface RouteGuard {
    /** Returns true if navigation to [to] should be allowed. */
    fun canNavigate(to: Route): Boolean
}

/**
 * Manages a navigation stack and applies [RouteGuard] checks before navigation.
 *
 * Stack operations are safe to call from multiple threads. Guards run without any lock
 * held, so they may read the router or navigate.
 */
class Router {
    private val lock = Any()
    private val stack = mutableListOf<Route>()
    private val guards = CopyOnWriteArrayList<RouteGuard>()

    /** The route currently at the top of the stack, or null if empty. */
    val currentRoute: Route? get() = synchronized(lock) { stack.lastOrNull() }

    /** The current depth of the navigation stack. */
    val stackDepth: Int get() = synchronized(lock) { stack.size }

    /**
     * Pushes a [route] onto the stack if all guards allow it.
     * @return true if the route was pushed.
     */
    fun push(route: Route): Boolean {
        if (!guardsAllow(route)) return false
        synchronized(lock) { stack.add(route) }
        return true
    }

    /**
     * Pops the top route from the stack.
     * @return the removed route, or null if the stack was empty.
     */
    fun pop(): Route? = synchronized(lock) { stack.removeLastElement() }

    /**
     * Pops all routes except the root (first) entry.
     */
    fun popToRoot() {
        synchronized(lock) {
            while (stack.size > 1) stack.removeLastElement()
        }
    }

    /**
     * Replaces the top route with [route] if all guards allow it. On an empty stack the
     * route is pushed.
     * @return true if the route is now on top.
     */
    fun replace(route: Route): Boolean {
        if (!guardsAllow(route)) return false
        synchronized(lock) {
            stack.removeLastElement()
            stack.add(route)
        }
        return true
    }

    /** Adds a [guard] that is consulted before every navigation. */
    fun addGuard(guard: RouteGuard) {
        guards.add(guard)
    }

    private fun guardsAllow(route: Route): Boolean = guards.all { it.canNavigate(route) }

    // Not MutableList.removeLast(), which is missing on Android before API 35.
    private fun MutableList<Route>.removeLastElement(): Route? = if (isEmpty()) null else removeAt(lastIndex)
}

/**
 * Parses deep link URLs into [Route] instances based on registered patterns.
 *
 * Patterns use `:name` segments for path parameters, e.g. `"/user/:id/profile"`.
 *
 * - For `http` and `https` URLs the host is dropped.
 * - For other schemes the authority is the first path segment, so
 *   `myapp://host/user/42` matches `/host/user/:id`. List it in [ignoredHosts] to drop it.
 * - The query and fragment are dropped, as are empty segments (such as a trailing slash).
 * - Each segment is percent-decoded after the path is split.
 *
 * @param ignoredHosts authorities of custom-scheme URLs that are not part of the path.
 */
class DeepLinkParser(ignoredHosts: Collection<String> = emptyList()) {
    private class PatternEntry(
        val segments: List<String>,
        val factory: (Map<String, String>) -> Route,
    )

    private val ignoredHosts = ignoredHosts.map { it.lowercase() }.toSet()
    private val patterns = CopyOnWriteArrayList<PatternEntry>()

    /**
     * Registers a URL [pattern] with a [routeFactory] that constructs a [Route]
     * from the extracted parameters. Patterns are tried in registration order.
     *
     * @throws IllegalArgumentException if the pattern uses the old `{name}` syntax.
     */
    fun register(
        pattern: String,
        routeFactory: (Map<String, String>) -> Route,
    ) {
        val segments = split(pattern)
        require(segments.none { it.startsWith("{") && it.endsWith("}") }) {
            "Use ':name' for path parameters, not '{name}': $pattern"
        }
        patterns.add(PatternEntry(segments, routeFactory))
    }

    /**
     * Parses a [url] against the registered patterns and returns the first matching
     * [Route], or null if no pattern matches.
     */
    fun parse(url: String): Route? {
        val segments = pathSegments(url)
        for (entry in patterns) {
            val parameters = match(entry.segments, segments) ?: continue
            return entry.factory(parameters)
        }
        return null
    }

    private fun match(
        pattern: List<String>,
        segments: List<String>,
    ): Map<String, String>? {
        if (pattern.size != segments.size) return null
        val parameters = mutableMapOf<String, String>()
        for ((expected, actual) in pattern.zip(segments)) {
            if (expected.length > 1 && expected.startsWith(":")) {
                parameters[expected.substring(1)] = actual
            } else if (expected != actual) {
                return null
            }
        }
        return parameters
    }

    private fun pathSegments(url: String): List<String> {
        val bare = url.substringBefore('#').substringBefore('?')
        val schemeEnd = bare.indexOf("://")
        val scheme = if (schemeEnd > 0) bare.substring(0, schemeEnd) else ""
        val segments =
            if (isScheme(scheme)) {
                val rest = bare.substring(schemeEnd + 3)
                val authority = rest.substringBefore('/')
                val isWeb = scheme.equals("http", true) || scheme.equals("https", true)
                val path = split(rest.substring(authority.length))
                if (isWeb || authority.lowercase() in ignoredHosts) path else split(authority) + path
            } else {
                split(bare)
            }
        return segments.map(::percentDecode)
    }

    private fun isScheme(value: String): Boolean =
        value.isNotEmpty() && value[0].isLetter() && value.all { it.isLetterOrDigit() || it in "+-." }

    private fun split(path: String): List<String> = path.split('/').filter { it.isNotEmpty() }

    /** Decodes `%XX` sequences as UTF-8. Malformed sequences are kept as they are. */
    private fun percentDecode(segment: String): String {
        if ('%' !in segment) return segment
        val source = segment.toByteArray(Charsets.UTF_8)
        val decoded = ByteArrayOutputStream(source.size)
        var index = 0
        while (index < source.size) {
            val byte = source[index].toInt()
            if (byte == '%'.code && index + 2 < source.size) {
                val high = Character.digit(source[index + 1].toInt(), 16)
                val low = Character.digit(source[index + 2].toInt(), 16)
                if (high >= 0 && low >= 0) {
                    decoded.write(high * 16 + low)
                    index += 3
                    continue
                }
            }
            decoded.write(byte)
            index++
        }
        return decoded.toByteArray().toString(Charsets.UTF_8)
    }
}
