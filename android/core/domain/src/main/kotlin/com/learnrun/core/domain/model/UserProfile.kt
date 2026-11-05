package com.learnrun.core.domain.model

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.validated
import java.time.Instant
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.round

enum class Experience {
    NEW,
    PAST,
    CURRENT,
}

/** 성별. 프로필의 null은 아직 묻지 않음, [UNSPECIFIED]는 "선택 안 함"을 고른 것이다. */
enum class Sex {
    MALE,
    FEMALE,
    UNSPECIFIED,
}

/** 사용자 프로필(data-model 2절). 축·목표·주간 빈도는 활성화 뒤 [GoalChangeReservation]으로만 바꾼다. */
data class UserProfile(
    val userId: Id,
    val experience: Experience?,
    val continuousRunAnswerMinutes: Int?,
    val axis: Axis?,
    val targetDistanceMeters: Double?,
    val goal: Goal?,
    val weeklyFrequency: Int?,
    val currentWeightKg: Double?,
    val birthYear: Int?,
    val defaultRunMode: RunMode,
    // 1.1.0부터 nullable. 첫 사용자는 null이고 출발에 성공하면 005가 채운다.
    val defaultPhonePosition: PhonePosition?,
    val autoPause: Boolean,
    val notificationTime: LocalTime?,
    val notificationDays: Set<Int>,
    val watchConnected: Boolean,
    val friendNotificationPublic: Boolean,
    // 1.2.0(014). "친구 달리기 알림 받기"와 첫 친구 질문에 답한 시각. 한 번 채운 시각은 null로 되돌리지 않는다.
    val friendNotificationReceive: Boolean = true,
    val friendSharePromptedAt: Instant? = null,
    // 1.3.0. 신장(cm, 0.1 단위)과 성별. 둘 다 선택값이다.
    val heightCm: Double? = null,
    val sex: Sex? = null,
    // 1.5.0(018). "주간 리포트 알림". 012 알림 설정과 따로 둔다.
    val weeklyReportNotificationReceive: Boolean = true,
) {
    fun validate(currentYear: Int): DomainResult<UserProfile> =
        validated {
            atLeast(continuousRunAnswerMinutes, 0, "continuousRunAnswerMinutes")
            number(targetDistanceMeters, "targetDistanceMeters", exclusiveMin = 0.0)
            goal?.let { nested("goal", it.validate()) }
            if (axis == Axis.RECORD) required(targetDistanceMeters, "targetDistanceMeters")
            if (goal != null) {
                check(goal.axis == axis, "goal.axis", ValidationCodes.MISMATCH)
                if (axis == Axis.RECORD) check(goal.distanceMeters == targetDistanceMeters, "goal.distanceMeters", ValidationCodes.MISMATCH)
            }
            inRange(weeklyFrequency, WEEKLY_FREQUENCY, "weeklyFrequency")
            number(currentWeightKg, "currentWeightKg", exclusiveMin = 0.0)
            number(heightCm, "heightCm", range = HEIGHT_CM)
            if (heightCm != null && heightCm.isFinite()) check(isTenth(heightCm), "heightCm", ValidationCodes.INVALID_FORMAT)
            inRange(birthYear, 1..currentYear, "birthYear")
            notificationDays.forEach { inRange(it, ISO_DAYS, "notificationDays") }
            // 알림을 고르면 시간과 요일을 함께 저장한다.
            if (notificationTime != null) check(notificationDays.isNotEmpty(), "notificationDays", ValidationCodes.REQUIRED)
            if (notificationDays.isNotEmpty()) required(notificationTime, "notificationTime")
        }

    companion object {
        /** 주간 빈도 범위(002 FR-014). 2026-11-03에 2~5에서 1~7로 넓혔다(계약 1.4.0). */
        val WEEKLY_FREQUENCY = 1..7
        private val ISO_DAYS = 1..7

        /** 신장 범위(cm). 초안 값이며 서버 ProfileService와 같다. */
        val HEIGHT_CM = 100.0..250.0

        // 0.1 단위인지 본다. 부동소수 오차는 허용한다.
        private fun isTenth(value: Double): Boolean = abs(value * 10 - round(value * 10)) < 1e-6

        /** 가입 직후 초기값(data-model 2절). */
        fun initial(userId: Id): UserProfile =
            UserProfile(
                userId = userId,
                experience = null,
                continuousRunAnswerMinutes = null,
                axis = null,
                targetDistanceMeters = null,
                goal = null,
                weeklyFrequency = null,
                currentWeightKg = null,
                birthYear = null,
                defaultRunMode = RunMode.PHONE,
                defaultPhonePosition = null,
                autoPause = true,
                notificationTime = null,
                notificationDays = emptySet(),
                watchConnected = false,
                friendNotificationPublic = false,
                friendNotificationReceive = true,
                friendSharePromptedAt = null,
                heightCm = null,
                sex = null,
            )
    }
}
