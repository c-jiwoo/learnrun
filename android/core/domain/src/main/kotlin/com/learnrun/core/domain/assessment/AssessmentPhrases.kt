package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.PhraseSource
import com.learnrun.core.domain.port.PhraseRegistry

/**
 * 측정 음성 문구와 추천 이유 화면 문구(research R8·R13). 006 TTS가 phrase key로 찾아 재생한다. checkCoachPhrases가 코치 규칙으로 검사한다.
 * 시작 문구는 20자를 넘어 TTS 실측 검사가 필요하다(3초를 넘으면 spec FR-003 문구를 고친다).
 * 화면 문구는 숫자 자리에 `{measured}` 같은 자리표시자를 둔 원형을 등록한다.
 */
object AssessmentPhrases : PhraseSource {
    const val START = "assessment.start"
    const val SEGMENT_RUN = "assessment.segment.run"
    const val SEGMENT_WALK = "assessment.segment.walk"
    const val GOAL_REACHED = "assessment.goal_reached"
    const val SAFETY_LIMIT = "assessment.safety_limit"
    const val STOPPED = "assessment.stopped"
    const val REASON_SUSTAINED = "assessment.reason.sustained"
    const val REASON_RECORD = "assessment.reason.record"
    const val REASON_EASED = "assessment.reason.eased"

    val VOICE: Map<String, String> =
        linkedMapOf(
            START to "편하게 달려요, 숨이 차면 속도를 줄여요",
            SEGMENT_RUN to "이제 1분 달려요",
            SEGMENT_WALK to "이제 1분 걸어요",
            GOAL_REACHED to "목표에 닿아서 측정을 마쳐요",
            SAFETY_LIMIT to "오늘 측정은 여기까지 해요",
            STOPPED to "멈춰서 측정을 마쳐요",
        )

    // 1단계 추천 이유(FR-013). 예: "20분을 쉬지 않고 달렸으니 16분부터 시작해요"
    val SCREEN: Map<String, String> =
        linkedMapOf(
            REASON_SUSTAINED to "{measured}{을/를} 쉬지 않고 달렸으니 {goal}부터 시작해요",
            REASON_RECORD to "편한 페이스로 {distance}{을/를} 달리면 {expected}쯤 걸려서 {goal}부터 시작해요",
            REASON_EASED to "힘들었다고 해서 한 칸 쉽게 잡았어요",
        )

    fun text(phraseKey: String): String = VOICE[phraseKey] ?: SCREEN.getValue(phraseKey)

    override fun registerTo(registry: PhraseRegistry) {
        VOICE.forEach { (key, text) -> registry.register(key, text, CoachChannel.VOICE) }
        SCREEN.forEach { (key, text) -> registry.register(key, text, CoachChannel.SCREEN) }
    }
}
