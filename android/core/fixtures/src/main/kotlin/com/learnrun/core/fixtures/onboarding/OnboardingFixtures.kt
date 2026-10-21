package com.learnrun.core.fixtures.onboarding

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.onboarding.GoalInput
import com.learnrun.core.domain.onboarding.GoalViolation
import com.learnrun.core.domain.onboarding.OnboardingProgress
import com.learnrun.core.domain.onboarding.OnboardingRules
import com.learnrun.core.domain.onboarding.OnboardingStep
import com.learnrun.core.domain.onboarding.ReminderOutcome
import com.learnrun.core.domain.onboarding.RunAnswerChoice
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** 프로필과 진행 상태를 같은 시점으로 맞춘 표본. */
data class OnboardingState(
    val profile: UserProfile,
    val progress: OnboardingProgress,
)

/** 목표 입력 표본 한 줄. [expected]가 비어 있으면 저장할 수 있는 값이다. */
data class GoalInputCase(
    val name: String,
    val axis: Axis,
    val input: GoalInput,
    val currentWeightKg: Double? = null,
    val expected: List<GoalViolation> = emptyList(),
)

/**
 * 002 표본. 단계별 중단 상태로 각 Story를 따로 검증하고(SC-006), 축별 목표 값은 research R4 표를 따른다.
 * goalInputCases(클라이언트 GoalInputValidator·서버 GoalInputPolicy 공통 표, SC-004)는 각 Story에서 채운다.
 */
object OnboardingFixtures {
    val USER_ID = Id(UUID.fromString("2d7a4c1e-8b3f-4a6d-9e0c-5f1b2a3c4d5e"))

    /** 온보딩 첫 화면 진입 시각. 서울 2026-10-19(월) 09:00. */
    val STARTED_AT: Instant = Instant.parse("2026-10-19T00:00:00Z")

    /**
     * 클라이언트 GoalInputValidator와 서버 GoalInputPolicy가 같이 읽는 표(SC-004, research R8).
     * code는 contracts/onboarding-api.yaml GoalValidationCode, field는 프로필 필드 경로다.
     */
    val goalInputCases: List<GoalInputCase> =
        listOf(
            // DURATION: 10~120분, 5분 단위. 비워 둘 수 있다.
            case("시간 30분", Axis.DURATION, GoalInput(durationMs = minutes(30))),
            case("시간 비움", Axis.DURATION, GoalInput()),
            case("시간 하한 10분", Axis.DURATION, GoalInput(durationMs = minutes(10))),
            case("시간 상한 120분", Axis.DURATION, GoalInput(durationMs = minutes(120))),
            case("시간 5분", Axis.DURATION, GoalInput(durationMs = minutes(5)), "DURATION_OUT_OF_RANGE" to DURATION),
            case("시간 125분", Axis.DURATION, GoalInput(durationMs = minutes(125)), "DURATION_OUT_OF_RANGE" to DURATION),
            case("시간 12분", Axis.DURATION, GoalInput(durationMs = minutes(12)), "DURATION_STEP_MISMATCH" to DURATION),
            case("시간 30분 30초", Axis.DURATION, GoalInput(durationMs = minutes(30) + 30_000), "DURATION_STEP_MISMATCH" to DURATION),
            // DISTANCE: 프리셋 또는 1~42.195km·0.5km 단위. 비워 둘 수 있다.
            case("거리 프리셋 5km", Axis.DISTANCE, GoalInput(distanceMeters = 5_000.0)),
            case("거리 프리셋 하프", Axis.DISTANCE, GoalInput(distanceMeters = 21_097.5)),
            case("거리 프리셋 풀", Axis.DISTANCE, GoalInput(distanceMeters = 42_195.0)),
            case("거리 직접 7.5km", Axis.DISTANCE, GoalInput(distanceMeters = 7_500.0)),
            case("거리 하한 1km", Axis.DISTANCE, GoalInput(distanceMeters = 1_000.0)),
            case("거리 직접 42km", Axis.DISTANCE, GoalInput(distanceMeters = 42_000.0)),
            case("거리 비움", Axis.DISTANCE, GoalInput()),
            case("거리 5.3km", Axis.DISTANCE, GoalInput(distanceMeters = 5_300.0), "DISTANCE_STEP_MISMATCH" to GOAL_DISTANCE),
            case("거리 0.5km", Axis.DISTANCE, GoalInput(distanceMeters = 500.0), "DISTANCE_OUT_OF_RANGE" to GOAL_DISTANCE),
            case("거리 43km", Axis.DISTANCE, GoalInput(distanceMeters = 43_000.0), "DISTANCE_OUT_OF_RANGE" to GOAL_DISTANCE),
            // RECORD: 목표 거리는 꼭 받고 목표 기록은 비워 둘 수 있다. 목표 기록은 1km당 2~15분.
            case("기록 5km 30분", Axis.RECORD, GoalInput(distanceMeters = 5_000.0, targetTimeMs = minutes(30))),
            case("기록 목표 기록 비움", Axis.RECORD, GoalInput(distanceMeters = 5_000.0)),
            case("기록 5km 1km당 2분", Axis.RECORD, GoalInput(distanceMeters = 5_000.0, targetTimeMs = minutes(10))),
            case("기록 5km 1km당 15분", Axis.RECORD, GoalInput(distanceMeters = 5_000.0, targetTimeMs = minutes(75))),
            case("기록 풀 632분", Axis.RECORD, GoalInput(distanceMeters = 42_195.0, targetTimeMs = minutes(632))),
            case("기록 목표 거리 누락", Axis.RECORD, GoalInput(targetTimeMs = minutes(30)), "TARGET_DISTANCE_REQUIRED" to TARGET_DISTANCE),
            case("기록 5.3km", Axis.RECORD, GoalInput(distanceMeters = 5_300.0), "DISTANCE_STEP_MISMATCH" to TARGET_DISTANCE),
            case(
                "기록 5km 9분",
                Axis.RECORD,
                GoalInput(distanceMeters = 5_000.0, targetTimeMs = minutes(9)),
                "TARGET_TIME_OUT_OF_RANGE" to TARGET_TIME,
            ),
            case(
                "기록 5km 76분",
                Axis.RECORD,
                GoalInput(distanceMeters = 5_000.0, targetTimeMs = minutes(76)),
                "TARGET_TIME_OUT_OF_RANGE" to TARGET_TIME,
            ),
            // WEIGHT: 현재 체중은 꼭 받고 30~200kg·0.1kg 단위. 목표 체중(< 현재)과 기간(4~24주)은 각각 비워 둘 수 있다.
            weightCase("체중 목표·기간 모두", 70.0, GoalInput(targetWeightKg = 65.0, periodWeeks = 8)),
            weightCase("체중 목표 체중만", 70.0, GoalInput(targetWeightKg = 65.0)),
            weightCase("체중 기간만", 70.0, GoalInput(periodWeeks = 8)),
            weightCase("체중 목표 비움", 70.0, GoalInput()),
            weightCase("체중 현재 체중 누락", null, GoalInput(targetWeightKg = 65.0), "CURRENT_WEIGHT_REQUIRED" to CURRENT_WEIGHT),
            weightCase("체중 29.9kg", 29.9, GoalInput(), "WEIGHT_OUT_OF_RANGE" to CURRENT_WEIGHT),
            weightCase("체중 200.1kg", 200.1, GoalInput(), "WEIGHT_OUT_OF_RANGE" to CURRENT_WEIGHT),
            weightCase("체중 70.05kg", 70.05, GoalInput(), "WEIGHT_STEP_MISMATCH" to CURRENT_WEIGHT),
            weightCase("체중 목표 = 현재", 70.0, GoalInput(targetWeightKg = 70.0), "TARGET_WEIGHT_NOT_LOWER" to TARGET_WEIGHT),
            weightCase("체중 목표 > 현재", 70.0, GoalInput(targetWeightKg = 72.0), "TARGET_WEIGHT_NOT_LOWER" to TARGET_WEIGHT),
            weightCase("체중 기간 3주", 70.0, GoalInput(periodWeeks = 3), "PERIOD_OUT_OF_RANGE" to PERIOD),
            weightCase("체중 기간 25주", 70.0, GoalInput(periodWeeks = 25), "PERIOD_OUT_OF_RANGE" to PERIOD),
        )

    /** 단계 하나를 저장하는 데 걸린 시간으로 둔다. */
    private val STEP_INTERVAL: Duration = Duration.ofSeconds(20)

    /** [lastSavedStep]까지 저장하고 멈춘 상태. null은 첫 화면에 들어왔지만 아무것도 저장하지 않은 상태다. */
    fun interruptedAt(
        lastSavedStep: OnboardingStep?,
        experience: Experience = Experience.NEW,
        axis: Axis = OnboardingRules.DEFAULT_AXIS.getValue(experience),
    ): OnboardingState {
        fun reached(step: OnboardingStep) = lastSavedStep != null && step <= lastSavedStep
        val savedAt = lastSavedStep?.let { STARTED_AT.plus(STEP_INTERVAL.multipliedBy(it.ordinal + 1L)) }
        val weeklyFrequency = OnboardingRules.DEFAULT_WEEKLY_FREQUENCY.getValue(experience)

        var profile = UserProfile.initial(USER_ID)
        if (reached(OnboardingStep.EXPERIENCE)) profile = profile.copy(experience = experience)
        if (reached(OnboardingStep.RUN_ANSWER)) {
            profile =
                profile.copy(continuousRunAnswerMinutes = OnboardingRules.RUN_ANSWER_MINUTES.getValue(runAnswerFor(experience)))
        }
        if (reached(OnboardingStep.GOAL)) profile = withGoal(profile, axis)
        if (reached(OnboardingStep.WEEKLY_FREQUENCY)) profile = profile.copy(weeklyFrequency = weeklyFrequency)

        val progress =
            OnboardingProgress.start(USER_ID, STARTED_AT).copy(
                lastSavedStep = lastSavedStep,
                lastSavedAt = savedAt,
                completedAt = if (reached(OnboardingStep.COMPLETED)) savedAt else null,
                runAnswerChoice = if (reached(OnboardingStep.RUN_ANSWER)) runAnswerFor(experience) else null,
                recommendedAxis = if (reached(OnboardingStep.GOAL)) OnboardingRules.DEFAULT_AXIS.getValue(experience) else null,
                axisKeptDefault = if (reached(OnboardingStep.GOAL)) axis == OnboardingRules.DEFAULT_AXIS.getValue(experience) else null,
                recommendedWeeklyFrequency = if (reached(OnboardingStep.WEEKLY_FREQUENCY)) weeklyFrequency else null,
                weeklyFrequencyKeptDefault = if (reached(OnboardingStep.WEEKLY_FREQUENCY)) true else null,
                reminderOutcome = if (reached(OnboardingStep.REMINDER)) ReminderOutcome.SKIPPED else null,
            )
        return OnboardingState(profile, progress)
    }

    /** 축별 목표 값을 research R4 표대로 채운 프로필. WEIGHT는 011이 쓴 현재 체중까지 넣는다. */
    fun withGoal(
        profile: UserProfile,
        axis: Axis,
    ): UserProfile =
        when (axis) {
            Axis.DURATION -> {
                profile.copy(axis = axis, targetDistanceMeters = null, goal = Goal(axis, durationMs = Duration.ofMinutes(30).toMillis()))
            }

            Axis.DISTANCE -> {
                profile.copy(axis = axis, targetDistanceMeters = null, goal = Goal(axis, distanceMeters = 5_000.0))
            }

            Axis.RECORD -> {
                profile.copy(
                    axis = axis,
                    targetDistanceMeters = 5_000.0,
                    goal = Goal(axis, distanceMeters = 5_000.0, targetTimeMs = Duration.ofMinutes(30).toMillis()),
                )
            }

            Axis.WEIGHT -> {
                profile.copy(
                    axis = axis,
                    targetDistanceMeters = null,
                    goal = Goal(axis, targetWeightKg = 65.0, periodWeeks = 8),
                    currentWeightKg = 70.0,
                )
            }
        }

    private const val DURATION = "goal.durationMs"
    private const val GOAL_DISTANCE = "goal.distanceMeters"
    private const val TARGET_DISTANCE = "targetDistanceMeters"
    private const val TARGET_TIME = "goal.targetTimeMs"
    private const val CURRENT_WEIGHT = "currentWeightKg"
    private const val TARGET_WEIGHT = "goal.targetWeightKg"
    private const val PERIOD = "goal.periodWeeks"

    private fun minutes(value: Long): Long = Duration.ofMinutes(value).toMillis()

    private fun case(
        name: String,
        axis: Axis,
        input: GoalInput,
        vararg expected: Pair<String, String>,
    ): GoalInputCase = GoalInputCase(name, axis, input, expected = expected.map { (code, field) -> GoalViolation(code, field) })

    private fun weightCase(
        name: String,
        currentWeightKg: Double?,
        input: GoalInput,
        vararg expected: Pair<String, String>,
    ): GoalInputCase =
        GoalInputCase(
            name,
            Axis.WEIGHT,
            input,
            currentWeightKg,
            expected.map { (code, field) ->
                GoalViolation(code, field)
            },
        )

    // "잘 모르겠어요"는 NEW에서만 고를 수 있으므로 NEW 표본에 둔다.
    private fun runAnswerFor(experience: Experience): RunAnswerChoice =
        when (experience) {
            Experience.NEW -> RunAnswerChoice.UNKNOWN
            Experience.PAST -> RunAnswerChoice.FROM_5_TO_10
            Experience.CURRENT -> RunAnswerChoice.OVER_30
        }
}
