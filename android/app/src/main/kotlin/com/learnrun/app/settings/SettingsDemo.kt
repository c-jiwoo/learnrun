package com.learnrun.app.settings

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/**
 * 설정 메인 카드와 행에 보이는 요약 값. null이면 아직 읽지 못했거나 값을 만드는 저장소가 없는 것이라 화면은 그 자리를 비운다.
 * 지형 이름은 [stage]로 정한다.
 */
data class SettingsSummary(
    val nickname: String? = null,
    val stage: Int? = null,
    val totalXp: Int? = null,
    val goalMinutes: Int? = null,
    // 체중 줄이기 목표면 true. [targetWeightKg]가 있으면 "체중 줄이기 · 목표 OOkg"로 보인다.
    val weightLoss: Boolean = false,
    val targetWeightKg: Double? = null,
    val weeklyFrequency: Int? = null,
    val lastMeasuredOn: LocalDate? = null,
    val reminder: RunReminderSettings? = null,
    val watchConnected: Boolean? = null,
    val healthConnectOn: Boolean? = null,
    val allPermissionsGranted: Boolean? = null,
    val batteryExempt: Boolean? = null,
    val grantedConsents: Int? = null,
)

/** 달리기 알림 설정(012). [time]은 아직 고르지 않았으면 null이다. */
data class RunReminderSettings(
    val enabled: Boolean,
    val time: LocalTime?,
    val days: Set<DayOfWeek>,
)

// debug 화면 갤러리 전용 값. 실제 설정 화면은 SettingsSummaryViewModel이 만든 값만 보여 준다.
object SettingsDemo {
    const val APP_VERSION = "1.0.0"

    val reminderOff = RunReminderSettings(enabled = false, time = LocalTime.of(7, 0), days = emptySet())

    val summary =
        SettingsSummary(
            nickname = "지현",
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
