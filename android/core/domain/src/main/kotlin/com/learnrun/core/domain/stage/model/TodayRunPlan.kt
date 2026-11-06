package com.learnrun.core.domain.stage.model

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import java.time.LocalDate

enum class StageReadiness {
    NEEDS_ONBOARDING,
    NEEDS_FIRST_ASSESSMENT,
    NEEDS_LADDER_SELECTION,
    READY,
}

/**
 * 추천 여부와 무관한 도전 선택 자격. 여정 마지막 단계에서는 가상의 다음 목표를 만들지 않는다.
 * [Available]은 주간 기본 배치의 현재 + 1 도전이다. 더 높은 대상은 [TodayRunPlan.challengeTargets]에 있다.
 */
sealed interface ChallengeAvailability {
    data class Available(
        val targetStage: Int,
        val goal: Goal,
        val paceRange: PaceRange,
    ) : ChallengeAvailability

    /**
     * 여정 마지막 단계를 깨서 다음 목표를 정하기 전이다(FR-039). 도전 대상이 없고 도전 차례도 기록 유지로 안내한다(FR-044).
     * [longBreak]는 마지막 러닝 종료로부터 14일을 넘겼는지이며, 다음 목표 정하기에서 실력 재기를 먼저 안내한다(FR-040).
     */
    data class AwaitingNextGoal(
        val longBreak: Boolean,
    ) : ChallengeAvailability
}

/**
 * 홈의 "○번째 여정 · 늘리기 30분 · 3/17단계" 표시용 여정 요약(stage-interfaces §2, FR-004).
 * [journeyId]·[kind]·[fixedGoal]·[stageCount]는 001 `Journey`, [journeyIndex]·[journeyGoal]·[intermediateGoal]은 같은 여정의 사다리 값이다.
 * [journeyGoal]은 마지막 단계 목표이고 [intermediateGoal]이면 사용자가 고른 중간 목표다.
 */
data class JourneySummary(
    val journeyId: Id,
    val journeyIndex: Int,
    val kind: JourneyKind,
    val fixedGoal: Goal,
    val journeyGoal: Goal,
    val intermediateGoal: Boolean,
    val stageCount: Int,
)

/** RESERVED 재측정 예약 미리보기. 실제 적용은 다음 스테이지 달리기 출발 시점이다. */
data class PendingReplacement(
    val newLadderStartStage: Int,
    val firstGoal: Goal,
    val firstPaceRange: PaceRange,
)

/**
 * 004 stage-interfaces §2의 화면 상태. 사용자가 고른 RunSelection과 005 draft는 저장하지 않는다.
 * READY가 아니면 단계·주간 안내·선택·도전 필드는 null이다.
 * READY의 defaultSelection은 항상 Current이며 selectableStages는 현재 사다리 첫 단계..현재 단계다.
 * [judgementPendingRunIds]가 있어도 달리기 선택은 허용한다(FR-031).
 */
data class TodayRunPlan(
    val version: Long,
    val readiness: StageReadiness,
    val axis: Axis? = null,
    val currentStageNumber: Int? = null,
    val ladderId: Id? = null,
    // 현재 여정. stage-1.x 사다리이거나 저장된 여정이 없으면 null이다.
    val journey: JourneySummary? = null,
    val weekStart: LocalDate? = null,
    val weeklyFrequency: Int? = null,
    val completedRuns: Int? = null,
    val nextSlotIndex: Int? = null,
    val defaultKind: RunSlotKind? = null,
    val defaultSelection: RunSelection? = null,
    val selectableStages: IntRange? = null,
    val challenge: ChallengeAvailability? = null,
    val pendingReplacement: PendingReplacement? = null,
    val reselectionRequired: Boolean = false,
    val judgementPendingRunIds: List<Id> = emptyList(),
    val lowerStageSuggestion: Boolean = false,
    // 현재 단계의 기록 유지 목표·페이스. 기본 회차가 도전이어도 현재 목표를 표시할 수 있다.
    val maintenance: ResolvedRunTarget? = null,
    // 같은 저장 사다리에서 읽은 낮은 단계 유지 목표. 로컬 조회 값이며 선택은 저장하지 않는다.
    val lowerStageTargets: Map<Int, ResolvedRunTarget> = emptyMap(),
    // 고를 수 있는 기록 도전 대상(현재 + 1 ~ 사다리 최고 단계)과 각 대상의 해석 결과(FR-019·FR-020).
    // 목표·페이스는 그 단계의 기록 유지 목표·페이스와 같다. 최고 단계면 비어 있다.
    val challengeTargets: Map<Int, ResolvedRunTarget> = emptyMap(),
)
