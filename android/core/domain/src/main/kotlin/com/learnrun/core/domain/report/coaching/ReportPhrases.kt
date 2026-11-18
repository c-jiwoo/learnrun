package com.learnrun.core.domain.report.coaching

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.PhraseSource
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.port.PhraseRegistry

/**
 * 009 결과 화면의 고칠 점·다음 달리기 추천 문구(research 9절 초안).
 *
 * [com.learnrun.core.domain.coach.CoachPhraseSources]가 `checkCoachPhrases` 검사 대상으로 등록한다.
 * 수준 안내 두 문구는 `shared/coach/coach-rules.json`의 `screenPhraseTemplates`와 테스트로 맞춘다.
 * 피로 고칠 점은 008 `ImprovementHint.text`를 그대로 쓰므로 여기에 문구가 없다.
 */
object ReportPhrases : PhraseSource {
    const val FIX_VARIATION = "report.fix.variation"
    const val FIX_FAST = "report.fix.fast"
    const val FIX_SLOW = "report.fix.slow"
    const val FIX_NONE = ImprovementSelector.NONE_PHRASE_KEY
    const val LEVEL_HIGHER = "report.level.higher"
    const val LEVEL_RETRY = "report.level.retry"
    const val RECOMMEND_CHALLENGE = "report.recommend.challenge"
    const val RECOMMEND_MAINTENANCE = "report.recommend.maintenance"

    val SCREEN: Map<String, String> =
        linkedMapOf(
            LEVEL_HIGHER to "오늘 기록이면 {stage}단계도 깰 수 있어요",
            LEVEL_RETRY to "다시 도전해 볼까요?",
            FIX_VARIATION to "페이스를 고르게 가요",
            FIX_FAST to "처음엔 조금 천천히 가요",
            FIX_SLOW to "목표 페이스에 조금 더 머물러 봐요",
            FIX_NONE to "지금처럼 달려요",
            RECOMMEND_CHALLENGE to "다음 러닝에서 기록 도전해 볼까요?",
            RECOMMEND_MAINTENANCE to "다음 러닝도 기록 유지로 가요",
        )

    fun text(phraseKey: String): String = SCREEN.getValue(phraseKey)

    fun levelText(guidance: com.learnrun.core.domain.model.run.LevelGuidance): String =
        when (guidance.kind) {
            com.learnrun.core.domain.model.run.LevelGuidanceKind.CAN_CLEAR_HIGHER -> {
                text(
                    LEVEL_HIGHER,
                ).replace("{stage}", requireNotNull(guidance.stageNumber).toString())
            }

            com.learnrun.core.domain.model.run.LevelGuidanceKind.TRY_AGAIN -> {
                text(LEVEL_RETRY)
            }
        }

    /** 고칠 점 종류의 문구 키. `FATIGUE`는 008 문구를 그대로 쓰므로 null이다. */
    fun improvementKey(kind: ImprovementKind): String? =
        when (kind) {
            ImprovementKind.FATIGUE -> null
            ImprovementKind.VARIATION -> FIX_VARIATION
            ImprovementKind.FAST -> FIX_FAST
            ImprovementKind.SLOW -> FIX_SLOW
            ImprovementKind.NONE -> FIX_NONE
        }

    /** 추천 종류의 문구 키. 측정(`NONE`)은 추천 대신 003 결과를 보여 주므로 null이다(FR-020). */
    fun recommendationKey(kind: RecommendationKind): String? =
        when (kind) {
            RecommendationKind.CHALLENGE -> RECOMMEND_CHALLENGE
            RecommendationKind.MAINTENANCE -> RECOMMEND_MAINTENANCE
            RecommendationKind.NONE -> null
        }

    override fun registerTo(registry: PhraseRegistry) {
        SCREEN.forEach { (key, text) -> registry.register(key, text, CoachChannel.SCREEN) }
    }
}
