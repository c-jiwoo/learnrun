@file:UseSerializers(InstantSerializer::class, UuidSerializer::class)

package com.learnrun.core.data.feedback

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.InstantSerializer
import com.learnrun.core.data.network.dto.UuidSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import java.time.Instant
import java.util.UUID

/**
 * 010 contracts/openapi.yaml 앱 endpoint. 001 [com.learnrun.core.data.network.FoundationApi]처럼 상태 코드를 호출한 쪽이
 * 판단하도록 [Response]로 받는다. 앱은 runId만 보내고 입력 요약은 받지 않는다. fake flavor는 FakeFeedbackApi로 구현한다.
 */
interface FeedbackApi {
    /** 결과 화면이 떠 있는 동안 1초 간격으로 부른다. 요청 행이 없으면(run 미반영 포함) 404 FEEDBACK_NOT_FOUND. */
    @GET("me/runs/{runId}/feedback")
    suspend fun getRunFeedback(
        @Path("runId") runId: UUID,
    ): Response<FeedbackViewDto>

    /** 서버 trigger가 빠졌을 때만 쓰는 멱등 보강. 200 기존 요청, 202 새 요청, 409 REPORT_NOT_SYNCED, 422 NOT_APPLICABLE. */
    @POST("me/runs/{runId}/feedback")
    suspend fun ensureRunFeedback(
        @Path("runId") runId: UUID,
    ): Response<FeedbackViewDto>

    /** outbox로 보낸다. 필드별로 처음 받은 non-null 값을 유지한다. 409 FEEDBACK_NOT_READY면 outbox가 다시 보낸다. */
    @PUT("me/runs/{runId}/feedback/reaction")
    suspend fun putFeedbackReaction(
        @Path("runId") runId: UUID,
        @Body body: FeedbackReactionPutDto,
    ): Response<FeedbackReactionDto>

    /** cursor 이후 바뀐 결과. 001 listRuns와 같은 cursor 규칙(410 CURSOR_EXPIRED). */
    @GET("me/feedback")
    suspend fun listFeedbackChanges(
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int = PAGE_LIMIT,
    ): Response<FeedbackPageDto>

    companion object {
        const val PAGE_LIMIT = 100

        fun create(
            baseUrl: String,
            client: OkHttpClient,
        ): FeedbackApi =
            Retrofit
                .Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(NetworkJson.json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(FeedbackApi::class.java)
    }
}

/**
 * openapi FeedbackView. status는 알 수 없는 값도 보존하려고 String으로 받는다(NetworkJson 규칙).
 *
 * @property displayOnResult 서버 보조 지표(생성 지연 15초 이내). 결과 화면 표시는 앱이 결과 화면 진입 시각으로 판단한다.
 */
@Serializable
data class FeedbackViewDto(
    val runId: UUID,
    val status: String,
    val sentences: List<String>,
    val displayOnResult: Boolean,
    val requestedAt: Instant?,
    val generatedAt: Instant?,
    val revision: Long,
    val updatedAt: Instant,
)

@Serializable
data class FeedbackPageDto(
    val items: List<FeedbackViewDto>,
    val nextCursor: String,
    val hasMore: Boolean,
)

/** openapi FeedbackReactionPut. 모든 키가 required라 null도 보낸다. */
@Serializable
data class FeedbackReactionPutDto(
    val mutationId: UUID,
    val resultOpenedAt: Instant?,
    val shownOnResultAt: Instant?,
    val helpfulAt: Instant?,
)

@Serializable
data class FeedbackReactionDto(
    val runId: UUID,
    val resultOpenedAt: Instant?,
    val shownOnResultAt: Instant?,
    val helpfulAt: Instant?,
)
