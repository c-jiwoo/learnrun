package com.learnrun.core.domain.common

import com.learnrun.core.domain.model.consent.ConsentKind
import java.time.Duration

/** 단발 명령의 결과. 오류 종류는 android-interfaces.md의 여섯 가지로 나눈다. */
sealed interface DomainResult<out T> {
    data class Success<out T>(
        val value: T,
    ) : DomainResult<T>

    data class Failure(
        val error: DomainError,
    ) : DomainResult<Nothing>
}

sealed interface DomainError {
    data object Unauthenticated : DomainError

    data object Offline : DomainError

    /** [code]는 [ValidationCodes] 또는 각 spec이 정한 코드, [field]는 점으로 이은 필드 경로다. */
    data class Validation(
        val code: String,
        val field: String? = null,
    ) : DomainError

    data class Conflict(
        val code: String,
    ) : DomainError

    data class ConsentRequired(
        val kind: ConsentKind,
    ) : DomainError

    data class Unavailable(
        val retryAfter: Duration? = null,
    ) : DomainError
}

object ValidationCodes {
    const val REQUIRED = "REQUIRED"
    const val NOT_ALLOWED = "NOT_ALLOWED"
    const val NOT_FINITE = "NOT_FINITE"
    const val OUT_OF_RANGE = "OUT_OF_RANGE"
    const val INVALID_FORMAT = "INVALID_FORMAT"
    const val UNKNOWN_CODE = "UNKNOWN_CODE"
    const val DUPLICATE = "DUPLICATE"
    const val ORDER = "ORDER"
    const val OVERLAP = "OVERLAP"
    const val MISMATCH = "MISMATCH"
    const val INVALID_TRANSITION = "INVALID_TRANSITION"
    const val SUPPLEMENT_ALREADY_APPLIED = "SUPPLEMENT_ALREADY_APPLIED"
}

fun <T> DomainResult<T>.getOrNull(): T? = (this as? DomainResult.Success)?.value

fun DomainResult<*>.errorOrNull(): DomainError? = (this as? DomainResult.Failure)?.error

val DomainResult<*>.isSuccess: Boolean get() = this is DomainResult.Success

inline fun <T, R> DomainResult<T>.map(transform: (T) -> R): DomainResult<R> =
    when (this) {
        is DomainResult.Success -> DomainResult.Success(transform(value))
        is DomainResult.Failure -> this
    }

inline fun <T, R> DomainResult<T>.flatMap(transform: (T) -> DomainResult<R>): DomainResult<R> =
    when (this) {
        is DomainResult.Success -> transform(value)
        is DomainResult.Failure -> this
    }

fun validationFailure(
    code: String,
    field: String? = null,
): DomainResult.Failure = DomainResult.Failure(DomainError.Validation(code, field))

/** 코드 문자열을 enum으로 읽는다. 목록 밖 값은 UNKNOWN_CODE로 거절한다. */
inline fun <reified E : Enum<E>> enumCode(
    raw: String,
    field: String,
): DomainResult<E> =
    enumValues<E>()
        .firstOrNull { it.name == raw }
        ?.let { DomainResult.Success(it) }
        ?: validationFailure(ValidationCodes.UNKNOWN_CODE, field)
