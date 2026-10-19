package com.learnrun.core.domain.common

/**
 * 모델 검증용 내부 도구. 첫 번째로 어긋난 규칙 하나만 남긴다.
 * field는 상위 경로를 붙여 `tracking.segments[1].endedAt`처럼 만든다.
 */
internal class Checks(
    private val prefix: String = "",
) {
    var error: DomainError.Validation? = null
        private set

    private fun path(field: String): String = if (prefix.isEmpty()) field else "$prefix.$field"

    fun fail(
        field: String,
        code: String,
    ) {
        if (error == null) error = DomainError.Validation(code, path(field))
    }

    fun check(
        condition: Boolean,
        field: String,
        code: String,
    ) {
        if (!condition) fail(field, code)
    }

    fun required(
        value: Any?,
        field: String,
    ) = check(value != null, field, ValidationCodes.REQUIRED)

    fun absent(
        value: Any?,
        field: String,
    ) = check(value == null, field, ValidationCodes.NOT_ALLOWED)

    /** NaN·Infinity를 거절하고 [range] 밖 값을 거절한다. null은 통과한다. */
    fun number(
        value: Double?,
        field: String,
        range: ClosedFloatingPointRange<Double>? = null,
        min: Double? = null,
        exclusiveMin: Double? = null,
        exclusiveMax: Double? = null,
    ) {
        if (value == null) return
        if (!value.isFinite()) return fail(field, ValidationCodes.NOT_FINITE)
        val inRange =
            (range == null || value in range) &&
                (min == null || value >= min) &&
                (exclusiveMin == null || value > exclusiveMin) &&
                (exclusiveMax == null || value < exclusiveMax)
        check(inRange, field, ValidationCodes.OUT_OF_RANGE)
    }

    fun atLeast(
        value: Long?,
        min: Long,
        field: String,
    ) {
        if (value != null) check(value >= min, field, ValidationCodes.OUT_OF_RANGE)
    }

    fun atLeast(
        value: Int?,
        min: Int,
        field: String,
    ) {
        if (value != null) check(value >= min, field, ValidationCodes.OUT_OF_RANGE)
    }

    fun inRange(
        value: Int?,
        range: IntRange,
        field: String,
    ) {
        if (value != null) check(value in range, field, ValidationCodes.OUT_OF_RANGE)
    }

    fun <T : Comparable<T>> notBefore(
        start: T?,
        end: T?,
        field: String,
    ) {
        if (start != null && end != null) check(end >= start, field, ValidationCodes.ORDER)
    }

    fun <K> unique(
        keys: List<K>,
        field: String,
    ) = check(keys.size == keys.toSet().size, field, ValidationCodes.DUPLICATE)

    /** 하위 값의 검증 결과를 [field] 경로 아래에 붙인다. */
    fun nested(
        field: String,
        result: DomainResult<*>,
    ) {
        if (error != null) return
        val nestedError = result.errorOrNull() ?: return
        error =
            if (nestedError is DomainError.Validation) {
                nestedError.copy(field = path(listOfNotNull(field, nestedError.field).joinToString(".")))
            } else {
                DomainError.Validation(ValidationCodes.INVALID_FORMAT, path(field))
            }
    }

    fun <T> nestedEach(
        field: String,
        items: List<T>,
        validate: (T) -> DomainResult<*>,
    ) {
        items.forEachIndexed { index, item -> nested("$field[$index]", validate(item)) }
    }
}

internal inline fun <T> T.validated(block: Checks.() -> Unit): DomainResult<T> {
    val checks = Checks().apply(block)
    return checks.error?.let { DomainResult.Failure(it) } ?: DomainResult.Success(this)
}
