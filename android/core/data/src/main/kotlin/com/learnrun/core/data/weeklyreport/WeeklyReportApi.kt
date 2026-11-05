@file:UseSerializers(InstantSerializer::class, UuidSerializer::class, LocalDateSerializer::class)

package com.learnrun.core.data.weeklyreport

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.InstantSerializer
import com.learnrun.core.data.network.dto.LocalDateSerializer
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
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/**
 * 018 contracts/openapi.yaml `/me/weekly-reports`. 상태 코드는 호출한 쪽이 판단하도록 [Response]로 받는다. 응답에 입력 요약은 없다.
 * fake flavor는 FakeWeeklyReportApi로 구현한다.
 */
interface WeeklyReportApi {
    /** cursor 이후 바뀐 리포트. 010 listFeedbackChanges와 같은 cursor 규칙이다. */
    @GET("me/weekly-reports")
    suspend fun listWeeklyReportChanges(
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int = PAGE_LIMIT,
    ): Response<WeeklyReportPageDto>

    /** 푸시로 열었는데 Room에 없을 때. 없으면 404 WEEKLY_REPORT_NOT_FOUND. */
    @GET("me/weekly-reports/{weekStart}")
    suspend fun getWeeklyReport(
        @Path("weekStart") weekStart: LocalDate,
    ): Response<WeeklyReportViewDto>

    /** outbox로 보낸다. 처음 받은 readAt만 유지한다. 리포트가 없으면 404 WEEKLY_REPORT_NOT_FOUND. */
    @PUT("me/weekly-reports/{weekStart}/read")
    suspend fun putWeeklyReportRead(
        @Path("weekStart") weekStart: LocalDate,
        @Body body: WeeklyReportReadPutDto,
    ): Response<WeeklyReportViewDto>

    companion object {
        const val PAGE_LIMIT = 100
        const val NOT_FOUND = "WEEKLY_REPORT_NOT_FOUND"

        fun create(
            baseUrl: String,
            client: OkHttpClient,
        ): WeeklyReportApi =
            Retrofit
                .Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(NetworkJson.json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(WeeklyReportApi::class.java)
    }
}

/** openapi WeeklyReportView. aiStatus·역할·종류는 알 수 없는 값도 보존하려고 String으로 받는다(NetworkJson 규칙). */
@Serializable
data class WeeklyReportViewDto(
    val weekStart: LocalDate,
    val summary: WeeklySummaryDto,
    val picks: List<WeeklyPickDto>,
    val aiStatus: String,
    val aiSections: WeeklyAiSectionsDto?,
    val aggregatedAt: Instant,
    val hasLaterRuns: Boolean,
    val readAt: Instant?,
    val revision: Long,
    val updatedAt: Instant,
)

@Serializable
data class WeeklySummaryDto(
    val runCount: Int,
    val distanceMeters: Double,
    val movingMs: Long,
    val goal: WeeklyGoalDto,
    val previous: WeeklyPreviousDto?,
)

@Serializable
data class WeeklyGoalDto(
    val status: String,
    val completed: Int?,
    val target: Int?,
)

@Serializable
data class WeeklyPreviousDto(
    val runCount: Int,
    val distanceMeters: Double,
    val movingMs: Long,
)

@Serializable
data class WeeklyPickDto(
    val role: String,
    val runId: UUID,
    val localDate: LocalDate,
    val kind: String,
    val distanceMeters: Double,
    val verdict: String,
)

@Serializable
data class WeeklyAiSectionsDto(
    val summary: List<String>,
    val picks: WeeklyAiPicksDto?,
    val trends: List<String>,
    val plan: List<String>,
)

@Serializable
data class WeeklyAiPicksDto(
    val best: List<String>,
    val worst: List<String>? = null,
)

@Serializable
data class WeeklyReportPageDto(
    val items: List<WeeklyReportViewDto>,
    val nextCursor: String,
    val hasMore: Boolean,
)

/** openapi putWeeklyReportRead 본문. */
@Serializable
data class WeeklyReportReadPutDto(
    val mutationId: UUID,
    val readAt: Instant,
)
