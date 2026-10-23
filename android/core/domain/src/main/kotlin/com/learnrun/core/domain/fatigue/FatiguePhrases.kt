package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.PhraseSource
import com.learnrun.core.domain.port.PhraseRegistry

/**
 * 008 코치 음성 문구(FR-018~FR-023). `CoachPhraseSources.ALL`에 등록해 `checkCoachPhrases`가 001 코치 규칙으로 검사한다.
 * `shared/coach/coach-rules.json`은 규칙 원본이라 문구를 넣지 않는다. 원인·질환·의료 판단을 말하지 않는다.
 */
object FatiguePhrases : PhraseSource {
    const val CADENCE = "fatigue.cadence"
    const val UNSTABLE = "fatigue.unstable"
    const val OVERLOAD = "fatigue.overload"
    const val WALK = "fatigue.walk"
    const val STOP = "fatigue.stop"

    val VOICE: Map<String, String> =
        linkedMapOf(
            CADENCE to "발걸음이 느려졌어요, 박자에 맞춰요",
            UNSTABLE to "호흡을 고르고 가요",
            OVERLOAD to "심박이 올라가요, 조금만 늦춰요",
            WALK to "1분 걸어도 괜찮아요",
            STOP to "멈추고 쉬어요",
        )

    override fun registerTo(registry: PhraseRegistry) {
        VOICE.forEach { (key, text) -> registry.register(key, text, CoachChannel.VOICE) }
    }
}
