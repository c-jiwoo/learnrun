package com.learnrun.core.data.onboarding

import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.data.onboarding.remote.OnboardingApi
import com.learnrun.core.data.onboarding.remote.OnboardingProgressDto
import com.learnrun.core.data.onboarding.remote.OnboardingProgressMutationDto
import com.learnrun.core.data.sync.RegisteredMutation
import com.learnrun.core.data.sync.SyncOrderAnchor
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.onboarding.OnboardingStep
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import javax.inject.Inject

/** 서버에서 확인한 진행 상태. 충돌 복원 때는 요청을 준비할 때까지 쌓인 로컬 snapshot을 함께 정리한다. */
data class OnboardingSyncAck(
    val progress: OnboardingProgressDto,
    val superseded: Set<String> = emptySet(),
)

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
            val queued = db.outboxDao().listByEntity(userId.toString()).filter { it.kind == OutboxKind.REGISTERED && it.section == TYPE }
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
                    if (progress != null) Response.success(OnboardingSyncAck(progress)) else invalidResponse()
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
                            Response.success(OnboardingSyncAck(progress, queued.map { it.mutationId }.toSet()))
                        } else if (!restored.isSuccessful) {
                            Response.error(restored.errorBody() ?: "{}".toResponseBody(), restored.raw())
                        } else {
                            invalidResponse()
                        }
                    } else {
                        if (response.code() == 422 && error?.code in setOf("ONBOARDING_INCOMPLETE", "GOAL_AXIS_UNAVAILABLE")) {
                            val field =
                                error
                                    ?.details
                                    ?.get("field")
                                    ?.jsonPrimitive
                                    ?.content
                            db.withTransaction {
                                val current = db.onboardingProgressDao().get(userId.toString())
                                if (current?.completedAt != null) {
                                    val previous =
                                        when (field) {
                                            "experience" -> null
                                            "continuousRunAnswerMinutes" -> OnboardingStep.EXPERIENCE
                                            "weeklyFrequency" -> OnboardingStep.GOAL
                                            else -> OnboardingStep.RUN_ANSWER
                                        }
                                    db.onboardingProgressDao().upsert(current.copy(lastSavedStep = previous, completedAt = null))
                                }
                            }
                        }
                        Response.error(errorText.toResponseBody(), response.raw())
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
            require(body.progress.userId == userId.value)
            val dao = db.onboardingProgressDao()
            body.superseded.forEach { db.outboxDao().delete(it) }
            val current = dao.get(userId.toString())
            val hasNewer = db.outboxDao().listByEntity(userId.toString()).any { it.kind == OutboxKind.REGISTERED && it.section == TYPE }
            val entity = if (hasNewer && current != null) current else requireNotNull(body.progress.toDomain()).toEntity(current)
            dao.upsert(
                entity.copy(
                    revision = body.progress.revision,
                    updatedAt = body.progress.updatedAt,
                    changeSeq = body.progress.changeSeq ?: entity.changeSeq,
                ),
            )
        }

        companion object {
            const val TYPE = "ONBOARDING_PROGRESS"
        }
    }
