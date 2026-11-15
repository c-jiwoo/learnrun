package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.LadderRecommendation
import com.learnrun.core.domain.assessment.model.MeasurementComputation
import com.learnrun.core.domain.assessment.model.ReassessmentOutcome
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.StageState
import kotlinx.coroutines.flow.Flow

/**
 * 003 측정 결과·첫 여정 추천 저장 port(contracts/android-interfaces.md). 001 StageRepository·RunRepository 위에서 저장한다.
 * 첫 측정 [start]는 StageState·여정 생성까지 한 Room 트랜잭션이다.
 */
interface AssessmentRepository {
    /** 아직 끝나지 않은 측정 뒷일. 없으면 null. 앱을 다시 열었을 때 이어 갈 화면을 여기서 정한다(research R11). */
    fun observePending(): Flow<PendingAssessment?>

    /** 결과 화면용 측정값. 저장된 결과가 있으면 그 값을, 없으면 run으로 다시 계산한 값을 준다. */
    suspend fun evaluate(runId: RunId): DomainResult<AssessmentOutcome>

    /** 무효 측정을 체감 강도 없이 저장한다. 추천 기록은 만들거나 바꾸지 않는다. */
    suspend fun saveInvalid(runId: RunId): DomainResult<MeasurementResult>

    /**
     * 유효 측정을 체감 강도와 함께 저장한다. 첫 측정은 AWAITING_SELECTION 추천 기록을 만들고 이전 대기 제안은 취소한다.
     * 재측정 수준이 지금 여정 1단계 이상이면 추천 기록 없이 측정 결과만 저장하고 null을 돌려준다(FR-019).
     */
    suspend fun saveValid(
        runId: RunId,
        perceivedExertion: Int,
    ): DomainResult<LadderReservation?>

    /** 첫 여정·새 여정 화면 값. 추천 기록이 없거나 다른 계정 것이면 null. */
    fun observeProposal(reservationId: Id): Flow<LadderProposal?>

    /**
     * 첫 여정 "시작"·재측정 "새 여정 시작". [journeyGoal]은 첫 여정 화면에서 고른 중간 목표다(FR-024). 고를 일이 없으면 null.
     * 답하기 전 목표가 바뀌어 제안이 오래됐으면 Conflict다.
     */
    suspend fun start(
        reservationId: Id,
        journeyGoal: Goal? = null,
    ): DomainResult<Unit>

    /** 재측정 "지금 여정 계속". 추천 기록을 CANCELLED로 닫고 스테이지는 그대로 둔다. */
    suspend fun dismiss(reservationId: Id): DomainResult<Unit>

    /** 재측정 결과(FR-019). 체감 강도를 저장하기 전이거나 첫 측정이면 null. */
    fun observeReassessmentOutcome(runId: RunId): Flow<ReassessmentOutcome?>

    /** 무효를 포함한 모든 측정 결과. 측정 시각 내림차순. */
    fun observeHistory(): Flow<List<MeasurementResult>>
}

/** 측정 뒤 이어서 할 일. */
sealed interface PendingAssessment {
    /** 끝난 측정 run에 결과가 아직 없다. 유효면 체감 강도부터, 무효면 무효 안내부터 보여 준다. */
    data class AwaitingResult(
        val runId: RunId,
    ) : PendingAssessment

    /** 체감 강도까지 저장했고 첫 여정·새 여정을 아직 시작하지 않았다. */
    data class AwaitingSelection(
        val reservation: LadderReservation,
    ) : PendingAssessment
}

/**
 * 결과 화면 값. [saved]가 있으면 [computation]은 그 저장값에서 온다.
 * [earnsXp]는 이 측정에 측정 XP가 들어가는지다. 측정 XP는 하루 1회라(S15P31E104-580) 같은 날 다른 측정이 이미 받았으면 false다.
 */
data class AssessmentOutcome(
    val runId: RunId,
    val type: MeasurementType,
    val computation: MeasurementComputation,
    val saved: MeasurementResult?,
    val earnsXp: Boolean = true,
)

/**
 * 첫 여정·새 여정 화면 값. [recommendation]은 추천 기록으로 004 여정을 다시 풀어 중간 목표 후보까지 채운 값이다.
 * 예전 규칙으로 만든 추천 기록이라 풀 수 없으면 null이다. [currentStage]는 재측정일 때 지금 스테이지다.
 */
data class LadderProposal(
    val reservation: LadderReservation,
    val measurement: MeasurementResult,
    val recommendation: LadderRecommendation?,
    val currentStage: StageState?,
)
