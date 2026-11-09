package com.learnrun.feature.onboarding.settings

import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeField
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.GoalChangeInput
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeGoalSettingsRepository
import com.learnrun.core.fixtures.onboarding.OnboardingFixtures
import com.learnrun.feature.onboarding.R
import com.learnrun.feature.onboarding.assertHasDescendantText
import com.learnrun.feature.onboarding.goal.GoalTestTags
import com.learnrun.feature.onboarding.scrollToIfNeeded
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// T073·T103. quickstart US5 5-1·5-2·5-4·5-5·5-6·5-7·5-10. 고정 clock 2026-10-21(수), 다음 주 월요일은 10월 26일이다.
// 체중 줄이기는 목표로 고르지 않는다(2026-10-30).
// 빈 거리("목표 없음")에서 +로 1km를 넣고 0.5km씩 올려 5km로 만드는 횟수.
private const val DISTANCE_STEPS_TO_5KM = 9

@RunWith(AndroidJUnit4::class)
class GoalSettingsScreenTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val clock = FixedClock(Instant.parse("2026-10-21T01:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val profiles = InMemoryProfileRepository(OnboardingFixtures.USER_ID, clock, SeededIdGenerator(1))
    private val settings = FakeGoalSettingsRepository(profiles)

    private val stage =
        StageState(
            userId = OnboardingFixtures.USER_ID,
            currentStageNumber = 3,
            reachedAt = clock.now().minus(Duration.ofDays(3)),
            axis = Axis.DURATION,
            maintenanceGoal = Goal(Axis.DURATION, durationMs = Duration.ofMinutes(20).toMillis()),
            challengeGoal = Goal(Axis.DURATION, durationMs = Duration.ofMinutes(25).toMillis()),
            targetPace = PaceRange(360.0, 480.0),
            ladderId = id(1),
            firstStageNumber = 1,
            firstStageGoal = Goal(Axis.DURATION, durationMs = Duration.ofMinutes(10).toMillis()),
            assessmentId = id(2),
            weeklyCompletedRuns = 1,
            belongingWeek = LocalDate.of(2026, 10, 19),
        )

    private fun id(n: Int) = Id(UUID.fromString("00000000-0000-4000-8000-%012d".format(n)))

    private fun string(
        @StringRes id: Int,
    ) = composeRule.activity.getString(id)

    private fun tag(tag: String) = composeRule.onNodeWithTag(tag).scrollToIfNeeded()

    private fun open(
        axis: Axis = Axis.DURATION,
        withStage: Boolean = true,
        reserved: List<GoalChangeValue> = emptyList(),
        section: GoalSettingsSection? = null,
    ) {
        val profile = OnboardingFixtures.withGoal(UserProfile.initial(OnboardingFixtures.USER_ID), axis)
        runBlocking {
            profiles.patch(
                ProfilePatch(
                    axis = Patch.Set(profile.axis),
                    targetDistanceMeters = Patch.Set(profile.targetDistanceMeters),
                    goal = Patch.Set(profile.goal),
                    weeklyFrequency = Patch.Set(3),
                ),
            )
            reserved.forEach { profiles.reserveChange(GoalChangeInput(it)) }
        }
        if (withStage) settings.stage.value = stage
        val viewModel = GoalSettingsViewModel(settings, clock)
        composeRule.setContent { LearnRunTheme { GoalSettingsRoute(viewModel, section = section) } }
    }

    private fun pending() = runBlocking { settings.observe().first().pending }

    private fun storedProfile() = runBlocking { profiles.observe().first() }

    @Test
    fun showsCurrentValuesAndMondayNotice() {
        open()

        tag(GoalSettingsTestTags.axis(Axis.DURATION)).assertTextContains(string(R.string.settings_goal_axis_duration), substring = true)
        tag(GoalSettingsTestTags.frequencyStepper.count).assertTextContains("3", substring = true)
        tag(GoalSettingsTestTags.NOTICE).assertTextContains("다음 주 월요일(10월 26일)", substring = true)
        tag(GoalSettingsTestTags.axis(Axis.DURATION)).assertIsSelected()
        composeRule.onNodeWithTag(GoalSettingsTestTags.axis(Axis.WEIGHT)).assertDoesNotExist()
        tag(GoalSettingsTestTags.AXIS_DESCRIPTION).assertTextEquals(string(R.string.settings_goal_axis_duration_note))
    }

    @Test
    fun goalRowShowsOnlyGoalCards() {
        open(section = GoalSettingsSection.GOAL)

        composeRule.onNodeWithText(string(R.string.settings_goal_title_goal)).assertExists()
        tag(GoalSettingsTestTags.AXIS).assertExists()
        tag(GoalSettingsTestTags.MEASUREMENT).assertExists()
        composeRule.onNodeWithTag(GoalSettingsTestTags.WEEKLY_FREQUENCY).assertDoesNotExist()
        composeRule.onNodeWithTag(GoalSettingsTestTags.NOTICE).assertDoesNotExist()
    }

    @Test
    fun frequencyRowShowsOnlyFrequencyCards() {
        open(section = GoalSettingsSection.WEEKLY_FREQUENCY)

        composeRule.onNodeWithText(string(R.string.settings_goal_title_frequency)).assertExists()
        tag(GoalSettingsTestTags.WEEKLY_FREQUENCY).assertTextContains("3", substring = true)
        tag(GoalSettingsTestTags.NOTICE).assertTextContains("다음 주 월요일(10월 26일)", substring = true)
        composeRule.onNodeWithTag(GoalSettingsTestTags.AXIS).assertDoesNotExist()
        composeRule.onNodeWithTag(GoalSettingsTestTags.MEASUREMENT).assertDoesNotExist()
    }

    @Test
    fun changingAxisWithStageAppliesImmediately() {
        open()
        tag(GoalSettingsTestTags.axis(Axis.DISTANCE)).performClick()
        repeat(DISTANCE_STEPS_TO_5KM) { tag(GoalSettingsTestTags.stepper.plus).performClick() }
        tag(GoalSettingsTestTags.SAVE).performClick()
        composeRule.waitUntil { storedProfile().axis == Axis.DISTANCE }
        assertTrue(pending().isEmpty())
        tag(GoalSettingsTestTags.axis(Axis.DISTANCE)).assertIsSelected()
        tag(GoalSettingsTestTags.SAVED).assertTextEquals(string(R.string.settings_goal_saved_applied))
    }

    @Test
    fun legacyAxisAndGoalReservationsAreHiddenAndCleanedOnSave() {
        open(
            reserved =
                listOf(
                    GoalChangeValue.AxisValue(Axis.DISTANCE),
                    GoalChangeValue.GoalValue(Goal(Axis.DISTANCE, distanceMeters = 5_000.0)),
                    GoalChangeValue.WeeklyFrequency(4),
                ),
        )
        tag(GoalSettingsTestTags.axis(Axis.DURATION)).assertIsSelected()
        pending().filter { it.field != GoalChangeField.WEEKLY_FREQUENCY }.forEach {
            composeRule.onNodeWithTag(GoalSettingsTestTags.pending(it.id)).assertDoesNotExist()
            composeRule.onNodeWithTag(GoalSettingsTestTags.cancel(it.id)).assertDoesNotExist()
        }
        tag(GoalSettingsTestTags.SAVE).performClick()
        composeRule.waitUntil { pending().size == 1 }
        assertEquals(GoalChangeField.WEEKLY_FREQUENCY, pending().single().field)
        assertEquals(Axis.DURATION, storedProfile().axis)
    }

    @Test
    fun changingOnlyFrequencyReservesItForNextMonday() {
        open()
        tag(GoalSettingsTestTags.frequencyStepper.plus).performClick()
        tag(GoalSettingsTestTags.SAVE).performClick()
        composeRule.waitUntil { pending().size == 1 }
        val frequency = pending().single()
        assertEquals(GoalChangeField.WEEKLY_FREQUENCY, frequency.field)
        assertEquals(LocalDate.of(2026, 10, 26), frequency.effectiveOn)
        assertEquals(3, storedProfile().weeklyFrequency)
        tag(GoalSettingsTestTags.pending(frequency.id)).assertTextContains("10월 26일", substring = true)
        tag(
            GoalSettingsTestTags.SAVED,
        ).assertTextEquals(
            composeRule.activity.getString(
                R.string.settings_goal_saved_reserved,
                composeRule.activity.getString(R.string.settings_goal_date, 10, 26),
            ),
        )
    }

    @Test
    fun savingGoalAndFrequencyShowsBothOutcomes() {
        open()
        tag(GoalSettingsTestTags.axis(Axis.DISTANCE)).performClick()
        repeat(DISTANCE_STEPS_TO_5KM) { tag(GoalSettingsTestTags.stepper.plus).performClick() }
        tag(GoalSettingsTestTags.frequencyStepper.plus).performClick()
        tag(GoalSettingsTestTags.SAVE).performClick()
        composeRule.waitUntil { storedProfile().axis == Axis.DISTANCE && pending().size == 1 }
        assertEquals(GoalChangeField.WEEKLY_FREQUENCY, pending().single().field)
        tag(
            GoalSettingsTestTags.SAVED,
        ).assertTextEquals(
            composeRule.activity.getString(
                R.string.settings_goal_saved_mixed,
                composeRule.activity.getString(R.string.settings_goal_date, 10, 26),
            ),
        )
    }

    @Test
    fun cancellingFrequencyKeepsAppliedGoal() {
        open()
        tag(GoalSettingsTestTags.axis(Axis.DISTANCE)).performClick()
        repeat(DISTANCE_STEPS_TO_5KM) { tag(GoalSettingsTestTags.stepper.plus).performClick() }
        tag(GoalSettingsTestTags.frequencyStepper.plus).performClick()
        tag(GoalSettingsTestTags.SAVE).performClick()
        composeRule.waitUntil { pending().size == 1 }
        val frequency = pending().single()
        tag(GoalSettingsTestTags.cancel(frequency.id)).performClick()
        composeRule.waitUntil { pending().isEmpty() }
        val cancelled = runBlocking { profiles.goalChangeReservations.first() }.single { it.id == frequency.id }
        assertEquals(GoalChangeStatus.CANCELLED, cancelled.status)
        assertEquals(Axis.DISTANCE, storedProfile().axis)
        tag(GoalSettingsTestTags.SAVED).assertTextEquals(string(R.string.settings_goal_saved_cancelled))
        // 예약만 취소되고 바로 적용한 5km 목표와 주간 빈도 3회는 그대로다.
        tag(GoalSettingsTestTags.stepper.count).assertHasDescendantText("5")
        tag(GoalSettingsTestTags.frequencyStepper.count).assertTextContains("3", substring = true)
    }

    @Test
    fun blankGoalWithStageIsSavedImmediately() {
        open()
        tag(GoalSettingsTestTags.axis(Axis.DISTANCE)).performClick()
        // 저장할 값과 같게 스테퍼도 최솟값 대신 "목표 없음"을 보인다.
        composeRule.onNodeWithText(string(R.string.settings_goal_none)).assertExists()
        tag(GoalSettingsTestTags.SAVE).performClick()
        composeRule.waitUntil { storedProfile().axis == Axis.DISTANCE }
        assertEquals(null, storedProfile().goal)
        assertTrue(pending().isEmpty())
        composeRule.onNodeWithTag(GoalTestTags.ERROR).assertDoesNotExist()
        tag(GoalSettingsTestTags.SAVED).assertTextEquals(string(R.string.settings_goal_saved_applied))
    }

    @Test
    fun withoutStageChangesApplyRightAway() {
        open(withStage = false)

        tag(GoalSettingsTestTags.NOTICE).assertTextEquals(string(R.string.settings_goal_notice_immediate))
        tag(GoalSettingsTestTags.axis(Axis.DISTANCE)).performClick()
        repeat(DISTANCE_STEPS_TO_5KM) { tag(GoalSettingsTestTags.stepper.plus).performClick() }
        tag(GoalSettingsTestTags.frequencyStepper.plus).performClick()
        tag(GoalSettingsTestTags.SAVE).performClick()
        composeRule.waitUntil { storedProfile().axis == Axis.DISTANCE }

        assertEquals(4, storedProfile().weeklyFrequency)
        assertTrue(pending().isEmpty())
        tag(GoalSettingsTestTags.SAVED).assertTextEquals(string(R.string.settings_goal_saved_applied))
    }

    @Test
    fun emptyRecordTimeShowsEstimatedTimeOnlyWhenChosen() {
        settings.lastValidMeasurement.value = measurement(estimatedTargetTimeMs = Duration.ofMinutes(31).plusSeconds(30).toMillis())
        open(axis = Axis.RECORD)
        tag(GoalTestTags.RECORD_MINUTES).performTextReplacement("")
        tag(GoalTestTags.RECORD_SECONDS).performTextReplacement("")

        tag(GoalTestTags.RECORD_SUGGESTION).assertTextContains("31:30", substring = true)
        tag(GoalTestTags.RECORD_SUGGESTION).performClick()

        tag(GoalTestTags.RECORD_MINUTES).assertTextContains("31")
        tag(GoalTestTags.RECORD_SECONDS).assertTextContains("30")
        composeRule.onNodeWithTag(GoalTestTags.RECORD_SUGGESTION).assertDoesNotExist()
    }

    @Test
    fun noSuggestionWhenMeasuredDistanceDiffers() {
        settings.lastValidMeasurement.value =
            measurement(estimatedTargetTimeMs = Duration.ofMinutes(31).toMillis(), distanceMeters = 10_000.0)
        open(axis = Axis.RECORD)
        tag(GoalTestTags.RECORD_MINUTES).performTextReplacement("")
        tag(GoalTestTags.RECORD_SECONDS).performTextReplacement("")

        composeRule.onNodeWithTag(GoalTestTags.RECORD_SUGGESTION).assertDoesNotExist()
    }

    @Test
    fun worldRecordTimeIsRejected() {
        open(axis = Axis.RECORD)
        val before = storedProfile()
        tag(GoalTestTags.RECORD_MINUTES).performTextReplacement("12")
        tag(GoalSettingsTestTags.SAVE).performClick()

        tag(GoalTestTags.ERROR).assertTextContains(string(R.string.onboarding_goal_error_target_time_world_record))
        assertEquals(before, storedProfile())
    }

    @Test
    fun slowerThanFifteenMinutesPerKmIsRejected() {
        open(axis = Axis.RECORD)
        val before = storedProfile()
        tag(GoalTestTags.RECORD_MINUTES).performTextReplacement("76")
        tag(GoalSettingsTestTags.SAVE).performClick()

        tag(GoalTestTags.ERROR).assertTextContains(string(R.string.onboarding_goal_error_target_time_too_slow))
        assertEquals(before, storedProfile())
    }

    @Test
    fun recordHintDoesNotUseOldTwoMinuteLowerBound() {
        open(axis = Axis.RECORD)
        tag(GoalTestTags.RECORD_MINUTES).assertExists()
        composeRule.onNodeWithText("1km당 2~15분", substring = true).assertDoesNotExist()
    }

    private fun measurement(
        estimatedTargetTimeMs: Long,
        distanceMeters: Double = 5_000.0,
    ) = MeasurementResult(
        id = id(10),
        userId = OnboardingFixtures.USER_ID,
        runId = id(11),
        type = MeasurementType.FIRST,
        configuration = AssessmentConfiguration.COMFORTABLE,
        sustainedMs = Duration.ofMinutes(20).toMillis(),
        distanceMeters = 3_200.0,
        comfortablePaceSecPerKm = 375.0,
        endReason = MeasurementEndReason.USER,
        perceivedExertion = 3,
        valid = true,
        invalidReason = null,
        measuredAt = Instant.parse("2026-10-19T00:00:00Z"),
        axis = Axis.RECORD,
        goal = Goal(Axis.RECORD, distanceMeters = distanceMeters),
        estimatedTargetTimeMs = estimatedTargetTimeMs,
    )
}
