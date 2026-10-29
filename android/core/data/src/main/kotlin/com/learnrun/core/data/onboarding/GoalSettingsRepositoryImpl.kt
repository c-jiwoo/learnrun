package com.learnrun.core.data.onboarding

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.onboarding.GoalChangePlan
import com.learnrun.core.domain.onboarding.GoalSettingsRepository
import com.learnrun.core.domain.onboarding.GoalSettingsSnapshot
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.records.ManualWeightInput
import com.learnrun.core.domain.records.WeightEntryPoint
import com.learnrun.core.domain.records.WeightRecordRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject

/**
 * 설정 목표·주간 빈도 저장소(T075). 001 DAO는 읽기만 하고, 쓰기는 001 [ProfileRepository]에 맡긴다.
 * [profiles]도 같은 계정 DB에 쓰므로 바깥 트랜잭션 안에서 부르면 하나로 묶이고, 중간에 실패하면 앞서 쓴 취소·예약도 되돌아간다.
 * WEIGHT로 바꾸며 받은 현재 체중은 011 [weightRecords]`.addManual(..., GOAL_CHANGE)`로 같은 트랜잭션에서 저장한다(T079).
 */
class GoalSettingsRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val profiles: ProfileRepository,
        private val weightRecords: WeightRecordRepository,
        private val clock: Clock,
    ) : GoalSettingsRepository {
        override fun observe(): Flow<GoalSettingsSnapshot> =
            databases
                .observeAccount { db, userId ->
                    val id = userId.toString()
                    combine(
                        db.userProfileDao().observe(id),
                        db.stageDao().observeStage(id),
                        db.goalChangeReservationDao().observeAll(id),
                        db.stageDao().observeMeasurements(id),
                    ) { profile, stage, reservations, measurements ->
                        GoalSettingsSnapshot(
                            profile = profile?.toDomain() ?: UserProfile.initial(userId),
                            stage = stage?.toDomain(),
                            pending =
                                reservations
                                    .mapNotNull { it.toDomain().getOrNull() }
                                    .filter { it.status == GoalChangeStatus.PENDING },
                            // DAO가 measured_at 내림차순이라 처음 나오는 유효 측정이 마지막 유효 측정이다.
                            lastValidMeasurement = measurements.map { it.toDomain() }.firstOrNull { it.valid },
                        )
                    }
                }.distinctUntilChanged()

        override suspend fun apply(
            plan: GoalChangePlan,
            currentWeightKg: Double?,
        ): DomainResult<Unit> =
            databases.write { db, _ ->
                db.transact {
                    if (currentWeightKg != null && plan !is GoalChangePlan.Rejected) {
                        val input = ManualWeightInput(measuredAt = clock.now(), zoneId = clock.zoneId(), weightKg = currentWeightKg)
                        (weightRecords.addManual(input, WeightEntryPoint.GOAL_CHANGE) as? DomainResult.Failure)?.let { return@transact it }
                    }
                    when (plan) {
                        is GoalChangePlan.ImmediatePatch -> {
                            plan.cancelIds.forEach { id ->
                                (profiles.cancelChange(id) as? DomainResult.Failure)?.let { return@transact it }
                            }
                            profiles.patch(plan.patch).map { }
                        }

                        is GoalChangePlan.Reserve -> {
                            plan.cancelIds.forEach { id ->
                                (profiles.cancelChange(id) as? DomainResult.Failure)?.let { return@transact it }
                            }
                            (profiles.patch(plan.patch) as? DomainResult.Failure)?.let { return@transact it }
                            plan.changes.forEach { change ->
                                (profiles.reserveChange(change) as? DomainResult.Failure)?.let { return@transact it }
                            }
                            DomainResult.Success(Unit)
                        }

                        is GoalChangePlan.Rejected -> {
                            DomainResult.Failure(DomainError.Validation(plan.violation.code, plan.violation.field))
                        }
                    }
                }
            }

        override suspend fun cancel(reservationId: Id): DomainResult<Unit> = profiles.cancelChange(reservationId)
    }
