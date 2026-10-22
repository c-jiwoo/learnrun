package com.learnrun.core.domain.report.coaching

import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.Tracking

/**
 * 008이 넘기는 고칠 점 1순위 입력(008 contracts/fatigue-section.md `ImprovementHint`, `kind = FATIGUE` 고정).
 * 008 코드(`core/domain/fatigue/report/FatigueSectionModel.kt`, 008 T057)가 아직 없어서 계약 모양대로 009 쪽에 둔다.
 * 008이 들어오면 008 타입으로 바꾸고 [ImprovementHintProvider] 구현을 `FatigueSectionMapper.map(...).improvementHint`로 연결한다.
 *
 * [text]는 "15분부터 케이던스가 떨어졌어요"처럼 괄호 숫자 없는 문구이고, [numbers]는 그 기록의 `evidence` 값이다(FR-018).
 */
data class ImprovementHint(
    val startedMinute: Int,
    val primaryCause: String,
    val text: String,
    val numbers: Map<String, Double>,
)

/**
 * 종료 처리에서 008 고칠 점 힌트를 읽는 port. 저장된 `fatigueSignals`와 피로 판정 요약만 보고 다시 판정하지 않는다.
 * 008 구현이 없는 동안은 [None]이라 피로 고칠 점이 나오지 않는다.
 */
fun interface ImprovementHintProvider {
    fun hintFor(
        tracking: Tracking,
        evaluation: FatigueEvaluation?,
    ): ImprovementHint?

    companion object {
        val None = ImprovementHintProvider { _, _ -> null }
    }
}
