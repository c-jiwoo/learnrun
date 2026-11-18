package com.learnrun.core.domain.input

import java.text.Normalizer

/**
 * 입력 칸 필터. 바뀌기 전 값 [old]와 키보드가 넘긴 새 값 [new]를 받아 칸에 넣을 값을 돌려준다.
 * null이면 이번 입력을 버리고 [old]를 그대로 둔다. `LearnRunTextField(inputFilter = ...)`에 그대로 넘긴다.
 */
typealias TextInputFilter = (old: String, new: String) -> String?

/**
 * 칸별 입력 규칙(019 data-model "입력 필터", research R1). 입력하는 순간 범위·글자를 막는다.
 * 저장 때 검사(닉네임 2자 이상·홑자모 금지·중복 등)는 여기서 하지 않고 각 도메인 모델이 한다.
 *
 * 숫자 칸은 붙여넣기에서 숫자가 아닌 글자를 걸러 낸 뒤 범위를 보고, 범위를 넘으면 입력 전체를 버린다.
 * 글자 칸(닉네임·친구 코드)은 허용 글자만 남기고 최대 길이에서 자른다.
 */
object InputFilters {
    const val NICKNAME_MAX_LENGTH = 12
    const val FRIEND_CODE_LENGTH = 8

    /**
     * 닉네임: 가-힣, A-Za-z, 0-9만 12자까지. 한글을 치는 동안 IME가 넘기는 호환 자모(ㄱ-ㅎ, ㅏ-ㅣ)도 통과시킨다.
     * 홑자모로 끝난 값은 저장 검증에서 막는다. 12자를 넘는 입력은 버리고, 붙여넣기는 허용 글자만 남겨 12자에서 자른다.
     */
    val nickname: TextInputFilter = { old, new ->
        val kept = Normalizer.normalize(new, Normalizer.Form.NFC).filter(::isNicknameChar)
        when {
            kept.codePointCount(0, kept.length) <= NICKNAME_MAX_LENGTH -> kept

            // 한 글자씩 치다가 13번째 글자가 들어온 경우. 앞 글자를 자르지 않고 이번 입력만 버린다.
            new.length - old.length == 1 && old.codePointCount(0, old.length) >= NICKNAME_MAX_LENGTH -> null

            else -> kept.takeCodePoints(NICKNAME_MAX_LENGTH)
        }
    }

    /** 친구 코드: 영문 대문자와 숫자 [FRIEND_CODE_LENGTH]자. 소문자는 대문자로 바꾸고 그 밖의 글자는 지운다. */
    val friendCode: TextInputFilter = upperCode(FRIEND_CODE_LENGTH)

    /**
     * 알림 시각 직접 입력의 시(12시간제). 빈 칸, 한 자리 0~9, 두 자리 01~12만 받는다. "13", "00"은 들어가지 않는다.
     * 두 자리가 찬 칸에 숫자 하나를 더 치면 버리지 않고 새로 친 숫자 하나로 바꾼다("12"에 5 → "5"). 시트가 직접 입력 탭을 열 때
     * 지금 값을 미리 채우므로, 지우지 않고 바로 고쳐 칠 수 있게 한다.
     */
    val hour12: TextInputFilter = twoDigitField(1..12)

    /** 알림 시각 직접 입력의 분. 빈 칸, 한 자리 0~9, 두 자리 00~59만 받는다. "6" 다음 "61"은 들어가지 않는다. 두 자리가 찬 칸은 [hour12]처럼 바꿔 친다. */
    val minute: TextInputFilter = twoDigitField(0..59)

    /** 숫자만 [maxDigits]자리까지. 자리를 넘으면 입력을 버린다. */
    fun digits(maxDigits: Int): TextInputFilter {
        require(maxDigits > 0) { "maxDigits는 1 이상이어야 한다: $maxDigits" }
        return { _, new -> new.filter(::isDigitChar).takeIf { it.length <= maxDigits } }
    }

    /**
     * 0 이상 [max] 이하 정수. 자리 수는 [max]의 자리 수까지다(시간 목표 240분이면 세 자리, 241은 들어가지 않는다).
     * 아래쪽 범위(10분 이상 등)는 치는 도중에 막을 수 없어 저장 때 검사한다.
     */
    fun intRange(max: Int): TextInputFilter {
        require(max >= 0) { "max는 0 이상이어야 한다: $max" }
        val maxDigits = max.toString().length
        return { _, new ->
            val digits = new.filter(::isDigitChar)
            when {
                digits.isEmpty() -> digits
                digits.length > maxDigits -> null
                digits.toInt() > max -> null
                else -> digits
            }
        }
    }

    /**
     * 0 이상 [max] 이하 소수. 숫자와 점 하나, 소수 [fractionDigits]자리까지 받는다(거리 목표 42.195km면 3자리).
     * 점으로 시작하는 값과 [max]를 넘는 값은 들어가지 않는다. 끝이 점인 값("42.")은 치는 중이라 통과시킨다.
     */
    fun decimalRange(
        max: Double,
        fractionDigits: Int,
    ): TextInputFilter {
        require(max >= 0.0) { "max는 0 이상이어야 한다: $max" }
        require(fractionDigits >= 0) { "fractionDigits는 0 이상이어야 한다: $fractionDigits" }
        val maxIntegerDigits = max.toLong().toString().length
        return filter@{ _, new ->
            val kept = new.filter { isDigitChar(it) || it == '.' }
            if (kept.isEmpty()) return@filter kept
            val parts = kept.split('.')
            val integer = parts[0]
            val fraction = parts.getOrNull(1)
            when {
                parts.size > 2 -> null
                integer.isEmpty() -> null
                integer.length > maxIntegerDigits -> null
                fraction != null && (fractionDigits == 0 || fraction.length > fractionDigits) -> null
                kept.trimEnd('.').toDouble() > max -> null
                else -> kept
            }
        }
    }

    /** 영문 대문자·숫자 코드 [length]자. 소문자는 대문자로 바꾸고, 그 밖의 글자는 지우고, 넘치는 글자는 자른다. */
    fun upperCode(length: Int): TextInputFilter {
        require(length > 0) { "length는 1 이상이어야 한다: $length" }
        return { _, new -> new.uppercase().filter { it in 'A'..'Z' || isDigitChar(it) }.take(length) }
    }

    /** 닉네임 허용 글자. 완성형 한글, 영문, 숫자, 그리고 조합 중에만 보이는 호환 자모. */
    fun isNicknameChar(c: Char): Boolean = c in '가'..'힣' || c in 'A'..'Z' || c in 'a'..'z' || isDigitChar(c) || isCompatibilityJamo(c)

    /** 호환 자모 자음(ㄱ-ㅎ)·모음(ㅏ-ㅣ). 저장 검증에서 이 글자가 남아 있으면 막는다. */
    fun isCompatibilityJamo(c: Char): Boolean = c in 'ㄱ'..'ㅎ' || c in 'ㅏ'..'ㅣ'

    private fun twoDigitField(range: IntRange): TextInputFilter =
        filter@{ old, new ->
            val digits = new.filter(::isDigitChar)
            val oldDigits = old.filter(::isDigitChar)
            when (digits.length) {
                0, 1 -> {
                    digits
                }

                2 -> {
                    digits.takeIf { it.toInt() in range }
                }

                // 두 자리가 찬 칸에 한 글자를 더 쳤으면 그 글자만 남긴다. 붙여넣기처럼 여러 글자가 늘면 버린다.
                3 -> {
                    if (oldDigits.length == 2 &&
                        new.length == old.length + 1
                    ) {
                        insertedChar(old, new)?.takeIf(::isDigitChar)?.toString()
                    } else {
                        null
                    }
                }

                else -> {
                    null
                }
            }
        }

    /** [new]가 [old]에 한 글자를 끼워 넣은 값이면 그 글자. 맨 앞부터 처음 달라지는 자리를 본다. */
    private fun insertedChar(
        old: String,
        new: String,
    ): Char? {
        val at = old.indices.firstOrNull { old[it] != new[it] } ?: old.length
        return new.getOrNull(at)?.takeIf { new.removeRange(at, at + 1) == old }
    }

    private fun isDigitChar(c: Char): Boolean = c in '0'..'9'

    private fun String.takeCodePoints(count: Int): String {
        if (codePointCount(0, length) <= count) return this
        return substring(0, offsetByCodePoints(0, count))
    }
}
