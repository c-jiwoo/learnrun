package com.learnrun.app.settings

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 설정 메인 카드와 행에 보이는 요약 값. 값을 만드는 spec이 생기기 전에는 [SettingsDemo] 값을 쓴다. */
data class SettingsSummary(
    val nickname: String,
    val zoneName: String,
    val stage: Int,
    val totalXp: Int,
    val goalMinutes: Int,
    val weeklyFrequency: Int,
    val lastMeasuredOn: LocalDate?,
    val reminder: RunReminderSettings,
    val watchConnected: Boolean,
    val healthConnectOn: Boolean,
    val allPermissionsGranted: Boolean,
    val batteryExempt: Boolean,
    val grantedConsents: Int,
)

/** 달리기 알림 설정. [permissionGranted]는 휴대폰 알림 권한이다. */
data class RunReminderSettings(
    val enabled: Boolean,
    val time: LocalTime,
    val days: Set<DayOfWeek>,
    val permissionGranted: Boolean = true,
)

// 테스트용 값. 012(XP·알림)·013(워치·체중) spec이 실제 데이터를 만들면 지운다.
object SettingsDemo {
    const val APP_VERSION = "1.0.0"

    val reminderOff = RunReminderSettings(enabled = false, time = LocalTime.of(7, 0), days = emptySet())
    val reminderOn =
        RunReminderSettings(
            enabled = true,
            time = LocalTime.of(7, 0),
            days = setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY, DayOfWeek.SATURDAY),
        )
    val reminderDenied = reminderOn.copy(permissionGranted = false)

    /** 알림 미리보기 기준 시각. 목요일 아침이라 오늘 오전 7시가 다음 알림이다. */
    val now: LocalDateTime = LocalDateTime.of(2026, 10, 22, 6, 0)

    // 알림 미리보기 둘째 줄의 한 달 전 거리(km).
    const val MONTH_AGO_KM = 2.1

    val summary =
        SettingsSummary(
            nickname = "지현",
            zoneName = "강변",
            stage = 5,
            totalXp = 1_240,
            goalMinutes = 40,
            weeklyFrequency = 3,
            lastMeasuredOn = LocalDate.of(2026, 9, 30),
            reminder = reminderOff,
            watchConnected = false,
            healthConnectOn = false,
            allPermissionsGranted = true,
            batteryExempt = true,
            grantedConsents = 1,
        )
}
