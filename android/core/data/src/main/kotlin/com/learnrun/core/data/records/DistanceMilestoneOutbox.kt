package com.learnrun.core.data.records

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import java.util.UUID

internal suspend fun LearnRunDatabase.enqueueMilestone(
    row: DistanceMilestoneEntity,
    mutationId: Id,
    action: String,
) {
    val mutation =
        MilestoneMutationDto(
            mutationId.value,
            action,
            create =
                if (action == "CREATE") {
                    MilestoneCreateDto(
                        UUID.fromString(row.id),
                        row.targetKey,
                        row.catalogVersion,
                        UUID.fromString(row.runId),
                        row.cumulativeBeforeMeters,
                        row.cumulativeAfterMeters,
                        row.reachedAt,
                    )
                } else {
                    null
                },
            targetKey = if (action == "MARK_CELEBRATED") row.targetKey else null,
            celebratedAt = if (action == "MARK_CELEBRATED") row.celebratedAt else null,
        )
    outboxDao().insert(
        OutboxEntity(
            mutationId.toString(),
            row.userId,
            row.id,
            OutboxKind.MILESTONE,
            action,
            row.revision ?: 0,
            1,
            NetworkJson.json.encodeToString(MilestoneMutationDto.serializer(), mutation),
            SyncState.PENDING,
            0,
            null,
            null,
        ),
    )
}
