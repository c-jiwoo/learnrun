package com.learnrun.core.domain.report.coaching

import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.Tracking
import java.time.Instant

/** 008 결과 섹션과 고칠 점에서 같은 모델을 쓴다. */
typealias ImprovementHint = com.learnrun.core.domain.fatigue.report.ImprovementHint

/**
 * 종료 처리에서 008 고칠 점 힌트를 읽는 port. 저장된 `fatigueSignals`와 피로 판정 요약만 보고 다시 판정하지 않는다. startedAt은 기록의 실제 시작 시각이며 경과 시간으로 역산하지 않는다.
 * 008 구현이 없는 동안은 [None]이라 피로 고칠 점이 나오지 않는다.
 */
fun interface ImprovementHintProvider {
    fun hintFor(
        tracking: Tracking,
        evaluation: FatigueEvaluation?,
        startedAt: Instant,
    ): ImprovementHint?

    companion object {
        val None = ImprovementHintProvider { _, _, _ -> null }
    }
}
