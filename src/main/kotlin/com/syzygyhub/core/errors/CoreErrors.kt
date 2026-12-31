package com.syzygyhub.core.errors

import com.syzygyhub.foundation.errors.SyzygyError
import com.syzygyhub.foundation.errors.SyzygyErrorCode
import com.syzygyhub.foundation.errors.SyzygyErrorSeverity

// What Core throws. Each is still the exception type 3.5.0 threw, and also a SyzygyError.

internal val typeMismatchCode = SyzygyErrorCode("type_mismatch")
internal val notRegisteredCode = SyzygyErrorCode("not_registered")
internal val circularDependencyCode = SyzygyErrorCode("circular_dependency")

internal class TypeMismatchException(override val message: String) :
    ClassCastException(message),
    SyzygyError {
    override val code: SyzygyErrorCode get() = typeMismatchCode
    override val severity: SyzygyErrorSeverity get() = SyzygyErrorSeverity.ERROR
    override val underlyingError: Throwable? get() = null
}

internal class ContainerException(
    override val message: String,
    override val code: SyzygyErrorCode,
) : IllegalStateException(message),
    SyzygyError {
    override val severity: SyzygyErrorSeverity get() = SyzygyErrorSeverity.ERROR
    override val underlyingError: Throwable? get() = null
}
