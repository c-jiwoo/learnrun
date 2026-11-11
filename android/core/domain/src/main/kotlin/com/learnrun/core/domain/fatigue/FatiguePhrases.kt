package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.PhraseSource
import com.learnrun.core.domain.port.PhraseRegistry

/**
 * 008 코치 음성 문구(FR-018~FR-023). `CoachPhraseSources.ALL`에 등록해 `checkCoachPhrases`가 001 코치 규칙으로 검사한다.
 * 멈춤 안내는 `shared/coach/coach-rules.json`의 `safeStopPhrase`와 맞춘다. 원인·질환·의료 판단을 말하지 않는다.
 */
object FatiguePhrases : PhraseSource {
    const val CADENCE = "fatigue.cadence"
    const val UNSTABLE = "fatigue.unstable"
    const val OVERLOAD = "fatigue.overload"
    const val WALK = "fatigue.walk"
    const val STOP = "fatigue.stop"

    val VOICE: Map<String, String> =
        linkedMapOf(
            CADENCE to "발걸음이 느려졌어요, 박자에 맞춰 달리세요",
            UNSTABLE to "숨을 고르면서 달리세요",
            OVERLOAD to "심박이 높아졌어요, 속도를 조금 줄이세요",
            WALK to "잠깐 속도를 낮추고, 1분 동안 걸으세요",
            STOP to "잠시 멈추고 쉬세요",
        )

    const val SECTION_CADENCE = "fatigue.section.cadence"
    const val SECTION_PACE = "fatigue.section.pace"
    const val SECTION_UNSTABLE = "fatigue.section.unstable"
    const val SECTION_OVERLOAD = "fatigue.section.overload"
    const val SECTION_GENERIC = "fatigue.section.generic"
    const val HEART_RATE_RAISED = "fatigue.section.hr_raised"
    const val HEART_RATE_STABLE = "fatigue.section.hr_stable"
    const val HEART_RATE_UNKNOWN = "fatigue.section.hr_unknown"
    const val TOO_SHORT = "fatigue.section.too_short"
    const val NO_PACE_DATA = "fatigue.section.no_pace"
    const val NO_SIGNAL = "fatigue.section.no_signal"

    val SCREEN: Map<String, String> =
        linkedMapOf(
            SECTION_CADENCE to "{m}분부터 케이던스가 떨어졌어요(초반 {b} → 후반 {l} SPM)",
            SECTION_PACE to "{m}분부터 페이스가 느려졌어요(초반 {b} → 후반 {l} /km)",
            SECTION_UNSTABLE to "{m}분부터 페이스가 흔들렸어요",
            SECTION_OVERLOAD to "{m}분부터 심박이 올라갔어요",
            SECTION_GENERIC to "{m}분부터 피로 신호가 있었어요",
            HEART_RATE_RAISED to "심박이 올라갔어요",
            HEART_RATE_STABLE to "심박이 안정적이었어요",
            HEART_RATE_UNKNOWN to "심박을 충분히 비교하지 못했어요",
            TOO_SHORT to "판정할 만큼 길지 않았어요",
            NO_PACE_DATA to "페이스 정보가 부족해 판정하지 못했어요",
            NO_SIGNAL to "이번엔 피로 신호가 없었어요",
        )

    fun screen(key: String): String = SCREEN.getValue(key)

    override fun registerTo(registry: PhraseRegistry) {
        VOICE.forEach { (key, text) -> registry.register(key, text, CoachChannel.VOICE) }
        SCREEN.forEach { (key, text) -> registry.register(key, text, CoachChannel.SCREEN) }
    }
}
