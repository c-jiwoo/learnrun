package com.learnrun.core.data.sync

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.ConsentCreateDto
import com.learnrun.core.data.network.dto.ConsentWithdrawDto
import com.learnrun.core.data.network.dto.FoundationMutationDto
import com.learnrun.core.data.network.dto.ProfilePatchDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.data.network.dto.toMutationDto
import com.learnrun.core.data.network.dto.toPatchDto
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.consent.ConsentRecord
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.ProfilePatch
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

/**
 * 엔티티 변경과 같은 Room 트랜잭션 안에서 outbox 행을 만든다(data-model 16절). 바깥에서 `transact`로 감싸 부른다.
 * payload는 openapi 요청 본문 JSON이다. run은 영역 payload만 두고 mutationId·baseRevision은 보낼 때 붙인다.
 */
class OutboxWriter
    @Inject
    constructor(
        private val idGenerator: IdGenerator,
    ) {
        /**
         * run 영역 snapshot. 한 번도 보내지 않은 같은 영역 행이 있으면 새 snapshot으로 바꿔 쓴다.
         * 진행 중 tracking은 종료 전까지 보내지 않으므로 행이 계속 쌓이지 않는다.
         */
        suspend fun run(
            db: LearnRunDatabase,
            record: RunRecord,
            section: RunSection,
            localRevision: Long,
        ) {
            val payload = record.toMutationDto(section, PLACEHOLDER_ID, baseRevision = 0).payload.toString()
            val sectionName = OutboxSections.of(section)
            val dao = db.outboxDao()
            val unsent = dao.unsent(record.id.toString(), OutboxKind.RUN, sectionName)
            if (unsent != null) {
                dao.update(unsent.copy(payload = payload, localRevision = localRevision))
            } else {
                insert(db, record.userId, record.id, OutboxKind.RUN, sectionName, localRevision, payload, idGenerator.newId())
            }
        }

        /**
         * 진행 중 run 영역에 보내지 않은 행이 없을 때만 [run]처럼 만든다. 있으면 payload를 다시 쓰지 않는다(S15P31E104-296).
         * 진행 중 tracking은 종료 전까지 보내지 않고 종료 때 [run]이 전체 snapshot으로 바꿔 쓰므로, 저장마다 전체를 직렬화할 필요가 없다.
         * 이 행은 sync·병합에서 아직 보낼 로컬 변경이 있다는 표시로 쓰인다.
         */
        suspend fun pendingRun(
            db: LearnRunDatabase,
            record: RunRecord,
            section: RunSection,
            localRevision: Long,
        ) {
            if (db.outboxDao().unsent(record.id.toString(), OutboxKind.RUN, OutboxSections.of(section)) != null) return
            run(db, record, section, localRevision)
        }

        suspend fun profile(
            db: LearnRunDatabase,
            userId: Id,
            patch: ProfilePatch,
        ) {
            val mutationId = idGenerator.newId()
            val payload = NetworkJson.json.encodeToString(ProfilePatchDto.serializer(), patch.toPatchDto(mutationId.value))
            insert(db, userId, userId, OutboxKind.PROFILE, OutboxSections.PROFILE_PATCH, 0, payload, mutationId)
        }

        /** 기반 상태 보충. 목록은 서버에서 id 기준 upsert이므로 바뀐 항목만 담는다. baseRevision은 보낼 때 정한다. */
        suspend fun foundation(
            db: LearnRunDatabase,
            userId: Id,
            entityId: Id,
            stage: StageState? = null,
            goalChanges: List<GoalChangeReservation> = emptyList(),
            measurements: List<MeasurementResult> = emptyList(),
            ladderReservations: List<LadderReservation> = emptyList(),
            ladderHistory: List<LadderReplacementHistory> = emptyList(),
            journeys: List<Journey> = emptyList(),
        ) {
            val mutationId = idGenerator.newId()
            val body =
                FoundationMutationDto(
                    mutationId = mutationId.value,
                    baseRevision = 0,
                    stage = stage?.toDto(),
                    goalChanges = goalChanges.map { it.toDto() },
                    measurements = measurements.map { it.toDto() },
                    ladderReservations = ladderReservations.map { it.toDto() },
                    ladderHistory = ladderHistory.map { it.toDto() },
                    journeys = journeys.map { it.toDto() },
                )
            val payload = NetworkJson.json.encodeToString(FoundationMutationDto.serializer(), body)
            insert(db, userId, entityId, OutboxKind.FOUNDATION, OutboxSections.FOUNDATION_SYNC, 0, payload, mutationId)
        }

        suspend fun consentRecord(
            db: LearnRunDatabase,
            record: ConsentRecord,
        ) {
            val mutationId = idGenerator.newId()
            // offline 동의도 동의한 뒤 시작한 run부터 쓰이도록 기기 동의 시각을 같이 보낸다(FR-016).
            val body = ConsentCreateDto(mutationId.value, record.kind.name, record.textVersion, record.agreedAt)
            val payload = NetworkJson.json.encodeToString(ConsentCreateDto.serializer(), body)
            insert(db, record.userId, record.id, OutboxKind.CONSENT, OutboxSections.CONSENT_RECORD, 0, payload, mutationId)
        }

        suspend fun consentWithdraw(
            db: LearnRunDatabase,
            record: ConsentRecord,
            observedAt: Instant,
        ) {
            val mutationId = idGenerator.newId()
            val payload = NetworkJson.json.encodeToString(ConsentWithdrawDto.serializer(), ConsentWithdrawDto(mutationId.value, observedAt))
            insert(db, record.userId, record.id, OutboxKind.CONSENT, OutboxSections.CONSENT_WITHDRAW, 0, payload, mutationId)
        }

        /** 다른 spec이 등록한 종류([RegisteredMutation]). [payload]는 새 mutationId를 받아 요청 본문 JSON을 만든다. */
        suspend fun registered(
            db: LearnRunDatabase,
            userId: Id,
            entityId: Id,
            type: String,
            payload: (mutationId: Id) -> String,
        ) {
            val mutationId = idGenerator.newId()
            insert(db, userId, entityId, OutboxKind.REGISTERED, type, 0, payload(mutationId), mutationId)
        }

        private suspend fun insert(
            db: LearnRunDatabase,
            userId: Id,
            entityId: Id,
            kind: OutboxKind,
            section: String,
            localRevision: Long,
            payload: String,
            mutationId: Id,
        ) {
            db.outboxDao().insert(
                OutboxEntity(
                    mutationId = mutationId.toString(),
                    userId = userId.toString(),
                    entityId = entityId.toString(),
                    kind = kind,
                    section = section,
                    baseRevision = 0,
                    localRevision = localRevision,
                    payload = payload,
                    state = SyncState.PENDING,
                    attempts = 0,
                    nextAttemptAt = null,
                    lastError = null,
                ),
            )
        }

        private companion object {
            val PLACEHOLDER_ID: UUID = UUID(0, 0)
        }
    }

/** outbox section 값. run은 openapi RunMutation.section과 같다. */
object OutboxSections {
    const val START = "start"
    const val TRACKING = "tracking"
    const val REPORT = "report"
    const val JUDGEMENT = "judgement"
    const val PROFILE_PATCH = "patch"
    const val FOUNDATION_SYNC = "sync"
    const val CONSENT_RECORD = "record"
    const val CONSENT_WITHDRAW = "withdraw"

    fun of(section: RunSection): String =
        when (section) {
            RunSection.START -> START
            RunSection.TRACKING -> TRACKING
            RunSection.REPORT -> REPORT
            RunSection.JUDGEMENT -> JUDGEMENT
        }

    fun runSection(section: String): RunSection? = RunSection.entries.firstOrNull { of(it) == section }
}
