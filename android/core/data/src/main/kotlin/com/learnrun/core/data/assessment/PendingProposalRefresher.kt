package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.assessment.ReservationPolicy
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.stage.LadderReplacementRule
import com.learnrun.core.domain.stage.LadderRules
import com.learnrun.core.domain.stage.ReservationCheck
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 선택 전 대기 제안이 지금 적용 중인 축·목표와 맞는지 보고, 안 맞으면 취소하고 같은 측정값으로 새 제안을 만든다(FR-002, 002 FR-019, research R9).
 * 바뀌었는지는 004 [replacementRule](`LadderReplacementRule.checkReservation`)이 판단하고 003은 같은 규칙을 두지 않는다.
 * 004 규칙이 아직 없으면 판단하지 않고 제안을 그대로 둔다.
 */
class PendingProposalRefresher(
    private val databases: UserDatabaseProvider,
    private val outbox: OutboxWriter,
    private val ids: IdGenerator,
    private val profiles: ProfileRepository,
    private val ladderRules: LadderRules?,
    private val replacementRule: LadderReplacementRule?,
    private val scope: CoroutineScope,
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

    /** 새 제안을 만들었으면 그 제안, 그대로 두면 null이다. */
    suspend fun refresh(profile: UserProfile? = null): DomainResult<LadderReservation?> {
        val rules = ladderRules ?: return DomainResult.Success(null)
        val rule = replacementRule ?: return DomainResult.Success(null)
        val current = profile ?: profiles.observe().first()
        val axis = current.axis ?: return DomainResult.Success(null)
        val goal = AssessmentPlanFactory.goalOf(current)
        val writer = ProposalWriter(outbox, ids, rules)
        return databases.write { db, userId ->
            db.transact {
                val reservations = db.stageDao().listReservations(userId.toString()).map { it.toDomain() }
                val pending =
                    reservations.lastOrNull { it.status == LadderReservationStatus.AWAITING_SELECTION }
                        ?: return@transact DomainResult.Success(null)
                if (axis == Axis.WEIGHT) {
                    return@transact ReservationPolicy.onProposalOutdated(reservations, pending.id).map { cancelled ->
                        saveFoundationRows(db, outbox, userId, cancelled.id, listOf(cancelled))
                        null
                    }
                }
                if (rule.checkReservation(pending, axis, goal, current.targetDistanceMeters) == ReservationCheck.Keep) {
                    return@transact DomainResult.Success(null)
                }
                val measurement =
                    db.stageDao().getMeasurement(pending.measurementId.toString())?.toDomain()
                        ?: return@transact DomainResult.Success(null)
                ReservationPolicy.onProposalOutdated(reservations, pending.id).flatMap { cancelled ->
                    writer.create(userId, measurement, axis, goal, current.targetDistanceMeters).validate().map { renewed ->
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
