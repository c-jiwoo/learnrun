package com.learnrun.core.fixtures.onboarding

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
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

/**
 * 002 표본. 단계별 중단 상태로 각 Story를 따로 검증하고(SC-006), 축별 목표 값은 research R4 표를 따른다.
 * goalInputCases(클라이언트 GoalInputValidator·서버 GoalInputPolicy 공통 표, SC-004)는 각 Story에서 채운다.
 */
object OnboardingFixtures {
    val USER_ID = Id(UUID.fromString("2d7a4c1e-8b3f-4a6d-9e0c-5f1b2a3c4d5e"))

    /** 온보딩 첫 화면 진입 시각. 서울 2026-10-19(월) 09:00. */
    val STARTED_AT: Instant = Instant.parse("2026-10-19T00:00:00Z")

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

    // "잘 모르겠어요"는 NEW에서만 고를 수 있으므로 NEW 표본에 둔다.
    private fun runAnswerFor(experience: Experience): RunAnswerChoice =
        when (experience) {
            Experience.NEW -> RunAnswerChoice.UNKNOWN
            Experience.PAST -> RunAnswerChoice.FROM_5_TO_10
            Experience.CURRENT -> RunAnswerChoice.OVER_30
        }
}
