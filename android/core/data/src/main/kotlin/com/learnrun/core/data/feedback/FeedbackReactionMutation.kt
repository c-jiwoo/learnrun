package com.learnrun.core.data.feedback

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.sync.RegisteredMutation
import com.learnrun.core.data.sync.SyncOrderAnchor
import com.learnrun.core.domain.model.Id
import retrofit2.Response
import java.util.UUID
import javax.inject.Inject

/** 001 outbox의 인증·재시도·멱등 처리를 쓰되, 피드백 요청을 만드는 run batch 뒤에 전송한다. */
class FeedbackReactionMutation
    @Inject
    constructor(
        private val api: FeedbackApi,
    ) : RegisteredMutation<FeedbackReactionDto>() {
        override val type: String = TYPE
        override val after: SyncOrderAnchor = SyncOrderAnchor.Kind(OutboxKind.RUN)

        // 서버 요청 행이 아직 없다는 409. 이 반응만 늦추고 다른 전송은 막지 않는다. 계속 없으면 버린다(지표용 기록).
        override val deferredErrorCodes: Set<String> = setOf(NOT_READY)

        override suspend fun isReady(
            db: LearnRunDatabase,
            userId: Id,
            row: OutboxEntity,
        ): Boolean = !db.runUploadHoldDao().exists(row.entityId) && db.feedbackDao().isRunSynced(row.entityId)

        // 무효 측정은 서버가 요청 행을 지우므로 계속 409다. 이전 버전이 쌓은 반응 행은 보내지 않고 지운다.
        override suspend fun isObsolete(
            db: LearnRunDatabase,
            userId: Id,
            row: OutboxEntity,
        ): Boolean = db.feedbackDao().isInvalidMeasurement(row.entityId)

        override suspend fun prepare(
            db: LearnRunDatabase,
            userId: Id,
            row: OutboxEntity,
        ): suspend () -> Response<FeedbackReactionDto> {
            require(row.userId == userId.toString())
            val body = NetworkJson.json.decodeFromString(FeedbackReactionPutDto.serializer(), row.payload)
            require(body.mutationId.toString() == row.mutationId)
            val runId = UUID.fromString(row.entityId)
            return { api.putFeedbackReaction(runId, body) }
        }

        override suspend fun ack(
            db: LearnRunDatabase,
            userId: Id,
            row: OutboxEntity,
            body: FeedbackReactionDto,
        ) {
            require(body.runId.toString() == row.entityId)
            val dao = db.feedbackDao()
            if (!dao.runExists(row.entityId)) return
            val local = dao.getReaction(row.entityId)
            // 더 오래된 ack가 아직 전송하지 않은 로컬 노출·도움 반응을 지우지 않게 한다.
            dao.upsertReaction(
                FeedbackReactionEntity(
                    row.entityId,
                    body.resultOpenedAt ?: local?.resultOpenedAt,
                    body.shownOnResultAt ?: local?.shownOnResultAt,
                    body.helpfulAt ?: local?.helpfulAt,
                ),
            )
        }

        companion object {
            const val TYPE = "feedback-reaction"
            const val NOT_READY = "FEEDBACK_NOT_READY"
        }
    }
