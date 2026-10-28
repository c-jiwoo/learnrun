package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.model.StageLadder
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

/** 사다리·안내 저장 트랜잭션에서 호출한다. 전송 중인 요청과 독립된 후속 변경을 보존한다. */
class StageOutbox
    @Inject
    constructor(
        private val writer: OutboxWriter,
    ) {
        suspend fun ladder(
            db: LearnRunDatabase,
            userId: Id,
            ladder: StageLadder,
        ) {
            if (db.outboxDao().listByEntity(ladder.id.toString()).any { it.section == StageSyncHandler.LADDER }) return
            writer.registered(db, userId, ladder.id, StageSyncHandler.LADDER) { id ->
                NetworkJson.json.encodeToString(
                    StageLadderBatchDto.serializer(),
                    StageLadderBatchDto(id.value, listOf(ladder.toCreateDto())),
                )
            }
        }

        suspend fun guide(
            db: LearnRunDatabase,
            userId: Id,
            week: LocalDate,
        ) {
            val guide = db.weeklyRunGuideDao().get(userId.toString(), week)?.toDomain() ?: return
            val entity = Id(UUID.nameUUIDFromBytes("weekly-run-guide:$userId:$week".toByteArray(Charsets.UTF_8)))
            val unsent = db.outboxDao().unsent(entity.toString(), OutboxKind.REGISTERED, StageSyncHandler.GUIDE)
            if (unsent != null && db.syncCursorDao().get(userId.toString(), StageSyncHandler.receipt(unsent.mutationId)) == null) {
                val body = WeeklyRunGuideBatchDto(UUID.fromString(unsent.mutationId), listOf(guide.toUpsertDto()))
                db.outboxDao().update(unsent.copy(payload = NetworkJson.json.encodeToString(WeeklyRunGuideBatchDto.serializer(), body)))
            } else {
                writer.registered(db, userId, entity, StageSyncHandler.GUIDE) { id ->
                    NetworkJson.json.encodeToString(
                        WeeklyRunGuideBatchDto.serializer(),
                        WeeklyRunGuideBatchDto(id.value, listOf(guide.toUpsertDto())),
                    )
                }
            }
        }
    }
