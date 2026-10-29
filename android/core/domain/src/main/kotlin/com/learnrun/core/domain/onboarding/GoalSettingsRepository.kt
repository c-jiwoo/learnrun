package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.StageState
import kotlinx.coroutines.flow.Flow

/** 설정 "목표·주간 빈도"가 보는 값. [pending]은 대기 중인 목표 변경 예약, [lastValidMeasurement]는 RECORD 목표 기록 추천에 쓴다. */
data class GoalSettingsSnapshot(
    val profile: UserProfile,
    val stage: StageState?,
    val pending: List<GoalChangeReservation>,
    val lastValidMeasurement: MeasurementResult?,
)

/**
 * 설정에서 목표·주간 빈도를 바꾸는 저장소(contracts/android-interfaces.md). [GoalChangePlanner]가 만든 계획을
 * 001 `ProfileRepository`의 patch·reserveChange·cancelChange로 한 Room 트랜잭션 안에서 적용한다.
 * WEIGHT로 바꾸며 받은 현재 체중은 같은 트랜잭션에서 011 `addManual(..., GOAL_CHANGE)`로 저장한다(T079).
 */
interface GoalSettingsRepository {
    fun observe(): Flow<GoalSettingsSnapshot>

    /** [currentWeightKg]가 있으면 계획 적용 전에 체중 기록으로 먼저 저장하고, 실패하면 계획도 적용하지 않는다. */
    suspend fun apply(
        plan: GoalChangePlan,
        currentWeightKg: Double? = null,
    ): DomainResult<Unit>

    suspend fun cancel(reservationId: Id): DomainResult<Unit>
}
