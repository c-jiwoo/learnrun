package com.learnrun.core.designsystem.format

/**
 * [word] 뒤에 붙일 주제 조사("은"/"는"). 한글은 마지막 글자 받침으로 고른다("40분은", "30초는").
 * 숫자는 읽는 소리(0·1·3·6·7·8은 받침이 있다)로, 영문 단위(km 등)는 "킬로미터"처럼 받침 없이 읽어 "는"을 쓴다.
 */
fun topicParticle(word: String): String = if (hasBatchim(word)) "은" else "는"

/** [word] 뒤에 붙일 주격 조사("이"/"가"). 받침은 [topicParticle]과 같이 고른다("4.38km가", "10분이"). */
fun subjectParticle(word: String): String = if (hasBatchim(word)) "이" else "가"

/** [word] 뒤에 붙일 서술 어미("이에요"/"예요"). 받침은 [topicParticle]과 같이 고른다("숲이에요", "바다예요"). */
fun copulaEnding(word: String): String = if (hasBatchim(word)) "이에요" else "예요"

// 한글은 마지막 글자 받침, 숫자는 읽는 소리로 본다. 영문 단위(km·m)는 "킬로미터"·"미터"처럼 받침 없이 읽는다.
private fun hasBatchim(word: String): Boolean {
    val last = word.trimEnd().lastOrNull() ?: return false
    return when {
        last in HANGUL_FIRST..HANGUL_LAST -> (last - HANGUL_FIRST) % JONGSEONG_COUNT != 0
        last.isDigit() -> last in DIGITS_WITH_BATCHIM
        else -> false
    }
}

/**
 * [word] 뒤에 붙일 방향 조사("으로"/"로"). 받침이 없거나 ㄹ 받침이면 "로"다("28분으로", "30초로", "2km로").
 * 숫자는 읽는 소리로 고르고(0·3·6은 "으로", 1·7·8은 ㄹ 받침이라 "로"), 영문 단위는 받침 없이 읽어 "로"를 쓴다.
 */
fun directionParticle(word: String): String {
    val last = word.trimEnd().lastOrNull() ?: return "로"
    val euro =
        when {
            last in HANGUL_FIRST..HANGUL_LAST -> (last - HANGUL_FIRST) % JONGSEONG_COUNT !in setOf(0, RIEUL_JONGSEONG)
            last.isDigit() -> last in DIGITS_WITH_NON_RIEUL_BATCHIM
            else -> false
        }
    return if (euro) "으로" else "로"
}

private const val HANGUL_FIRST = '가'
private const val HANGUL_LAST = '힣'
private const val JONGSEONG_COUNT = 28
private const val RIEUL_JONGSEONG = 8
private const val DIGITS_WITH_BATCHIM = "013678"
private const val DIGITS_WITH_NON_RIEUL_BATCHIM = "036"
