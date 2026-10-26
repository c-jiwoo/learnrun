package com.learnrun.core.data.engagement

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.ErrorBodyDto
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.SystemClock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.time.LocalDate
import java.util.UUID

/**
 * 서버 없이 012 앱 endpoint 계약대로 답하는 fake(fake flavor 전용, 운영 빌드에 들어가지 않는다).
 * - XP는 서버가 확정하는 값이라 fake는 run을 모른다. run 동기화를 흉내 내는 쪽이 [confirmAward]로 확정 행을 넣는다.
 * - 주 결과는 success OR·completedCount max·state max로 합치고 FINAL 주는 바꾸지 않는다. fake는 run 검증(RUNS_NOT_SYNCED)을 하지 않는다.
 * - 알림 설정은 켜는데 시간·요일·기기가 없으면 422, 저장한 기기가 알림 기기가 된다(FR-026).
 * - [saveFromOtherDevice]는 debug 메뉴 "다른 기기에서 저장"이다. 서버 설정의 알림 기기를 다른 값으로 바꾼다.
 */
class FakeEngagementApi(
    private val clock: Clock = SystemClock,
) : EngagementApi {
    private val lock = Any()
    private val awards = mutableListOf<XpAwardDto>()
    private val weeks = linkedMapOf<LocalDate, StreakWeekStoredDto>()
    private val weekOrder = mutableListOf<LocalDate>()
    private var best = 0
    private var settings: NotificationSettingsDto? = null
    private val logKeys = mutableSetOf<String>()
    private val settingMutations = mutableMapOf<UUID, NotificationSettingsDto>()

    /** run 동기화를 흉내 낸 쪽이 확정 행을 넣는다. 같은 runId는 한 번만 들어간다(FR-004). */
    fun confirmAward(award: XpAwardDto) {
        synchronized(lock) {
            if (awards.none { it.runId == award.runId }) awards += award
        }
    }

    fun saveFromOtherDevice(otherDeviceId: UUID = UUID.randomUUID()) {
        synchronized(lock) {
            val current = settings ?: defaultSettings()
            settings = current.copy(notificationDeviceId = otherDeviceId, revision = current.revision + 1, updatedAt = clock.now())
        }
    }

    override suspend fun getEngagement(): Response<EngagementSummaryDto> =
        synchronized(lock) {
            Response.success(EngagementSummaryDto(awards.sumOf { it.amount }, best, settings ?: defaultSettings()))
        }

    override suspend fun listXpAwards(
        cursor: String?,
        limit: Int,
    ): Response<XpAwardPageDto> =
        synchronized(lock) {
            val from = cursor?.toIntOrNull() ?: 0
            val page = awards.drop(from).take(limit)
            val next = from + page.size
            Response.success(XpAwardPageDto(page, next.toString(), next < awards.size))
        }

    override suspend fun listStreakWeeks(
        cursor: String?,
        limit: Int,
    ): Response<StreakWeekPageDto> =
        synchronized(lock) {
            val from = cursor?.toIntOrNull() ?: 0
            val page = weekOrder.drop(from).take(limit).map { weeks.getValue(it) }
            val next = from + page.size
            Response.success(StreakWeekPageDto(page, best, next.toString(), next < weekOrder.size))
        }

    override suspend fun syncStreakWeeks(body: StreakWeekBatchDto): Response<StreakWeekBatchResultDto> =
        synchronized(lock) {
            val results =
                body.weeks.map { week ->
                    val stored = weeks[week.weekStart]
                    when {
                        stored == null -> {
                            StreakWeekResultDto(week.weekStart, MERGED, put(week.toStored(revision = 0)))
                        }

                        stored.state == FINAL -> {
                            StreakWeekResultDto(week.weekStart, FINAL_LOCKED, stored)
                        }

                        stored.weeklyFrequency != week.weeklyFrequency -> {
                            StreakWeekResultDto(week.weekStart, FREQUENCY_MISMATCH, stored)
                        }

                        else -> {
                            val merged =
                                stored.copy(
                                    completedCount = maxOf(stored.completedCount, week.completedCount),
                                    success = if (stored.success == true || week.success == true) true else stored.success ?: week.success,
                                    state = maxOf(stored.state, week.state, compareBy { STATE_ORDER.indexOf(it) }),
                                    evaluatedAt = stored.evaluatedAt ?: week.evaluatedAt,
                                )
                            if (merged == stored) {
                                StreakWeekResultDto(week.weekStart, UNCHANGED, stored)
                            } else {
                                StreakWeekResultDto(week.weekStart, MERGED, put(merged.copy(revision = stored.revision + 1)))
                            }
                        }
                    }
                }
            best = maxOf(best, body.bestStreak)
            Response.success(StreakWeekBatchResultDto(results, best))
        }

    override suspend fun getNotificationSettings(): Response<NotificationSettingsDto> =
        synchronized(lock) { Response.success(settings ?: defaultSettings()) }

    override suspend fun putNotificationSettings(body: NotificationSettingsPutDto): Response<NotificationSettingsDto> =
        synchronized(lock) {
            settingMutations[body.mutationId]?.let { return Response.success(it) }
            if (body.enabled) {
                if (body.notificationTime == null) return error(422, "TIME_REQUIRED")
                if (body.notificationDays.isEmpty()) return error(422, "DAYS_REQUIRED")
                if (body.notificationDeviceId == null) return error(422, "DEVICE_REQUIRED")
            }
            val current = settings ?: defaultSettings()
            val saved =
                current.copy(
                    enabled = body.enabled,
                    notificationTime = body.notificationTime,
                    notificationDays = body.notificationDays.distinct().sorted(),
                    notificationDeviceId = body.notificationDeviceId,
                    revision = current.revision + 1,
                    updatedAt = clock.now(),
                )
            settings = saved
            settingMutations[body.mutationId] = saved
            Response.success(saved)
        }

    override suspend fun syncReminderLogs(body: ReminderLogBatchDto): Response<ReminderLogBatchResultDto> =
        synchronized(lock) {
            var accepted = 0
            for (log in body.logs) {
                if (!logKeys.add("${log.deviceId}|${log.localDate}|${log.firedAt}")) continue
                accepted++
                if (log.outcome == SENT) {
                    val current = settings ?: defaultSettings()
                    val last = current.lastSentOn
                    if (last == null || log.localDate.isAfter(last)) settings = current.copy(lastSentOn = log.localDate)
                }
            }
            Response.success(ReminderLogBatchResultDto(accepted, settings?.lastSentOn))
        }

    private fun put(week: StreakWeekStoredDto): StreakWeekStoredDto {
        weeks[week.weekStart] = week
        weekOrder.remove(week.weekStart)
        weekOrder += week.weekStart
        return week
    }

    private fun StreakWeekDto.toStored(revision: Long) =
        StreakWeekStoredDto(
            weekStart,
            weeklyFrequency,
            completedCount,
            success,
            state,
            zoneId,
            closesAt,
            evaluatedAt,
            revision,
            clock.now(),
        )

    private fun defaultSettings() = NotificationSettingsDto(false, null, emptyList(), null, null, 0, clock.now())

    private fun <T> error(
        code: Int,
        errorCode: String,
    ): Response<T> {
        val dto = ErrorDto(ErrorBodyDto(errorCode, errorCode.lowercase().replace('_', ' '), "fake-${UUID.randomUUID()}"))
        val raw =
            okhttp3.Response
                .Builder()
                .code(code)
                .message(errorCode)
                .protocol(Protocol.HTTP_1_1)
                .request(Request.Builder().url("http://fake.learnrun/api/v1/").build())
                .build()
        return Response.error(NetworkJson.json.encodeToString(ErrorDto.serializer(), dto).toResponseBody(JSON), raw)
    }

    private companion object {
        val JSON = "application/json".toMediaType()
        const val MERGED = "MERGED"
        const val UNCHANGED = "UNCHANGED"
        const val FINAL_LOCKED = "FINAL_LOCKED"
        const val FREQUENCY_MISMATCH = "FREQUENCY_MISMATCH"
        const val FINAL = "FINAL"
        const val SENT = "SENT"
        val STATE_ORDER = listOf("OPEN", "EVALUATED", "FINAL")
    }
}
