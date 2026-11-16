package com.learnrun.core.domain.onboarding

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.UserProfile

/**
 * 002 초안 값(research R13). 서버 GoalInputPolicy도 같은 값을 쓴다.
 * 값을 바꿀 때는 spec 개정 → 이 상수 → OnboardingFixtures 순서로 고친다.
 */
object OnboardingRules {
    /** 맞춤 질문 답을 구간 하한(분)으로 저장한다(research R2). UNKNOWN은 5분 미만과 같다. */
    val RUN_ANSWER_MINUTES: Map<RunAnswerChoice, Int> =
        mapOf(
            RunAnswerChoice.UNDER_5 to 0,
            RunAnswerChoice.FROM_5_TO_10 to 5,
            RunAnswerChoice.FROM_10_TO_20 to 10,
            RunAnswerChoice.FROM_20_TO_30 to 20,
            RunAnswerChoice.OVER_30 to 30,
            RunAnswerChoice.UNKNOWN to 0,
        )

    /** 경험별 기본 축(FR-004). */
    val DEFAULT_AXIS: Map<Experience, Axis> =
        mapOf(
            Experience.NEW to Axis.DURATION,
            Experience.PAST to Axis.DURATION,
            Experience.CURRENT to Axis.DISTANCE,
        )

    /** 이어 달리는 시간(FR-006). */
    val DURATION_MINUTES = 10..120
    const val DURATION_STEP_MINUTES = 5

    /** 거리 프리셋(FR-007). 하프·풀은 프리셋으로만 들어온다. */
    val DISTANCE_PRESETS_METERS: List<Double> = listOf(1_000.0, 3_000.0, 5_000.0, 10_000.0, 21_097.5, 42_195.0)

    /** 거리 직접 입력 범위. 이 안에서 0.1km 배수만 받고 반올림하지 않으므로 실제 최대 직접 입력은 42.1km다(research R8, 2026-11-16 0.5km에서 변경). */
    val DISTANCE_RANGE_METERS = 1_000.0..42_195.0
    const val DISTANCE_STEP_METERS = 100.0

    /** 목표 기록 상한. 하한은 004 WorldRecordLimit을 쓴다(FR-008). */
    const val TARGET_TIME_MAX_SEC_PER_KM = 900

    /** 목표를 비워 두었을 때 검증·스테이지 변환에 쓰는 고정값(FR-028). 프로필에는 채우지 않는다. */
    const val DEFAULT_FIXED_DURATION_MS = 1_800_000L
    const val DEFAULT_FIXED_DISTANCE_METERS = 5_000.0

    /** 현재 체중·목표 체중(FR-010). */
    val WEIGHT_KG = 30.0..200.0
    const val WEIGHT_STEP_KG = 0.1

    /** 감량 기간(FR-012). */
    val PERIOD_WEEKS = 4..24

    /** 주당 감량 폭이 이 값을 넘으면 한 번 경고하고 저장은 허용한다(FR-013). */
    const val WEEKLY_LOSS_WARNING_KG = 1.0

    /** 주간 빈도(FR-014). 범위는 001 프로필 규칙과 같다. */
    val WEEKLY_FREQUENCY = UserProfile.WEEKLY_FREQUENCY

    /** 경험별 기본 주간 빈도(FR-015). */
    val DEFAULT_WEEKLY_FREQUENCY: Map<Experience, Int> =
        mapOf(
            Experience.NEW to 2,
            Experience.PAST to 2,
            Experience.CURRENT to 3,
        )
}
