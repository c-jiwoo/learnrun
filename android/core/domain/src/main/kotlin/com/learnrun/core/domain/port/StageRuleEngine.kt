package com.learnrun.core.domain.port

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.StageState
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

    /** 첫 측정 사다리 선택용. */
    fun createInitialLadder(
        reservation: LadderReservation,
        choice: LadderChoice,
        weeklyFrequency: Int,
        clock: Clock,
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
)
