package com.learnrun.app.settings

import com.learnrun.core.domain.watch.WatchStatus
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
    // 운동 목표(002 FR-028·029). null이면 아직 프로필을 읽지 못해 행 값을 비운다.
    val goal: GoalSummary? = null,
    val weeklyFrequency: Int? = null,
    val reminder: RunReminderSettings? = null,
    // 워치 화면과 같은 연결 상태(005·013). null이면 아직 읽지 못했다.
    val watchStatus: WatchStatus? = null,
    val allPermissionsGranted: Boolean? = null,
    val batteryExempt: Boolean? = null,
    val grantedConsents: Int? = null,
    // 018 주간 리포트 알림 켜짐(프로필 값)과 알림 권한이 없어 받을 수 없는지. null이면 아직 읽지 못했다.
    val weeklyReportOn: Boolean? = null,
    val weeklyReportBlocked: Boolean? = null,
    // 019 FR-019 본인 프로필 사진. 없거나 아직 받지 못했으면 첫 글자 아바타를 그린다.
    val avatar: SettingsAvatar? = null,
)

/** 계정 카드에 그릴 프로필 사진. 같은 주소면 같은 사진이라 [url]로만 비교한다. */
class SettingsAvatar(
    val url: String,
    val bytes: ByteArray,
) {
    override fun equals(other: Any?): Boolean = other is SettingsAvatar && other.url == url

    override fun hashCode(): Int = url.hashCode()
}

/**
 * 설정 메인 운동 목표 행 값. 프로필 목표를 시간 고정·거리 고정 두 종류로 맞춘 것이다(002 Session 2026-11-09).
 * 시간 고정은 [fixedMinutes]분과 최종 목표 거리 [finalDistanceMeters], 거리 고정은 [fixedDistanceMeters]와 최종 목표 기록 [finalTimeMs]를 쓴다.
 * 고정값이 비어 있으면 기본값(30분·5km)을 채워 둔다(FR-028).
 */
sealed interface GoalSummary {
    data class FixedDuration(
        val fixedMinutes: Int,
        val finalDistanceMeters: Double? = null,
    ) : GoalSummary

    data class FixedDistance(
        val fixedDistanceMeters: Double,
        val finalTimeMs: Long? = null,
    ) : GoalSummary
}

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
            goal = GoalSummary.FixedDuration(fixedMinutes = 40),
            weeklyFrequency = 3,
            reminder = reminderOff,
            watchStatus = WatchStatus.NOT_PAIRED,
            allPermissionsGranted = true,
            batteryExempt = true,
            grantedConsents = 1,
        )
}
