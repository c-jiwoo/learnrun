package com.learnrun.core.data.onboarding

import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.data.onboarding.remote.OnboardingApi
import com.learnrun.core.data.onboarding.remote.OnboardingProgressDto
import com.learnrun.core.data.onboarding.remote.OnboardingProgressFieldsDto
import com.learnrun.core.data.onboarding.remote.OnboardingProgressMutationDto
import com.learnrun.core.data.onboarding.remote.toFieldsDto
import com.learnrun.core.data.sync.RegisteredMutation
import com.learnrun.core.data.sync.SyncOrderAnchor
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.onboarding.OnboardingStep
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import javax.inject.Inject

/** 서버 응답에 따른 진행 상태 반영과 행 삭제를 coordinator의 ack 트랜잭션에서 함께 처리한다. */
sealed interface OnboardingSyncAck {
    data class Accepted(
        val progress: OnboardingProgressDto,
        val restored: Boolean = false,
    ) : OnboardingSyncAck

    data class CompletionRejected(
        val sent: OnboardingProgressFieldsDto,
        val field: String?,
    ) : OnboardingSyncAck
}

/** 001 T152 등록 지점으로 profile 바로 뒤에 PUT을 보낸다. 네트워크 호출 중에는 Room 트랜잭션을 잡지 않는다. */
class OnboardingMutation
    @Inject
    constructor(
        private val api: OnboardingApi,
    ) : RegisteredMutation<OnboardingSyncAck>() {
        override val type: String = TYPE
        override val after: SyncOrderAnchor = SyncOrderAnchor.Kind(OutboxKind.PROFILE)

        override suspend fun prepare(
            db: LearnRunDatabase,
            userId: Id,
            row: OutboxEntity,
        ): suspend () -> Response<OnboardingSyncAck> {
            val json = NetworkJson.json
            val saved = json.decodeFromString(OnboardingProgressMutationDto.serializer(), row.payload)
            require(saved.mutationId.toString() == row.mutationId)
            // -1은 아직 보내지 않은 요청이다. 첫 전송 때 revision을 확정하고 재시도에는 같은 본문을 쓴다.
            val body =
                if (saved.baseRevision <
                    0
                ) {
                    saved.copy(baseRevision = db.onboardingProgressDao().get(userId.toString())?.revision ?: 0)
                } else {
                    saved
                }
            return {
                // coordinator가 SYNCING으로 바꾼 뒤 payload만 갱신한다. ack 유실·프로세스 종료에도 mutation 본문이 같다.
                db.withTransaction {
                    db.outboxDao().get(row.mutationId)?.let {
                        db.outboxDao().update(it.copy(payload = json.encodeToString(OnboardingProgressMutationDto.serializer(), body)))
                    }
                }
                val response = api.putOnboarding(body)
                if (response.isSuccessful) {
                    val progress = response.body()?.takeIf { it.userId == userId.value && it.toDomain() != null }
                    if (progress != null) Response.success(OnboardingSyncAck.Accepted(progress)) else invalidResponse()
                } else {
                    val errorText = response.errorBody()?.string().orEmpty()
                    val error = runCatching { json.decodeFromString(ErrorDto.serializer(), errorText).error }.getOrNull()
                    if (response.code() == 409 &&
                        error?.code in setOf("REVISION_CONFLICT", "ONBOARDING_ALREADY_COMPLETED", "ONBOARDING_STEP_DECREASED")
                    ) {
                        val restored = api.getOnboarding()
                        val progress =
                            restored.body()?.takeIf {
                                restored.isSuccessful && it.userId == userId.value && it.toDomain() != null
                            }
                        if (progress != null) {
                            Response.success(OnboardingSyncAck.Accepted(progress, restored = true))
                        } else if (!restored.isSuccessful) {
                            Response.error(restored.errorBody() ?: "{}".toResponseBody(), restored.raw())
                        } else {
                            invalidResponse()
                        }
                    } else {
                        if (response.code() == 422 && body.progress.completedAt != null && error?.code in COMPLETION_ERRORS) {
                            val field = (error?.details?.get("field") as? JsonPrimitive)?.content
                            Response.success(OnboardingSyncAck.CompletionRejected(body.progress, field))
                        } else {
                            Response.error(errorText.toResponseBody(), response.raw())
                        }
                    }
                }
            }
        }

        /** 잘못된 성공 응답은 이 행만 REJECTED로 남긴다. 예외가 전송 pass를 중단하지 않게 한다. */
        private fun invalidResponse(): Response<OnboardingSyncAck> =
            Response.error(
                422,
                """{"error":{"code":"INVALID_ONBOARDING_RESPONSE","message":"Invalid onboarding response","traceId":"local"}}"""
                    .toResponseBody(),
            )

        override suspend fun ack(
            db: LearnRunDatabase,
            userId: Id,
            row: OutboxEntity,
            body: OnboardingSyncAck,
        ) {
            val dao = db.onboardingProgressDao()
            val current = dao.get(userId.toString())
            val queued = db.outboxDao().listByEntity(userId.toString()).filter { it.kind == OutboxKind.REGISTERED && it.section == TYPE }
            if (body is OnboardingSyncAck.CompletionRejected) {
                // coordinator가 보낸 행을 지운 뒤다. 더 최신 snapshot이 있으면 오래된 422로 완료를 되돌리지 않는다.
                val hasNewer = queued.any { it.state != SyncState.CONFLICT }
                if (!hasNewer && current?.toDomain()?.toFieldsDto() == body.sent) {
                    val previous =
                        when (body.field) {
                            "continuousRunAnswerMinutes" -> OnboardingStep.EXPERIENCE

                            "axis", "targetDistanceMeters" -> OnboardingStep.RUN_ANSWER

                            "weeklyFrequency" -> OnboardingStep.GOAL

                            // experience와 알 수 없는 field는 처음부터 확인한다. 알려진 field는 T051과 같은 화면으로 돌아간다.
                            else -> null
                        }
                    dao.upsert(requireNotNull(current).copy(lastSavedStep = previous, completedAt = null))
                }
                deleteLegacyRejections(db, queued)
                return
            }
            require(body is OnboardingSyncAck.Accepted)
            require(body.progress.userId == userId.value)
            if (body.restored) {
                // 복원 중 저장도 포함해 ack 트랜잭션까지의 snapshot을 서버 값으로 대체한다.
                queued.forEach { db.outboxDao().delete(it.mutationId) }
            } else if (body.progress.completedAt != null) {
                deleteLegacyRejections(db, queued)
            }
            val hasNewer = !body.restored && queued.any { body.progress.completedAt == null || it.lastError !in COMPLETION_REJECTIONS }
            val entity = if (hasNewer && current != null) current else requireNotNull(body.progress.toDomain()).toEntity(current)
            dao.upsert(
                entity.copy(
                    revision = body.progress.revision,
                    updatedAt = body.progress.updatedAt,
                    changeSeq = body.progress.changeSeq ?: entity.changeSeq,
                ),
            )
        }

        /** 이전 버전이 남긴 완료 거절 행도 복구 처리와 함께 정리한다. */
        private suspend fun deleteLegacyRejections(
            db: LearnRunDatabase,
            rows: List<OutboxEntity>,
        ) {
            rows.filter { it.lastError in COMPLETION_REJECTIONS }.forEach { db.outboxDao().delete(it.mutationId) }
        }

        companion object {
            const val TYPE = "ONBOARDING_PROGRESS"
            private val COMPLETION_ERRORS = setOf("ONBOARDING_INCOMPLETE", "GOAL_AXIS_UNAVAILABLE")
            private val COMPLETION_REJECTIONS = COMPLETION_ERRORS.map { "REJECTED:$it" }.toSet()
        }
    }
