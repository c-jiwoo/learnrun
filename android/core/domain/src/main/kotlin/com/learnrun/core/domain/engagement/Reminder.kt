package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.RunKindOfDay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * 알림 설정(012 data-model 4절). 시간·요일은 001 profile 값을 그대로 읽어 붙인 것이다.
 * [days]는 ISO 요일 1(월)~7(일)이다. [notificationDeviceId]는 마지막으로 저장한 기기다(FR-026).
 */
data class NotificationSettings(
    val userId: Id,
    val enabled: Boolean,
    val time: LocalTime?,
    val days: Set<Int>,
    val notificationDeviceId: Id?,
    val lastSentOn: LocalDate?,
)

/** 설정 화면 안내와 예약하지 않은 이유(012 data-model 5절). */
enum class ReminderBlockedReason {
    DISABLED,
    NO_DAYS,
    NO_PERMISSION,
    NOT_NOTIFICATION_DEVICE,
    NO_STAGE,
    WEEK_DONE,
}

/** 이 기기의 예약 상태. Room 전용. */
data class ReminderSchedule(
    val userId: Id,
    val scheduledFor: Instant?,
    val zoneId: ZoneId,
    val exact: Boolean,
    val nextDisplayAt: Instant?,
    val blockedReason: ReminderBlockedReason?,
)

/** 알람이 울렸을 때 처음 걸린 사유(research R10 순서). */
enum class ReminderOutcome {
    SENT,
    SKIPPED_NOT_ACTIVE,
    SKIPPED_NOT_SELECTED_DAY,
    MISSED_LATE,
    SKIPPED_NO_PERMISSION,
    SKIPPED_NO_STAGE,
    SKIPPED_ALREADY_SENT,
    SKIPPED_RAN_TODAY,
    SKIPPED_WEEK_DONE,
}

/** 알람이 울릴 때마다 남기는 한 행(012 data-model 6절). 거리·건강 수치는 넣지 않는다. */
data class ReminderLog(
    val userId: Id,
    val deviceId: Id,
    val localDate: LocalDate,
    val scheduledFor: Instant,
    val firedAt: Instant,
    val postedAt: Instant?,
    val outcome: ReminderOutcome,
    val runKindShown: RunKindOfDay?,
    val lookbackIncluded: Boolean,
    val exact: Boolean,
)

/** 한 달 전 같은 날짜의 돌아보기(012 data-model 7절). 저장하지 않는다. 기록 상세로 가는 경로는 없다(FR-018). */
data class LookbackItem(
    val baseDate: LocalDate,
    val runIds: List<Id>,
    val totalDistanceMeters: Double,
    val totalMovingMs: Long,
    val text: String,
)

/** 설정 화면 "이렇게 와요" 미리보기(012 data-model 9절, FR-021). */
data class ReminderPreview(
    val fireDate: LocalDate,
    val fireTime: LocalTime,
    val title: String,
    val body: String?,
)

/** 설정 화면이 읽는 값(contracts/android-interfaces.md). */
data class NotificationSettingsView(
    val enabled: Boolean,
    val time: LocalTime?,
    val days: Set<Int>,
    val isThisDeviceNotificationDevice: Boolean,
    val nextAt: ZonedDateTime?,
    val blockedReason: ReminderBlockedReason?,
    val exactAlarmAllowed: Boolean,
    val preview: ReminderPreview?,
)
