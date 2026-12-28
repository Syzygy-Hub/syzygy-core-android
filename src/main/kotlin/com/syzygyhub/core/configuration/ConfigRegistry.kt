package com.syzygyhub.core.configuration

import com.syzygyhub.core.errors.TypeMismatchException
import com.syzygyhub.foundation.sharedtypes.SyzygyEnvironment
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass
import kotlin.reflect.typeOf

/**
 * A typed configuration key with a [name] and a [defaultValue].
 *
 * Create it with `ConfigKey(name, defaultValue)`, which records [type] and [isNullable] so
 * that reads can be checked. Generic type arguments are erased: a `List<Int>` cannot be
 * told from a `List<String>`. Declare `ConfigKey<Any?>` to accept a value of any type.
 */
data class ConfigKey<T>(
    val name: String,
    val defaultValue: T,
    val type: KClass<*>,
    val isNullable: Boolean,
)

/** Creates a [ConfigKey] for values of type [T]. */
@Suppress("ktlint:standard:function-naming") // factory named after its class
inline fun <reified T> ConfigKey(
    name: String,
    defaultValue: T,
): ConfigKey<T> {
    val declared = typeOf<T>()
    return ConfigKey(name, defaultValue, declared.classifier as KClass<*>, declared.isMarkedNullable)
}

/**
 * In-memory configuration registry with typed access and per-environment overlays.
 *
 * Values set without an environment apply to all environments (global).
 * Values set with a specific environment override global values when that
 * environment is active. It is safe to use from multiple threads.
 *
 * @param initialEnvironment the starting environment.
 */
class ConfigRegistry(initialEnvironment: SyzygyEnvironment = SyzygyEnvironment.PRODUCTION) {
    /** Lets `null` be stored in a [ConcurrentHashMap]. */
    private class Stored(val value: Any?)

    /** The currently active environment. */
    @Volatile
    var environment: SyzygyEnvironment = initialEnvironment
        private set

    private val globalValues = ConcurrentHashMap<String, Stored>()
    private val envValues = ConcurrentHashMap<SyzygyEnvironment, ConcurrentHashMap<String, Stored>>()

    /**
     * Returns the value for [key] in the current environment.
     * Resolution order: environment-specific value > global value > default.
     *
     * @throws ClassCastException if the stored value does not fit the key's type.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T> get(key: ConfigKey<T>): T {
        val stored = envValues[environment]?.get(key.name) ?: globalValues[key.name] ?: return key.defaultValue
        val value = stored.value
        val fits = if (value == null) key.isNullable else key.type.isInstance(value)
        if (!fits) {
            val expected = "${key.type.simpleName}${if (key.isNullable) "?" else ""}"
            val actual = value?.let { it::class.simpleName } ?: "null"
            throw TypeMismatchException("Config key '${key.name}' expects $expected but the stored value is $actual")
        }
        return value as T
    }

    /**
     * Sets a global [value] for [key] (applies to all environments unless overridden).
     */
    fun <T> set(
        key: ConfigKey<T>,
        value: T,
    ) {
        globalValues[key.name] = Stored(value)
    }

    /**
     * Sets a [value] for [key] only in [forEnvironment].
     */
    fun <T> set(
        key: ConfigKey<T>,
        value: T,
        forEnvironment: SyzygyEnvironment,
    ) {
        envValues.getOrPut(forEnvironment) { ConcurrentHashMap() }[key.name] = Stored(value)
    }

    /**
     * Switches the active environment to [to].
     */
    fun switchEnvironment(to: SyzygyEnvironment) {
        environment = to
    }
}
