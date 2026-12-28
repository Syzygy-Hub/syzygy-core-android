package com.syzygyhub.core.featureflags

import com.syzygyhub.core.errors.TypeMismatchException
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KClass
import kotlin.reflect.typeOf

/**
 * Defines a feature flag with a [key], a [defaultValue], and an optional [description].
 *
 * Create it with `FeatureFlag(key, defaultValue)`, which records [type] and [isNullable] so
 * that reads can be checked. Declare `FeatureFlag<Any?>` to accept a value of any type.
 */
data class FeatureFlag<T>(
    val key: String,
    val defaultValue: T,
    val type: KClass<*>,
    val isNullable: Boolean,
    val description: String = "",
)

/** Creates a [FeatureFlag] for values of type [T]. */
@Suppress("ktlint:standard:function-naming") // factory named after its class
inline fun <reified T> FeatureFlag(
    key: String,
    defaultValue: T,
    description: String = "",
): FeatureFlag<T> {
    val declared = typeOf<T>()
    return FeatureFlag(key, defaultValue, declared.classifier as KClass<*>, declared.isMarkedNullable, description)
}

/**
 * Provides read-only evaluation of feature flags.
 */
interface FeatureFlagProvider {
    /** Returns the current value for the given [flag]. */
    fun <T> value(flag: FeatureFlag<T>): T
}

/**
 * In-memory feature flag provider that supports base values and overrides.
 * Overrides take precedence over base values, which take precedence over defaults.
 * It is safe to use from multiple threads.
 */
class InMemoryFeatureFlagProvider : FeatureFlagProvider {
    /** Lets `null` be stored in a [ConcurrentHashMap]. */
    private class Stored(val value: Any?)

    private val values = ConcurrentHashMap<String, Stored>()
    private val overrides = ConcurrentHashMap<String, Stored>()

    /**
     * Sets the base [value] for a [flag].
     */
    fun <T> setValue(
        flag: FeatureFlag<T>,
        value: T,
    ) {
        values[flag.key] = Stored(value)
    }

    /**
     * Sets an override [value] for a [flag]. Overrides take precedence over base values.
     */
    fun <T> setOverride(
        flag: FeatureFlag<T>,
        value: T,
    ) {
        overrides[flag.key] = Stored(value)
    }

    /**
     * Clears the override for a [flag], reverting to the base value or default.
     */
    fun <T> clearOverride(flag: FeatureFlag<T>) {
        overrides.remove(flag.key)
    }

    /**
     * @throws ClassCastException if the stored value does not fit the flag's type.
     */
    @Suppress("UNCHECKED_CAST")
    override fun <T> value(flag: FeatureFlag<T>): T {
        val stored = overrides[flag.key] ?: values[flag.key] ?: return flag.defaultValue
        val value = stored.value
        val fits = if (value == null) flag.isNullable else flag.type.isInstance(value)
        if (!fits) {
            val expected = "${flag.type.simpleName}${if (flag.isNullable) "?" else ""}"
            val actual = value?.let { it::class.simpleName } ?: "null"
            throw TypeMismatchException("Feature flag '${flag.key}' expects $expected but the stored value is $actual")
        }
        return value as T
    }
}
