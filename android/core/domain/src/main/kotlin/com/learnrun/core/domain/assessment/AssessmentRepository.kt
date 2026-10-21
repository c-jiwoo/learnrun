package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.MeasurementComputation
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.StageState
import kotlinx.coroutines.flow.Flow

/**
 * 003 측정 결과·사다리 추천 저장 port(contracts/android-interfaces.md). 001 StageRepository·RunRepository 위에서 저장한다.
 * 첫 측정 [choose]는 StageState 생성까지 한 Room 트랜잭션이다.
 */
interface AssessmentRepository {
    /** 아직 끝나지 않은 측정 뒷일. 없으면 null. 앱을 다시 열었을 때 이어 갈 화면을 여기서 정한다(research R11). */
    fun observePending(): Flow<PendingAssessment?>

    /** 결과 화면용 측정값. 저장된 결과가 있으면 그 값을, 없으면 run으로 다시 계산한 값을 준다. */
    suspend fun evaluate(runId: RunId): DomainResult<AssessmentOutcome>

    /** 무효 측정을 체감 강도 없이 저장한다. 예약은 만들거나 바꾸지 않는다. */
    suspend fun saveInvalid(runId: RunId): DomainResult<MeasurementResult>

    /** 유효 측정을 체감 강도와 함께 저장하고 AWAITING_SELECTION 예약을 만든다. 이전 대기 예약은 취소한다. */
    suspend fun saveValid(
        runId: RunId,
        perceivedExertion: Int,
    ): DomainResult<LadderReservation>

    /** 제안 화면 값. 예약이 없거나 다른 계정 것이면 null. */
    fun observeProposal(reservationId: Id): Flow<LadderProposal?>

    /** 첫 측정은 바로 APPLIED와 첫 StageState, 재측정은 RESERVED(KEEP은 KEPT)로 바꾼다. */
    suspend fun choose(
        reservationId: Id,
        choice: LadderChoice,
    ): DomainResult<Unit>

    /** 취소된 예약의 측정값과 지금 적용 중인 축·목표로 새 AWAITING_SELECTION 예약을 만든다(FR-020, US3 AS8). */
    suspend fun repropose(cancelledReservationId: Id): DomainResult<LadderReservation>

    /** 무효를 포함한 모든 측정 결과. 측정 시각 내림차순. */
    fun observeHistory(): Flow<List<MeasurementResult>>
}

/** 측정 뒤 이어서 할 일. */
sealed interface PendingAssessment {
    /** 끝난 측정 run에 결과가 아직 없다. 유효면 체감 강도부터, 무효면 무효 안내부터 보여 준다. */
    data class AwaitingResult(
        val runId: RunId,
    ) : PendingAssessment

    /** 체감 강도까지 저장했고 시작 강도·교체를 아직 고르지 않았다. */
    data class AwaitingSelection(
        val reservation: LadderReservation,
    ) : PendingAssessment
}

/** 결과 화면 값. [saved]가 있으면 [computation]은 그 저장값에서 온다. */
data class AssessmentOutcome(
    val runId: RunId,
    val type: MeasurementType,
    val computation: MeasurementComputation,
    val saved: MeasurementResult?,
)

/** 제안 화면 값. [currentStage]는 재측정일 때 지금 스테이지다. */
data class LadderProposal(
    val reservation: LadderReservation,
    val measurement: MeasurementResult,
    val easierGoal: Goal,
    val currentStage: StageState?,
)
