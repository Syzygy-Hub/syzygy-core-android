package com.syzygyhub.core.validation

import com.syzygyhub.foundation.primitives.validation.ValidationResult
import com.syzygyhub.foundation.primitives.validation.ValidationRule

/*
 * NOTE — ValidationRule<T> invariance (Tier 2 / v1.1.0):
 *
 * Core previously defined `FieldValidator<in T>` with Kotlin contravariance (`in`),
 * allowing a single validator instance to be used where a supertype validator was expected.
 *
 * Foundation's [ValidationRule]<T> is invariant — it carries no variance modifier.
 * Callers that relied on cross-type variance (e.g. passing a `ValidationRule<String?>` where
 * `ValidationRule<String>` is expected) will encounter a type error and must provide an
 * explicit validator for the exact type.
 *
 * This will be revisited when Foundation's ValidationRule contract is finalised.
 */

/** Validates that a nullable string is not null and not empty after trimming whitespace. */
class RequiredValidator : ValidationRule<String?> {
    override fun validate(value: String?): ValidationResult =
        if (value.isNullOrBlank()) {
            ValidationResult.Invalid(listOf("Field is required"))
        } else {
            ValidationResult.Valid
        }
}

/** Validates that a string has at least [minLength] Unicode code points. */
class MinLengthValidator(val minLength: Int) : ValidationRule<String> {
    override fun validate(value: String): ValidationResult =
        if (value.codePointLength < minLength) {
            ValidationResult.Invalid(listOf("Must be at least $minLength characters"))
        } else {
            ValidationResult.Valid
        }
}

/** Validates that a string has at most [maxLength] Unicode code points. */
class MaxLengthValidator(val maxLength: Int) : ValidationRule<String> {
    override fun validate(value: String): ValidationResult =
        if (value.codePointLength > maxLength) {
            ValidationResult.Invalid(listOf("Must be at most $maxLength characters"))
        } else {
            ValidationResult.Valid
        }
}

private val String.codePointLength: Int get() = codePointCount(0, length)

/**
 * Validates that a string looks like an email address: something, `@`, then a domain with a
 * dot inside it, without whitespace or a second `@`, and at most 254 code points long.
 * This is a plausibility check, not RFC 5321 validation.
 *
 * When [strict] is `true`, these are also enforced:
 * - The local part (before `@`) has at most 64 code points.
 * - There are no consecutive dots.
 * - The local part does not start or end with a dot.
 */
class EmailValidator(val strict: Boolean = false) : ValidationRule<String> {
    override fun validate(value: String): ValidationResult {
        if (!looksLikeEmail(value)) return invalid("Invalid email address")
        if (strict) {
            val localPart = value.substringBefore('@')
            if (localPart.codePointLength > 64) return invalid("Local part exceeds 64 characters")
            if (value.contains("..")) return invalid("Email address must not contain consecutive dots")
            if (localPart.startsWith('.') || localPart.endsWith('.')) {
                return invalid("Local part must not start or end with a dot")
            }
        }
        return ValidationResult.Valid
    }

    private fun invalid(message: String) = ValidationResult.Invalid(listOf(message))

    // Written without a regex so that the running time stays linear.
    private fun looksLikeEmail(value: String): Boolean {
        if (value.codePointLength > 254 || value.any { it.isWhitespace() }) return false
        val at = value.indexOf('@')
        if (at < 1 || at != value.lastIndexOf('@')) return false
        val domain = value.substring(at + 1)
        val dot = domain.indexOf('.', startIndex = 1)
        return dot >= 1 && dot < domain.lastIndex
    }
}

/**
 * Validates that the whole string matches a regular expression.
 *
 * A pattern that does not compile makes every value invalid. The pattern is run as written,
 * so avoid nested quantifiers, which can take very long on some input.
 */
class RegexValidator private constructor(
    private val regex: Regex?,
    val pattern: String,
    val message: String,
) : ValidationRule<String> {
    constructor(pattern: String, message: String) : this(compileOrNull(pattern), pattern, message)

    constructor(pattern: Regex, message: String) : this(pattern, pattern.pattern, message)

    override fun validate(value: String): ValidationResult =
        if (regex != null && regex.matches(value)) {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid(listOf(message))
        }

    private companion object {
        fun compileOrNull(pattern: String): Regex? =
            try {
                Regex(pattern)
            } catch (_: IllegalArgumentException) {
                null
            }
    }
}

/**
 * Controls how a [ValidationPipeline] handles multiple failures.
 */
enum class ValidationMode {
    /** Stops at the first failure. */
    SHORT_CIRCUIT,

    /** Runs all validators and collects all failure messages. */
    COLLECT_ALL,
}

/**
 * Chains multiple [validators] into a pipeline that runs in the given [mode].
 *
 * In [ValidationMode.SHORT_CIRCUIT] mode the first [ValidationResult.Invalid]
 * is returned immediately (messages list intact).  In [ValidationMode.COLLECT_ALL]
 * mode the messages lists from every [ValidationResult.Invalid] are flattened into
 * a single [ValidationResult.Invalid].
 */
class ValidationPipeline<T>(
    private val validators: List<ValidationRule<T>>,
    private val mode: ValidationMode = ValidationMode.SHORT_CIRCUIT,
) : ValidationRule<T> {
    override fun validate(value: T): ValidationResult {
        val errors = mutableListOf<String>()
        for (validator in validators) {
            when (val result = validator.validate(value)) {
                is ValidationResult.Valid -> { /* continue */ }
                is ValidationResult.Invalid -> {
                    if (mode == ValidationMode.SHORT_CIRCUIT) return result
                    errors.addAll(result.messages)
                }
            }
        }
        return if (errors.isEmpty()) {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid(errors)
        }
    }
}
