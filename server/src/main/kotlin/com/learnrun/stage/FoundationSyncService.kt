package com.learnrun.stage

import com.learnrun.shared.error.ConflictException
import com.learnrun.shared.error.ErrorCodes
import com.learnrun.shared.sync.ChangeEntityType
import com.learnrun.shared.sync.ChangeLogService
import com.learnrun.shared.sync.MutationLedger
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

/**
 * `GET /me/foundation`, `POST /me/foundation:sync`(openapi FoundationState·FoundationMutation).
 * 기반 상태 전체에 revision 하나를 둔다. 값은 change_log의 FOUNDATION 항목(entityId=userId)에서 읽는다.
 * sync는 baseRevision 비교 → 전이 검증 → hook → 저장 → changeSeq 발급을 한 트랜잭션으로 처리한다.
 */
@Service
class FoundationSyncService(
    private val repository: FoundationRepository,
    private val validator: FoundationPayloadValidator,
    private val ledger: MutationLedger,
    private val changeLog: ChangeLogService,
    private val hooks: List<FoundationSyncHook>,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun get(userId: UUID): FoundationState = state(userId, repository.load(userId))

    @Transactional
    fun sync(
        userId: UUID,
        request: FoundationMutation,
    ): FoundationState {
        val mutation = validator.validate(request)
        return ledger
            .execute(userId, mutation.mutationId, SCOPE, mutation, FoundationState::class.java) {
                apply(userId, mutation)
            }.response
    }

    private fun apply(
        userId: UUID,
        mutation: FoundationMutation,
    ): FoundationState {
        val current = currentRevision(userId)
        if (mutation.baseRevision != current.revision) {
            throw ConflictException(
                ErrorCodes.REVISION_CONFLICT,
                "기반 상태가 먼저 바뀌었어요. 다시 받아서 합쳐 주세요.",
                mapOf("currentRevision" to current.revision),
            )
        }
        val before = repository.load(userId)
        val plan = FoundationTransitions.plan(before, mutation, repository.references(userId))
        if (!plan.hasChanges) return state(userId, before)
        hooks.forEach { it.beforeSave(userId, before, plan) }

        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        val revision = current.revision + 1
        plan.measurementInserts.forEach { repository.insertMeasurement(userId, it, revision, now) }
        // 대기 예약 하나 규칙(부분 unique index) 때문에 취소·적용을 먼저 쓰고 새 예약을 넣는다.
        plan.goalChangeUpdates.forEach { repository.updateGoalChangeStatus(userId, it, revision, now) }
        plan.goalChangeInserts.forEach { repository.insertGoalChange(userId, it, revision, now) }
        (plan.reservationUpdates + plan.reservationInserts).forEach { repository.upsertReservation(userId, it, revision, now) }
        if (plan.stageChanged) repository.upsertStage(userId, checkNotNull(plan.after.stage), revision, now)
        plan.historyInserts.forEach { repository.insertHistory(userId, it, revision, now) }
        plan.appliedGoalChanges.forEach { change ->
            repository.applyGoalChangeToProfile(userId, change, now)?.let { profileRevision ->
                changeLog.append(userId, ChangeEntityType.PROFILE, userId, profileRevision, now)
            }
        }
        changeLog.append(userId, ChangeEntityType.FOUNDATION, userId, revision, now)
        return state(userId, repository.load(userId))
    }

    private data class Revision(
        val revision: Long,
        val updatedAt: Instant,
    )

    private fun currentRevision(userId: UUID): Revision {
        val latest = changeLog.latest(userId, ChangeEntityType.FOUNDATION, userId)
        if (latest != null) return Revision(latest.revision, latest.createdAt)
        val createdAt = repository.userCreatedAt(userId) ?: error("account not found")
        return Revision(0, createdAt)
    }

    private fun state(
        userId: UUID,
        snapshot: FoundationSnapshot,
    ): FoundationState {
        val revision = currentRevision(userId)
        return FoundationState(
            revision = revision.revision,
            updatedAt = revision.updatedAt,
            stage = snapshot.stage,
            goalChanges = snapshot.goalChanges.values.toList(),
            measurements = snapshot.measurements.values.toList(),
            ladderReservations = snapshot.ladderReservations.values.toList(),
            ladderHistory = snapshot.ladderHistory.values.toList(),
        )
    }

    companion object {
        const val SCOPE = "foundation:sync"
    }
}
