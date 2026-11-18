package com.learnrun.core.fixtures.onboarding

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.onboarding.GoalChangePlan
import com.learnrun.core.domain.onboarding.GoalJourneyBasis
import com.learnrun.core.domain.onboarding.GoalSettingsRepository
import com.learnrun.core.domain.onboarding.GoalSettingsSnapshot
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

/**
 * 설정 목표 변경 fake. 계획 적용은 [profiles]에 그대로 맡기고 트랜잭션은 흉내 내지 않는다.
 * 스테이지와 마지막 유효 측정은 테스트가 [stage]·[lastValidMeasurement]로 넣는다. 목표 변경 여정 근거는 [basis]로 넣는다.
 */
class FakeGoalSettingsRepository(
    private val profiles: InMemoryProfileRepository,
    val stage: MutableStateFlow<StageState?> = MutableStateFlow(null),
    val lastValidMeasurement: MutableStateFlow<MeasurementResult?> = MutableStateFlow(null),
) : GoalSettingsRepository {
    private val plans = mutableListOf<GoalChangePlan>()

    /** [journeyBasis]가 돌려줄 근거. null이면 설정은 닿는지 보지 않는다. */
    var basis: GoalJourneyBasis? = null

    val applied: List<GoalChangePlan> get() = plans.toList()

    /** WEIGHT로 바꾸며 함께 받은 현재 체중. 실제 구현은 011 `addManual(..., GOAL_CHANGE)`로 저장한다. */
    val weights = mutableListOf<Double>()

    override fun observe(): Flow<GoalSettingsSnapshot> =
        combine(profiles.observe(), stage, profiles.goalChangeReservations, lastValidMeasurement) { profile, stage, reservations, last ->
            GoalSettingsSnapshot(profile, stage, reservations.filter { it.status == GoalChangeStatus.PENDING }, last)
        }

    override suspend fun apply(
        plan: GoalChangePlan,
        currentWeightKg: Double?,
    ): DomainResult<Unit> {
        // 실제 구현처럼 거절된 계획이면 체중도 쓰지 않는다.
        if (currentWeightKg != null && plan !is GoalChangePlan.Rejected) {
            (profiles.patch(ProfilePatch(currentWeightKg = Patch.Set(currentWeightKg))) as? DomainResult.Failure)?.let { return it }
        }
        val result =
            when (plan) {
                is GoalChangePlan.ImmediatePatch -> {
                    plan.cancelIds.forEach { id -> (profiles.cancelChange(id) as? DomainResult.Failure)?.let { return it } }
                    profiles.patch(plan.patch).map { }
                }

                is GoalChangePlan.Reserve -> {
                    plan.cancelIds.forEach { id -> (profiles.cancelChange(id) as? DomainResult.Failure)?.let { return it } }
                    (profiles.patch(plan.patch) as? DomainResult.Failure)?.let { return it }
                    plan.changes.forEach { change -> (profiles.reserveChange(change) as? DomainResult.Failure)?.let { return it } }
                    DomainResult.Success(Unit)
                }

                is GoalChangePlan.Rejected -> {
                    DomainResult.Failure(DomainError.Validation(plan.violation.code, plan.violation.field))
                }
            }
        if (result is DomainResult.Success) {
            plans += plan
            currentWeightKg?.let(weights::add)
        }
        return result
    }

    override suspend fun cancel(reservationId: Id): DomainResult<Unit> = profiles.cancelChange(reservationId)

    override suspend fun journeyBasis(): GoalJourneyBasis? = basis
}
