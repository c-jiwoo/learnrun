package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.assessment.MeasurementCalculator
import com.learnrun.core.domain.assessment.ReassessmentEvaluator
import com.learnrun.core.domain.assessment.ReservationPolicy
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.assessment.model.MeasurementComputation
import com.learnrun.core.domain.assessment.model.ReassessmentOutcome
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.stage.DefaultReassessmentLevelRule
import com.learnrun.core.domain.stage.JourneyGoalUnreachableException
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.JourneyValidationException
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.ReassessmentLevelRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 답하기 전 대기 제안이 지금 적용 중인 축·고정값·목표 기록과 맞는지 보고, 안 맞으면 취소하고 같은 측정값으로 새 제안을 만든다
 * (FR-002·015, 002 FR-019, research R9). 같은 측정값을 지금 목표로 004 [rules]에 다시 넣어 얻은 축·고정값·최종 목표가 추천 기록과
 * 다르면 바뀐 것으로 본다. 주간 빈도만 바뀌면 제안은 그대로다.
 * 재측정 제안은 같은 측정값을 지금 여정으로 004 [levelRule]에 다시 넣어, 여전히 1단계보다 낮고 제안이 같으면 두고,
 * 1단계 이상이 되었거나 판단할 여정이 없으면 닫고, 제안이 달라졌으면 닫고 새로 만든다(FR-019·020).
 */
class PendingProposalRefresher(
    private val databases: UserDatabaseProvider,
    private val outbox: OutboxWriter,
    private val ids: IdGenerator,
    private val profiles: ProfileRepository,
    private val rules: JourneyRules,
    private val scope: CoroutineScope,
    private val levelRule: ReassessmentLevelRule = DefaultReassessmentLevelRule(),
) {
    /** 프로필의 축·목표가 바뀔 때마다 [refresh]한다. app이 시작할 때 한 번 건다. */
    fun install() {
        scope.launch {
            profiles
                .observe()
                .distinctUntilChangedBy { Triple(it.axis, it.goal, it.targetDistanceMeters) }
                .collect { refresh(it) }
        }
    }

    /** 새 제안을 만들었으면 그 제안, 그대로 두면 null이다. 지금 목표로 여정을 풀 수 없으면 그 실패를 돌려주고 제안은 그대로 둔다. */
    suspend fun refresh(profile: UserProfile? = null): DomainResult<LadderReservation?> {
        val current = profile ?: profiles.observe().first()
        // 체중 줄이기는 ProfileStageTarget대로 목표 없는 이어 달리는 시간으로 비교·재제안한다.
        val target = ProfileStageTarget.of(current) ?: return DomainResult.Success(null)
        val writer = ProposalWriter(outbox, ids, rules)
        return databases.write { db, userId ->
            db.transact {
                val reservations = db.stageDao().listReservations(userId.toString()).map { it.toDomain() }
                val pending =
                    reservations.lastOrNull { it.status == LadderReservationStatus.AWAITING_SELECTION }
                        ?: return@transact DomainResult.Success(null)
                val measurement =
                    db.stageDao().getMeasurement(pending.measurementId.toString())?.toDomain()
                        ?: return@transact DomainResult.Success(null)
                // 측정 run이 없으면 여정을 다시 풀 수 없다. 첫 측정 제안은 축이 바뀌었을 때만 닫고, 그 밖에는 판단하지 않는다.
                val computation =
                    db
                        .runDao()
                        .getAggregate(measurement.runId.toString())
                        ?.toDomain()
                        ?.takeIf { it.userId == userId && it.kind == RunKind.ASSESSMENT && it.endedAt != null }
                        ?.let { MeasurementCalculator.compute(it, AssessmentPlanFactory.fromRun(it, measurement.type)) }
                        ?: return@transact if (measurement.type == MeasurementType.FIRST && target.axis != pending.axis) {
                            ReservationPolicy.onCancel(reservations, pending.id).map { cancelled ->
                                writer.save(db, userId, cancelled.id, listOf(cancelled))
                                null
                            }
                        } else {
                            DomainResult.Success(null)
                        }
                if (measurement.type == MeasurementType.REASSESSMENT) {
                    val state = db.stageDao().getStage(userId.toString())?.toDomain()
                    val ladder =
                        state?.let {
                            db
                                .stageLadderDao()
                                .get(it.ladderId.toString())
                                ?.toDomain()
                                ?.takeIf { l -> l.isJourney }
                        }
                    val outcome =
                        if (state == null || ladder == null) {
                            null
                        } else {
                            try {
                                ReassessmentEvaluator.evaluate(measurement, computation, ladder, state, levelRule)
                            } catch (_: JourneyValidationException) {
                                null
                            } catch (_: JourneyGoalUnreachableException) {
                                null
                            }
                        }
                    val recommendation = (outcome as? ReassessmentOutcome.ProposeNewJourney)?.recommendation
                    if (recommendation != null &&
                        recommendation.fixedValue.axis == pending.axis &&
                        recommendation.storedGoal() == pending.goal &&
                        recommendation.firstGoal == pending.recommendedFirstGoal
                    ) {
                        return@transact DomainResult.Success(null)
                    }
                    return@transact ReservationPolicy.onCancel(reservations, pending.id).map { cancelled ->
                        if (recommendation == null) {
                            writer.save(db, userId, cancelled.id, listOf(cancelled))
                            return@map null
                        }
                        val renewed = writer.reservation(userId, measurement, recommendation)
                        val updated = reservations.map { if (it.id == cancelled.id) cancelled else it }
                        writer.save(db, userId, renewed.id, listOf(cancelled) + ReservationPolicy.onNewProposal(updated, renewed))
                        renewed
                    }
                }
                val renewedRecommendation =
                    when (val result = writer.recommend(measurement, computation, target)) {
                        is DomainResult.Success -> {
                            result.value
                        }

                        is DomainResult.Failure -> {
                            // 지금 목표로는 여정을 풀 수 없다. 옛 목표 제안을 남기면 "시작"이 계속 실패하므로 닫는다.
                            return@transact ReservationPolicy.onCancel(reservations, pending.id).map { cancelled ->
                                writer.save(db, userId, cancelled.id, listOf(cancelled))
                                null
                            }
                        }
                    }
                if (renewedRecommendation.fixedValue.axis == pending.axis && renewedRecommendation.storedGoal() == pending.goal) {
                    return@transact DomainResult.Success(null)
                }
                ReservationPolicy.onCancel(reservations, pending.id).flatMap { cancelled ->
                    writer.create(userId, measurement, computation, target).map { renewed ->
                        val updated = reservations.map { if (it.id == cancelled.id) cancelled else it }
                        val rows = listOf(cancelled) + ReservationPolicy.onNewProposal(updated, renewed)
                        writer.save(db, userId, renewed.id, rows)
                        renewed
                    }
                }
            }
        }
    }
}

// 저장된 측정값으로 만든 계산 결과. 결과 화면 재열람에 쓰고, 가장 긴 연속 달리기는 없다.
internal fun MeasurementResult.storedComputation() =
    MeasurementComputation(
        sustainedMs = sustainedMs,
        distanceMeters = distanceMeters,
        comfortablePaceSecPerKm = comfortablePaceSecPerKm,
        endReason = endReason,
        valid = valid,
        invalidReason = InvalidReason.parse(invalidReason),
        estimatedTargetTimeMs = estimatedTargetTimeMs,
    )
