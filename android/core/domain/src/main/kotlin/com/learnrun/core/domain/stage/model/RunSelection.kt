package com.learnrun.core.domain.stage.model

/** 이번 달리기에만 적용할 단계 의도. 실제 선택 범위는 SelectionPolicy가 현재 사다리로 판단한다. */
sealed interface StageSelection {
    data object Current : StageSelection

    /** 현재 사다리 첫 단계 이상, 현재 단계 미만의 번호(FR-028). */
    data class Lower(
        val stageNumber: Int,
    ) : StageSelection
}

/**
 * 목표 수치 대신 선택 의도만 전달한다(004 data-model §4).
 * 매번 Current로 시작하며, CHALLENGE 전환 시 Current 정규화는 SelectionPolicy가 맡는다.
 * 인터벌 구성은 포함하지 않는다. CHALLENGE로 전환한 뒤 앞선 인터벌 구성을 이어 쓰지 않는다.
 *
 * [challengeTargetStage]는 홈에서 고른 기록 도전 대상 번호다(FR-019·FR-020, 2026-11-05).
 * null이면 주간 기본 배치와 같은 현재 + 1을 뜻한다. 현재보다 높고 사다리 최고 단계 이하여야 하며
 * 범위 검사는 SelectionPolicy가 맡는다. CHALLENGE가 아닌 선택에서는 읽지 않는다.
 */
data class RunSelection(
    val kind: RunSlotKind,
    val stage: StageSelection = StageSelection.Current,
    val challengeTargetStage: Int? = null,
) {
    companion object {
        /** 홈에서 고른 [targetStage]에 기록 도전한다. 낮은 단계 의도는 함께 두지 않는다. */
        fun challenge(targetStage: Int? = null): RunSelection = RunSelection(RunSlotKind.CHALLENGE, StageSelection.Current, targetStage)
    }
}

/** 007에 넘길 인터벌 안내 종류. NEW 사용자는 WALK_RUN이며 구간 구성은 007이 맡는다. */
enum class IntervalStyle {
    STANDARD,
    WALK_RUN,
}
