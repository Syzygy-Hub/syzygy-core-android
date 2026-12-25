package com.syzygyhub.core.configuration

import com.syzygyhub.foundation.sharedtypes.SyzygyEnvironment
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ConfigRegistryTest {
    private val apiUrl = ConfigKey("api_url", "https://default.api")
    private val timeout = ConfigKey("timeout", 30)

    @Test
    fun `returns default when nothing set`() {
        val registry = ConfigRegistry()
        assertEquals("https://default.api", registry.get(apiUrl))
    }

    @Test
    fun `global set overrides default`() {
        val registry = ConfigRegistry()
        registry.set(apiUrl, "https://custom.api")
        assertEquals("https://custom.api", registry.get(apiUrl))
    }

    @Test
    fun `environment specific value overrides global`() {
        // Core's DEVELOPMENT is represented by SyzygyEnvironment.DEBUG in Foundation
        val registry = ConfigRegistry(SyzygyEnvironment.DEBUG)
        registry.set(apiUrl, "https://global.api")
        registry.set(apiUrl, "https://dev.api", SyzygyEnvironment.DEBUG)
        assertEquals("https://dev.api", registry.get(apiUrl))
    }

    @Test
    fun `switchEnvironment changes active config`() {
        val registry = ConfigRegistry(SyzygyEnvironment.PRODUCTION)
        registry.set(timeout, 60, SyzygyEnvironment.PRODUCTION)
        registry.set(timeout, 5, SyzygyEnvironment.DEBUG)
        assertEquals(60, registry.get(timeout))
        registry.switchEnvironment(SyzygyEnvironment.DEBUG)
        assertEquals(5, registry.get(timeout))
    }

    @Test
    fun `environment property reflects current`() {
        val registry = ConfigRegistry(SyzygyEnvironment.STAGING)
        assertEquals(SyzygyEnvironment.STAGING, registry.environment)
    }

    @Test
    fun `a value of the wrong type is reported clearly`() {
        val registry = ConfigRegistry()
        registry.set(ConfigKey("timeout", "soon"), "later")
        val error = assertFailsWith<ClassCastException> { registry.get(timeout) }
        assertEquals("Config key 'timeout' expects Int but the stored value is String", error.message)
    }

    @Test
    fun `null is stored and read back for a nullable key`() {
        val registry = ConfigRegistry()
        val key = ConfigKey<String?>("proxy", "default")
        registry.set(key, null)
        assertNull(registry.get(key))
        assertFailsWith<ClassCastException> { registry.get(ConfigKey("proxy", "x")) }
    }

    @Test
    fun `an Any key with a null default accepts any type`() {
        val registry = ConfigRegistry()
        val key = ConfigKey<Any?>("anything", null)
        assertNull(registry.get(key))
        registry.set(key, 1)
        assertEquals(1, registry.get(key))
        registry.set(key, "one")
        assertEquals("one", registry.get(key))
    }

    @Test
    fun `subtypes of the key type are accepted`() {
        val registry = ConfigRegistry()
        val key = ConfigKey("hosts", listOf("a"))
        registry.set(key, mutableListOf("b", "c"))
        assertEquals(listOf("b", "c"), registry.get(key))
    }
}
