@file:UseSerializers(InstantSerializer::class, UuidSerializer::class, LocalDateSerializer::class)

package com.learnrun.core.data.weeklyreport

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.InstantSerializer
import com.learnrun.core.data.network.dto.LocalDateSerializer
import com.learnrun.core.data.network.dto.UuidSerializer
import com.learnrun.core.data.sync.RegisteredMutation
import com.learnrun.core.data.sync.SyncOrderAnchor
import com.learnrun.core.domain.model.Id
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import retrofit2.Response
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

/**
 * 주간 리포트 읽음 표시(018 openapi putWeeklyReportRead). 001 outbox의 인증·재시도·멱등 처리를 쓴다. 서버에 리포트가 없다는 404
 * WEEKLY_REPORT_NOT_FOUND(기록 초기화로 지워진 주 등)는 다시 보내도 같으므로 한 번 받으면 행을 지운다.
 */
class WeeklyReportReadMutation
    @Inject
    constructor(
        private val api: WeeklyReportApi,
    ) : RegisteredMutation<WeeklyReportViewDto>() {
        override val type: String = TYPE

        // 읽음은 run과 관계없어 001 종류 중 가장 뒤인 run batch 뒤에 둔다.
        override val after: SyncOrderAnchor = SyncOrderAnchor.Kind(OutboxKind.RUN)

        override val deferredErrorCodes: Set<String> = setOf(WeeklyReportApi.NOT_FOUND)

        // 늦춘 횟수가 1에 닿으면 SyncCoordinator가 행을 지운다. 곧 404 한 번이면 지운다.
        override val maxDeferredAttempts: Int = 1

        override suspend fun prepare(
            db: LearnRunDatabase,
            userId: Id,
            row: OutboxEntity,
        ): suspend () -> Response<WeeklyReportViewDto> {
            require(row.userId == userId.toString())
            val payload = NetworkJson.json.decodeFromString(WeeklyReportReadPayload.serializer(), row.payload)
            require(payload.mutationId.toString() == row.mutationId)
            require(entityId(payload.weekStart).toString() == row.entityId)
            val body = WeeklyReportReadPutDto(payload.mutationId, payload.readAt)
            return { api.putWeeklyReportRead(payload.weekStart, body) }
        }

        override suspend fun ack(
            db: LearnRunDatabase,
            userId: Id,
            row: OutboxEntity,
            body: WeeklyReportViewDto,
        ) {
            body.toEntity()?.let { db.weeklyReportDao().upsertIfNewer(it) }
        }

        companion object {
            const val TYPE = "weekly-report-read"

            /** outbox 행의 entityId. 주간 리포트는 id가 없어 소속 주로 만든 이름 기반 UUID를 쓴다. */
            fun entityId(weekStart: LocalDate): Id = Id(UUID.nameUUIDFromBytes("weekly-report:$weekStart".toByteArray()))
        }
    }

/** outbox payload. 경로의 소속 주와 요청 본문을 함께 둔다. */
@Serializable
data class WeeklyReportReadPayload(
    val weekStart: LocalDate,
    val mutationId: UUID,
    val readAt: Instant,
)
