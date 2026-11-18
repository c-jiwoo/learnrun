package com.learnrun.core.data.network.dto

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Id
import java.util.UUID

/** DTO → 도메인 변환 중 첫 오류에서 멈추기 위한 내부 예외. 밖으로 나가지 않는다. */
internal class WireDecodeException(
    val error: DomainError.Validation,
) : RuntimeException(error.code, null, false, false)

/** DTO 변환 범위. [prefix]는 오류 field 경로(`tracking.segments[0].kind`)의 앞부분이다. */
internal class WireScope(
    val prefix: String,
) {
    fun path(field: String): String =
        when {
            prefix.isEmpty() -> field
            field.isEmpty() -> prefix
            else -> "$prefix.$field"
        }

    fun fail(
        code: String,
        field: String,
    ): Nothing = throw WireDecodeException(DomainError.Validation(code, path(field)))

    /** enum 원문을 읽는다. 목록 밖 값은 계산하지 않고 UNKNOWN_CODE로 거절한다(research 6절). */
    inline fun <reified E : Enum<E>> code(
        raw: String,
        field: String,
    ): E = enumValues<E>().firstOrNull { it.name == raw } ?: fail(ValidationCodes.UNKNOWN_CODE, field)

    inline fun <reified E : Enum<E>> codeOrNull(
        raw: String?,
        field: String,
    ): E? = raw?.let { code<E>(it, field) }

    inline fun <T> nested(
        field: String,
        block: WireScope.() -> T,
    ): T = WireScope(path(field)).block()

    inline fun <T, R> each(
        field: String,
        items: List<T>,
        transform: WireScope.(T) -> R,
    ): List<R> = items.mapIndexed { index, item -> WireScope(path("$field[$index]")).transform(item) }

    /** 도메인 검증 결과를 이 범위 경로 아래로 옮긴다. */
    fun <T> valid(result: DomainResult<T>): T =
        when (result) {
            is DomainResult.Success -> {
                result.value
            }

            is DomainResult.Failure -> {
                val error = result.error as? DomainError.Validation ?: DomainError.Validation(ValidationCodes.INVALID_FORMAT)
                throw WireDecodeException(error.copy(field = listOfNotNull(prefix.ifEmpty { null }, error.field).joinToString(".")))
            }
        }
}

internal inline fun <T> decodeWire(block: WireScope.() -> T): DomainResult<T> =
    try {
        DomainResult.Success(WireScope("").block())
    } catch (e: WireDecodeException) {
        DomainResult.Failure(e.error)
    }

internal fun UUID.toId(): Id = Id(this)
