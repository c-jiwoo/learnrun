package com.learnrun.core.domain.port

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.Sex
import com.learnrun.core.domain.model.UserProfile
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalTime

/** 즉시 적용 필드와 월요일 적용 예약을 나눈다(data-model 2·3절). */
interface ProfileRepository {
    fun observe(): Flow<UserProfile>

    suspend fun patch(patch: ProfilePatch): DomainResult<UserProfile>

    /** 대기 중인 같은 항목 예약은 취소하고 새 예약을 만든다. */
    suspend fun reserveChange(input: GoalChangeInput): DomainResult<GoalChangeReservation>

    suspend fun cancelChange(id: Id): DomainResult<Unit>
}

/** PATCH 필드 값. [Keep]은 생략(유지), nullable 필드의 Set(null)은 삭제다. */
sealed interface Patch<out T> {
    data object Keep : Patch<Nothing>

    data class Set<out T>(
        val value: T,
    ) : Patch<T>
}

/** openapi ProfileFields. 스테이지 상태가 생긴 뒤 주간 빈도는 예약으로만 바꾼다(422 RESERVATION_REQUIRED). 축·목표는 바로 바꾼다. */
data class ProfilePatch(
    val nickname: Patch<String> = Patch.Keep,
    val experience: Patch<Experience?> = Patch.Keep,
    val continuousRunAnswerMinutes: Patch<Int?> = Patch.Keep,
    val axis: Patch<Axis?> = Patch.Keep,
    val targetDistanceMeters: Patch<Double?> = Patch.Keep,
    val goal: Patch<Goal?> = Patch.Keep,
    val weeklyFrequency: Patch<Int?> = Patch.Keep,
    val currentWeightKg: Patch<Double?> = Patch.Keep,
    val birthYear: Patch<Int?> = Patch.Keep,
    val defaultRunMode: Patch<RunMode> = Patch.Keep,
    val defaultPhonePosition: Patch<PhonePosition?> = Patch.Keep,
    val autoPause: Patch<Boolean> = Patch.Keep,
    val notificationTime: Patch<LocalTime?> = Patch.Keep,
    val notificationDays: Patch<kotlin.collections.Set<Int>> = Patch.Keep,
    val friendNotificationPublic: Patch<Boolean> = Patch.Keep,
    // 1.2.0(014). 질문 시각은 null로 되돌리지 않으므로 null을 받지 않는다.
    val friendNotificationReceive: Patch<Boolean> = Patch.Keep,
    val friendSharePromptedAt: Patch<Instant> = Patch.Keep,
    // 1.3.0. 신장·성별. null은 삭제다.
    val heightCm: Patch<Double?> = Patch.Keep,
    val sex: Patch<Sex?> = Patch.Keep,
    // 1.5.0(018). 주간 리포트 알림 받기. null을 받지 않는다.
    val weeklyReportNotificationReceive: Patch<Boolean> = Patch.Keep,
    // 013이 워치 연결·해제 때만 쓴다. 연결 이력이며 현재 연결 상태는 013 WatchStatusProvider가 준다.
    val watchConnected: Patch<Boolean> = Patch.Keep,
)

/** 목표 변경 예약 입력. field는 [newValue]에서 정해진다. */
data class GoalChangeInput(
    val newValue: GoalChangeValue,
)
