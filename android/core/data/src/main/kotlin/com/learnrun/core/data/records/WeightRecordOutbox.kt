package com.learnrun.core.data.records

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Phase 8의 weight sync adapter가 보낼 WeightMutation 원문. 기존 worker는 WEIGHT를 보관한다. */
internal suspend fun LearnRunDatabase.enqueueWeight(
    record: WeightRecordEntity,
    mutationId: Id,
) {
    val payload =
        buildJsonObject {
            put("mutationId", mutationId.toString())
            put(
                "record",
                buildJsonObject {
                    put("id", record.id)
                    put("measuredAt", record.measuredAt.toString())
                    put("zoneId", record.zoneId.id)
                    put("localDate", record.localDate.toString())
                    put("weightKg", record.weightKg)
                    put("source", record.source.name)
                    put("entryPoint", record.entryPoint?.name)
                    put("externalRecordId", record.externalRecordId?.let(::JsonPrimitive) ?: JsonNull)
                },
            )
        }
    outboxDao().insert(
        OutboxEntity(
            mutationId = mutationId.toString(),
            userId = record.userId,
            entityId = record.id,
            kind = OutboxKind.WEIGHT,
            section = "create",
            baseRevision = 0,
            localRevision = 1,
            payload = payload.toString(),
            state = SyncState.PENDING,
            attempts = 0,
            nextAttemptAt = null,
            lastError = null,
        ),
    )
}
