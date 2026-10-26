package com.learnrun.core.fixtures.onboarding

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.onboarding.GoalChangePlan
import com.learnrun.core.domain.onboarding.GoalSettingsRepository
import com.learnrun.core.domain.onboarding.GoalSettingsSnapshot
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

/**
 * 설정 목표 변경 fake. 계획 적용은 [profiles]에 그대로 맡기고 트랜잭션은 흉내 내지 않는다.
 * 스테이지와 마지막 유효 측정은 테스트가 [stage]·[lastValidMeasurement]로 넣는다.
 */
class FakeGoalSettingsRepository(
    private val profiles: InMemoryProfileRepository,
    val stage: MutableStateFlow<StageState?> = MutableStateFlow(null),
    val lastValidMeasurement: MutableStateFlow<MeasurementResult?> = MutableStateFlow(null),
) : GoalSettingsRepository {
    private val plans = mutableListOf<GoalChangePlan>()

    val applied: List<GoalChangePlan> get() = plans.toList()

    override fun observe(): Flow<GoalSettingsSnapshot> =
        combine(profiles.observe(), stage, profiles.goalChangeReservations, lastValidMeasurement) { profile, stage, reservations, last ->
            GoalSettingsSnapshot(profile, stage, reservations.filter { it.status == GoalChangeStatus.PENDING }, last)
        }

    override suspend fun apply(plan: GoalChangePlan): DomainResult<Unit> {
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
        if (result is DomainResult.Success) plans += plan
        return result
    }

    override suspend fun cancel(reservationId: Id): DomainResult<Unit> = profiles.cancelChange(reservationId)
}
