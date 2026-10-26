@file:UseSerializers(InstantSerializer::class, UuidSerializer::class, LocalDateSerializer::class, LocalTimeSerializer::class)

package com.learnrun.core.data.engagement

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.InstantSerializer
import com.learnrun.core.data.network.dto.LocalDateSerializer
import com.learnrun.core.data.network.dto.LocalTimeSerializer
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
import retrofit2.http.Query
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/**
 * 012 contracts/openapi.yaml 1.1.0 앱 endpoint. 001 FoundationApi처럼 상태 코드를 호출한 쪽이 판단하도록 [Response]로 받는다.
 * XP는 서버가 확정하므로 올리는 endpoint가 없다. fake flavor는 FakeEngagementApi로 구현한다.
 */
interface EngagementApi {
    /** 누적 XP·최고 연속 기록·알림 설정. 앱 시작·복원 때 쓴다. */
    @GET("me/engagement")
    suspend fun getEngagement(): Response<EngagementSummaryDto>

    /** cursor 이후 확정된 XP 행. 001 listRuns와 같은 cursor 규칙. */
    @GET("me/xp-awards")
    suspend fun listXpAwards(
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int = PAGE_LIMIT,
    ): Response<XpAwardPageDto>

    @GET("me/streak-weeks")
    suspend fun listStreakWeeks(
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int = PAGE_LIMIT,
    ): Response<StreakWeekPageDto>

    /** 항목별 결과는 200 results에 있다. */
    @POST("me/engagement/streak-weeks:sync")
    suspend fun syncStreakWeeks(
        @Body body: StreakWeekBatchDto,
    ): Response<StreakWeekBatchResultDto>

    /** 저장한 적이 없으면 enabled=false·시간 null·요일 빈 목록·revision 0. */
    @GET("me/notification-settings")
    suspend fun getNotificationSettings(): Response<NotificationSettingsDto>

    /** 422 DAYS_REQUIRED·TIME_REQUIRED·DEVICE_REQUIRED. 저장한 기기가 알림 기기가 된다(FR-026). */
    @PUT("me/notification-settings")
    suspend fun putNotificationSettings(
        @Body body: NotificationSettingsPutDto,
    ): Response<NotificationSettingsDto>

    @POST("me/reminder-logs:sync")
    suspend fun syncReminderLogs(
        @Body body: ReminderLogBatchDto,
    ): Response<ReminderLogBatchResultDto>

    companion object {
        const val PAGE_LIMIT = 100

        fun create(
            baseUrl: String,
            client: OkHttpClient,
        ): EngagementApi =
            Retrofit
                .Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(NetworkJson.json.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(EngagementApi::class.java)
    }
}

/** enum 값은 알 수 없는 값도 보존하려고 String으로 받는다(NetworkJson 규칙). */
@Serializable
data class XpLineDto(
    val reason: String,
    val amount: Int,
)

@Serializable
data class XpAwardDto(
    val id: UUID,
    val runId: UUID,
    val runKind: String,
    val lines: List<XpLineDto>,
    val amount: Int,
    val belongingWeek: LocalDate,
    val ruleVersion: String,
    val earnedAt: Instant,
    val revision: Long,
    val updatedAt: Instant,
)

@Serializable
data class XpAwardPageDto(
    val items: List<XpAwardDto>,
    val nextCursor: String,
    val hasMore: Boolean,
)

@Serializable
data class StreakWeekDto(
    val weekStart: LocalDate,
    val weeklyFrequency: Int,
    val completedCount: Int,
    val success: Boolean?,
    val state: String,
    val zoneId: String,
    val closesAt: Instant,
    val evaluatedAt: Instant?,
)

@Serializable
data class StreakWeekStoredDto(
    val weekStart: LocalDate,
    val weeklyFrequency: Int,
    val completedCount: Int,
    val success: Boolean?,
    val state: String,
    val zoneId: String,
    val closesAt: Instant,
    val evaluatedAt: Instant?,
    val revision: Long,
    val updatedAt: Instant,
)

@Serializable
data class StreakWeekPageDto(
    val items: List<StreakWeekStoredDto>,
    val bestStreak: Int,
    val nextCursor: String,
    val hasMore: Boolean,
)

@Serializable
data class StreakWeekBatchDto(
    val mutationId: UUID,
    val weeks: List<StreakWeekDto>,
    val bestStreak: Int,
)

/** outcome: MERGED·UNCHANGED·FINAL_LOCKED·FREQUENCY_MISMATCH·RUNS_NOT_SYNCED. */
@Serializable
data class StreakWeekResultDto(
    val weekStart: LocalDate,
    val outcome: String,
    val stored: StreakWeekStoredDto?,
)

@Serializable
data class StreakWeekBatchResultDto(
    val results: List<StreakWeekResultDto>,
    val bestStreak: Int,
)

@Serializable
data class NotificationSettingsDto(
    val enabled: Boolean,
    val notificationTime: LocalTime?,
    val notificationDays: List<Int>,
    val notificationDeviceId: UUID?,
    val lastSentOn: LocalDate?,
    val revision: Long,
    val updatedAt: Instant,
)

/** 모든 키가 required라 null도 보낸다. */
@Serializable
data class NotificationSettingsPutDto(
    val mutationId: UUID,
    val enabled: Boolean,
    val notificationTime: LocalTime?,
    val notificationDays: List<Int>,
    val notificationDeviceId: UUID?,
)

@Serializable
data class ReminderLogDto(
    val deviceId: UUID,
    val localDate: LocalDate,
    val scheduledFor: Instant,
    val firedAt: Instant,
    val postedAt: Instant?,
    val outcome: String,
    val runKindShown: String?,
    val lookbackIncluded: Boolean,
    val exact: Boolean,
)

@Serializable
data class ReminderLogBatchDto(
    val mutationId: UUID,
    val logs: List<ReminderLogDto>,
)

@Serializable
data class ReminderLogBatchResultDto(
    val accepted: Int,
    val lastSentOn: LocalDate?,
)

@Serializable
data class EngagementSummaryDto(
    val xpTotal: Int,
    val bestStreak: Int,
    val settings: NotificationSettingsDto,
)
