package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.LocalTime

// 012가 내놓는 port(contracts/android-interfaces.md). 구현은 core:data, 화면은 feature:engagement다.

/** XP 적립 기록 조회. 009 결과 "+N XP", 004 홈·011 상단 누적 XP가 같은 값을 읽는다(FR-005). */
interface XpRepository {
    fun observeRunAward(runId: Id): Flow<XpAward?>

    /** 현재 계정의 적립 합. 행이 없으면 0. */
    fun observeTotal(): Flow<Int>

    /** [week]가 null이면 전체. */
    fun observeAwards(week: LocalDate?): Flow<List<XpAward>>
}

/** 연속 기록. 판정은 [evaluateNow]가 하고 조회는 계산된 값만 읽는다. */
interface StreakRepository {
    fun observe(): Flow<StreakSummary>

    suspend fun evaluateNow(reason: EvaluateReason)

    /** 홈 목표 달성 카드를 그린 주를 남긴다. 같은 주에는 다시 띄우지 않는다(FR-025). */
    suspend fun markGoalCardShown(week: LocalDate)
}

/**
 * 알림 설정. 시간·요일은 001 profile, 켜짐·알림 기기는 012 표에 한 번에 저장한다(research R12).
 * 001 ProfileRepository.patch로 알림 필드를 바꾸지 않는다.
 */
interface NotificationSettingsRepository {
    fun observe(): Flow<NotificationSettingsView>

    /**
     * 켜려면 시간과 요일 1개 이상이 필요하다(FR-021). 없으면 Validation(DAYS_REQUIRED·TIME_REQUIRED)으로 저장하지 않는다.
     * 저장한 기기가 알림 기기가 된다(FR-026). [days]는 ISO 요일 1~7이다.
     */
    suspend fun save(
        enabled: Boolean,
        time: LocalTime?,
        days: Set<Int>,
    ): DomainResult<Unit>

    /** 서버 설정을 받아 이 기기가 알림 기기가 아니면 예약을 지운다(FR-026). */
    suspend fun refreshFromServer(): DomainResult<Unit>
}

enum class RescheduleReason {
    SETTINGS_SAVED,
    BOOT,
    TIME_CHANGED,
    ZONE_CHANGED,
    PACKAGE_REPLACED,
    EXACT_ALARM_PERMISSION_CHANGED,
    APP_FOREGROUND,
    ALARM_FIRED,
    SETTINGS_REFRESHED,
}

/** 이 기기의 AlarmManager 예약. 계정당 PendingIntent 하나만 둔다. */
interface ReminderScheduler {
    suspend fun reschedule(reason: RescheduleReason)

    suspend fun cancelAll()
}

/** 설정 저장 실패 코드(contracts/openapi.yaml). */
object EngagementValidationCodes {
    const val DAYS_REQUIRED = "DAYS_REQUIRED"
    const val TIME_REQUIRED = "TIME_REQUIRED"
}
