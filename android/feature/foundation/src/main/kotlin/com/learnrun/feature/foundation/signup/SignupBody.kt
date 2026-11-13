package com.learnrun.feature.foundation.signup

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Sex
import java.math.BigDecimal
import java.math.RoundingMode

/** 생년월일 단계에서 같이 받는 신체 정보(FR-005a). 모두 선택이고, 개인화 스테이지 설계에 쓴다. */
data class SignupBody(
    val weightKg: Double? = null,
    val heightCm: Double? = null,
    val sex: Sex? = null,
) {
    val isEmpty: Boolean get() = weightKg == null && heightCm == null && sex == null
}

/**
 * 가입을 마친 뒤 신체 정보를 저장한다. 체중은 011 체중 기록(진입 지점 ONBOARDING)으로, 신장·성별은 프로필로 보낸다.
 * 앱 모듈이 구현한다. feature는 저장소를 직접 보지 않는다.
 */
fun interface SignupBodyWriter {
    suspend fun save(body: SignupBody): DomainResult<Unit>
}

enum class BodyError {
    WEIGHT,
    HEIGHT,
}

// 체중은 011 체중 기록 규칙, 신장은 프로필 규칙과 같은 범위다(초안 값). 둘 다 0.1 단위다.
internal val WEIGHT_RANGE_KG = BigDecimal("30.0")..BigDecimal("200.0")
internal val HEIGHT_RANGE_CM = BigDecimal("100.0")..BigDecimal("250.0")
private const val BODY_SCALE = 1

/** 소수점 한 자리까지 받는다. 숫자와 점 하나만 남기고 정수 세 자리·소수 한 자리로 자른다. */
internal fun bodyNumberText(text: String): String {
    val kept = text.filter { it.isDigit() || it == '.' }
    val dot = kept.indexOf('.')
    if (dot < 0) return kept.take(MAX_INT_DIGITS)
    return kept.substring(0, dot).take(MAX_INT_DIGITS) + "." + kept.substring(dot + 1).replace(".", "").take(BODY_SCALE)
}

private const val MAX_INT_DIGITS = 3

/** 휠에서 고른 값을 칸에 넣을 글자로. 0.1 단위라 소수 한 자리로 쓴다(65.0, 172.5). */
internal fun formatBodyNumber(value: Double): String = BigDecimal.valueOf(value).setScale(BODY_SCALE, RoundingMode.HALF_UP).toPlainString()

/** 빈 칸은 null(비워 둠), 범위 밖이거나 숫자가 아니면 [BodyNumber.Invalid]다. */
internal fun parseBodyNumber(
    text: String,
    range: ClosedRange<BigDecimal>,
): BodyNumber {
    if (text.isBlank()) return BodyNumber.Blank
    val value = text.toBigDecimalOrNull() ?: return BodyNumber.Invalid
    if (value !in range || value.stripTrailingZeros().scale() > BODY_SCALE) return BodyNumber.Invalid
    return BodyNumber.Value(value.toDouble())
}

internal sealed interface BodyNumber {
    data object Blank : BodyNumber

    data object Invalid : BodyNumber

    data class Value(
        val value: Double,
    ) : BodyNumber
}
