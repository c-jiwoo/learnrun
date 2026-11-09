package com.learnrun.core.domain.port

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.stage.ContinuousSegment
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.StageState
import kotlinx.coroutines.flow.Flow

/** 스테이지 저장 port. 규칙 계산은 [StageRuleEngine](004)에 맡긴다. */
interface StageRepository {
    /** 첫 유효 측정 전에는 null. */
    fun observe(): Flow<StageState?>

    fun observeReservations(): Flow<List<LadderReservation>>

    suspend fun saveAssessment(result: MeasurementResult): DomainResult<Unit>

    /**
     * 1.6.0. 첫 측정의 "시작"이면 예약 APPLIED·여정·첫 StageState·첫 주 guide·outbox를 한 트랜잭션에 저장하고 상태를 돌려준다.
     * choice는 DEFAULT만 받는다. EASIER·KEEP과 재측정 예약(NEXT_STAGE_RUN)은 Validation이다.
     * [journeyGoal]·[longestContinuous]는 004 createInitialLadder로 그대로 넘기고 범위 검사는 004가 한다.
     */
    suspend fun selectLadder(
        reservationId: Id,
        choice: LadderChoice,
        journeyGoal: Goal? = null,
        longestContinuous: ContinuousSegment? = null,
    ): DomainResult<StageState?>

    /** 예약 적용·이력 생성·snapshot 저장을 한 로컬 트랜잭션으로 처리한다. */
    suspend fun prepareStart(request: StartRequest): DomainResult<RunStartSnapshot>

    /** runId 기준으로 한 번만 저장한다. 이미 최종 상태면 아무것도 하지 않는다. */
    suspend fun finalizeJudgement(
        runId: RunId,
        result: StageDecision,
    ): DomainResult<Unit>
}
