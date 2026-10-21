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
 */
data class RunSelection(
    val kind: RunSlotKind,
    val stage: StageSelection = StageSelection.Current,
)

/** 007에 넘길 인터벌 안내 종류. NEW 사용자는 WALK_RUN이며 구간 구성은 007이 맡는다. */
enum class IntervalStyle {
    STANDARD,
    WALK_RUN,
}
