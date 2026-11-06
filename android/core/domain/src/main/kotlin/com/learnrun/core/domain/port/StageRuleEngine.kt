package com.learnrun.core.domain.port

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.JourneyEnding
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.PendingReplacement
import com.learnrun.core.domain.stage.model.ReplacementFailure
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageRuleCursor
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.domain.stage.model.WeeklyRunGuide

/** 004 스테이지 규칙 port. 순수 함수이며 저장은 [StageRepository]가 한다. 004 구현 전에는 core/fixtures의 fake를 쓴다. */
interface StageRuleEngine {
    fun prepare(
        state: StageState?,
        reservations: List<LadderReservation>,
        clock: Clock,
    ): StartDecision

    /** 주간 저장값을 함께 받은 평가. 기존 구현은 세 인자 호출을 그대로 사용한다. */
    fun prepare(
        state: StageState?,
        reservations: List<LadderReservation>,
        clock: Clock,
        weekly: WeeklyPreparationContext,
    ): StartDecision = prepare(state, reservations, clock)

    fun applyJudgement(
        state: StageState,
        run: RunRecord,
    ): StageDecision

    /** 저장된 사다리·소속 주 안내와 판정 시각을 받은 평가. 기존 구현의 호출 계약을 유지한다. */
    fun applyJudgement(
        state: StageState,
        run: RunRecord,
        context: JudgementContext,
    ): StageDecision = applyJudgement(state, run)

    /**
     * 첫 측정 사다리 선택용. [journeyGoal]은 003 측정 결과 화면에서 고른 첫 여정 목표(null이면 004 기본값),
     * [longestContinuous]는 처음 달려요 측정의 가장 긴 연속 구간이다. 범위 검사는 004가 한다(1.6.0).
     */
    fun createInitialLadder(
        reservation: LadderReservation,
        choice: LadderChoice,
        weeklyFrequency: Int,
        clock: Clock,
        journeyGoal: Goal? = null,
        longestContinuous: ContinuousSegment? = null,
    ): InitialLadder
}

/** 출발 전 월요일 평가·예약 적용 결과. 004가 필드를 더한다. */
data class StartDecision(
    val stageState: StageState?,
    val reservations: List<LadderReservation>,
    val replacement: LadderReplacementHistory?,
    // 저장할 변경분만 반환한다. null이면 해당 표를 쓰지 않는다.
    val weeklyGuide: WeeklyRunGuide? = null,
    val cursor: StageRuleCursor? = null,
    // 아래 값은 저장할 변경분이다. null·빈 목록이면 해당 표를 쓰지 않는다.
    val newLadder: StageLadder? = null,
    val effectiveProfile: UserProfile? = null,
    val appliedGoalChanges: List<GoalChangeReservation> = emptyList(),
    // 새 여정과 1:1인 001 Journey와 그때 끝낼 직전 Journey. 저장소가 newLadder·이력·StageState와 한 트랜잭션에 저장한다.
    val newJourney: Journey? = null,
    val endedJourney: JourneyEnding? = null,
    // 미리보기·재선택 안내는 조회 결과이며 적용 예약이나 교체 이력이 아니다.
    val pendingReplacement: PendingReplacement? = null,
    val reselectionRequired: Boolean = false,
    // 실패하면 원래 상태·예약을 반환하고 설정·교체·주간 변경분은 모두 비운다.
    val replacementFailure: ReplacementFailure? = null,
)

/** 판정 결과. stageState가 null이면 상태를 바꾸지 않는다. 004가 필드를 더한다. */
data class StageDecision(
    val judgement: Judgement,
    val stageState: StageState?,
    val weeklyGuide: WeeklyRunGuide? = null,
)

/** 첫 사다리와 적용 주 안내. 저장소가 첫 단계 상태·예약과 함께 저장한다. */
data class InitialLadder(
    val ladderId: Id,
    val firstStageNumber: Int,
    val firstStageGoal: Goal,
    // 최고 단계면 null.
    val challengeGoal: Goal?,
    val targetPace: PaceRange,
    val ladder: StageLadder,
    val firstGuide: WeeklyRunGuide,
    // 1.6.0 첫 여정. 004가 여정 규칙(004 T108)을 붙이기 전 엔진은 null을 돌려주고, 그때는 여정 없이 저장한다.
    val journey: Journey? = null,
)
