package com.learnrun.app.settings

import com.learnrun.core.domain.model.Axis
import java.time.DayOfWeek
import java.time.LocalTime

/**
 * 설정 메인 카드와 행에 보이는 요약 값. null이면 아직 읽지 못했거나 값을 만드는 저장소가 없는 것이라 화면은 그 자리를 비운다.
 * 지형 이름은 [stage]로 정한다.
 */
data class SettingsSummary(
    val nickname: String? = null,
    val stage: Int? = null,
    val totalXp: Int? = null,
    // 목표 종류. 시간·거리·기록 목표는 값이 없으면 "목표 없음"으로 보인다. null이면 [goalMinutes]만 본다.
    val goalAxis: Axis? = null,
    val goalMinutes: Int? = null,
    // 거리 목표의 거리, 기록 줄이기의 목표 거리.
    val goalDistanceMeters: Double? = null,
    // 체중 줄이기 목표면 true. [targetWeightKg]가 있으면 "체중 줄이기 · 목표 OOkg"로 보인다.
    val weightLoss: Boolean = false,
    val targetWeightKg: Double? = null,
    val weeklyFrequency: Int? = null,
    val reminder: RunReminderSettings? = null,
    val watchConnected: Boolean? = null,
    val healthConnectOn: Boolean? = null,
    val allPermissionsGranted: Boolean? = null,
    val batteryExempt: Boolean? = null,
    val grantedConsents: Int? = null,
    // 018 주간 리포트 알림 켜짐(프로필 값)과 알림 권한이 없어 받을 수 없는지. null이면 아직 읽지 못했다.
    val weeklyReportOn: Boolean? = null,
    val weeklyReportBlocked: Boolean? = null,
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
            reminder = reminderOff,
            watchConnected = false,
            healthConnectOn = false,
            allPermissionsGranted = true,
            batteryExempt = true,
            grantedConsents = 1,
        )
}
