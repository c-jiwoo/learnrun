package com.learnrun.core.domain.interval

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.PhraseSource
import com.learnrun.core.domain.port.PhraseRegistry

/**
 * 인터벌 음성 문구(research 10절). 006 TTS가 phrase key로 찾아 재생하고 checkCoachPhrases가 코치 규칙으로 검사한다.
 * `_run`·`_walk` 키는 걷기·달리기 인터벌(WALK_RUN)용이다. 원인·질환은 말하지 않는다(FR-028).
 */
object IntervalPhrases : PhraseSource {
    const val WARMUP = "interval.warmup"
    const val PRE_FAST = "interval.pre_fast"
    const val PRE_RUN = "interval.pre_run"
    const val PRE_RECOVERY = "interval.pre_recovery"
    const val PRE_WALK = "interval.pre_walk"
    const val PRE_COOLDOWN = "interval.pre_cooldown"
    const val FAST = "interval.fast"
    const val RUN = "interval.run"
    const val RECOVERY = "interval.recovery"
    const val WALK = "interval.walk"
    const val COOLDOWN = "interval.cooldown"
    const val DONE = "interval.done"
    const val ADJUST_EASIER = "interval.adjust_easier"
    const val SWITCH_RECOVERY = "interval.switch_recovery"
    const val SUGGEST_FINISH = "interval.suggest_finish"

    // research 표의 "빠르게, 1분"·"달리기, 1분"·"걷기, 2분"은 해요체 규칙에 걸려 해요체로 바꿨다.
    val VOICE: Map<String, String> =
        linkedMapOf(
            WARMUP to "워밍업 5분, 편하게 가요",
            PRE_FAST to "10초 뒤 빠르게 달려요",
            PRE_RUN to "10초 뒤 달려요",
            PRE_RECOVERY to "10초 뒤 천천히 가요",
            PRE_WALK to "10초 뒤 걸어요",
            PRE_COOLDOWN to "10초 뒤 쿨다운이에요",
            FAST to "빠르게 1분 달려요",
            RUN to "1분 달려요",
            // 한 발화 한 문장(spec US2-3).
            RECOVERY to "천천히 2분, 걸어도 괜찮아요",
            WALK to "2분 걸어요",
            COOLDOWN to "쿨다운 3분, 편하게 가요",
            DONE to "인터벌을 마쳤어요",
            ADJUST_EASIER to "다음 빠른 구간은 조금 편하게 가요",
            SWITCH_RECOVERY to "회복 구간으로 바꿀게요, 천천히 가요",
            SUGGEST_FINISH to "오늘은 여기까지 해도 괜찮아요",
        )

    fun text(phraseKey: String): String = VOICE.getValue(phraseKey)

    override fun registerTo(registry: PhraseRegistry) {
        VOICE.forEach { (key, text) -> registry.register(key, text, CoachChannel.VOICE) }
    }
}
