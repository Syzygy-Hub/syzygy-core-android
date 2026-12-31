package com.syzygyhub.core.errors

import com.syzygyhub.core.configuration.ConfigKey
import com.syzygyhub.core.configuration.ConfigRegistry
import com.syzygyhub.core.di.Container
import com.syzygyhub.core.di.Lifetime
import com.syzygyhub.core.di.register
import com.syzygyhub.core.di.resolve
import com.syzygyhub.core.featureflags.FeatureFlag
import com.syzygyhub.core.featureflags.InMemoryFeatureFlagProvider
import com.syzygyhub.foundation.errors.SyzygyError
import com.syzygyhub.foundation.errors.SyzygyErrorSeverity
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class CoreErrorsTest {
    private fun assertSyzygyError(
        error: Throwable,
        code: String,
        message: String,
    ) {
        val syzygy = assertIs<SyzygyError>(error)
        assertEquals(code, syzygy.code.rawValue)
        assertEquals(SyzygyErrorSeverity.ERROR, syzygy.severity)
        assertEquals(message, syzygy.message)
        assertEquals(message, error.message)
    }

    @Test
    fun `a config value of the wrong type is a ClassCastException with a code`() {
        val config = ConfigRegistry()
        config.set(ConfigKey("limit", "ten"), "ten")

        val error = assertFailsWith<ClassCastException> { config.get(ConfigKey("limit", 1)) }

        assertSyzygyError(error, "type_mismatch", "Config key 'limit' expects Int but the stored value is String")
    }

    @Test
    fun `a flag value of the wrong type is a ClassCastException with a code`() {
        val flags = InMemoryFeatureFlagProvider()
        flags.setValue(FeatureFlag("dark", "yes"), "yes")

        val error = assertFailsWith<ClassCastException> { flags.value(FeatureFlag("dark", false)) }

        assertSyzygyError(error, "type_mismatch", "Feature flag 'dark' expects Boolean but the stored value is String")
    }

    @Test
    fun `resolving an unregistered type is an IllegalStateException with a code`() =
        runTest {
            val error = assertFailsWith<IllegalStateException> { Container().resolve<String>() }

            assertSyzygyError(error, "not_registered", "No registration found for String")
        }

    @Test
    fun `a disposed container reports that nothing is registered, as before`() =
        runTest {
            val container = Container()
            container.register(Lifetime.SINGLETON) { "value" }
            container.dispose()

            val error = assertFailsWith<IllegalStateException> { container.resolve<String>() }

            assertSyzygyError(error, "not_registered", "No registration found for String")
        }

    @Test
    fun `a circular dependency is an IllegalStateException with a code`() =
        runTest {
            val container = Container()
            container.register(Lifetime.SINGLETON) { it.resolve<String>() }

            val error = assertFailsWith<IllegalStateException> { container.resolve<String>() }

            assertSyzygyError(
                error,
                "circular_dependency",
                "Circular dependency detected for String: String -> String",
            )
        }
}
