package com.learnrun.feature.prerun

import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.prerun.PreRunPlans
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** T012 뼈대: 모드별 섹션과 slot 자리(prerun-handoff §6). 섹션 내용은 각 User Story 테스트가 본다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PreRunScreenSkeletonTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val owner = Id(UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))

    private val slots =
        PreRunSlots(
            selectionPanel = { _, selection, _ -> Text("선택 패널 ${selection.kind}") },
            intervalSection = { Text("인터벌 구역") },
            assessmentGuide = { Text("측정 안내 ${it.type}") },
        )

    private fun render(state: PreRunState?) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                PreRunScreen(state = state, slots = slots, onSelectionChange = {}, onBack = {})
            }
        }
    }

    @Test
    fun stageModeShowsSelectionSlotAndSectionsWithStartLocked() {
        val plan = PreRunPlans.ready(SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, owner))
        render(PreRunState(PreRunScreenMode.STAGE, todayPlan = plan, selection = RunSelection(RunSlotKind.MAINTENANCE)))

        composeRule.onNodeWithText("선택 패널 MAINTENANCE").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(PreRunTestTags.MAP).assertExists()
        composeRule.onNodeWithTag(PreRunTestTags.CHECK_IN).assertExists()
        composeRule.onNodeWithTag(PreRunTestTags.RUN_MODE).assertExists()
        composeRule.onNodeWithTag(PreRunTestTags.ASSESSMENT_GUIDE).assertDoesNotExist()
        composeRule.onNodeWithText("달리기 시작").assertIsNotEnabled()
    }

    @Test
    fun assessmentModeShowsGuideOnTopWithoutTodayRunAndCheckIn() {
        val goal = Goal(Axis.DURATION, durationMs = 20 * 60_000L)
        val profile = UserProfile.initial(owner).copy(experience = Experience.NEW, axis = Axis.DURATION, goal = goal)
        val plan = (AssessmentPlanFactory.create(profile, null) as DomainResult.Success).value
        render(
            PreRunState(
                PreRunScreenMode.ASSESSMENT,
                assessmentPlan = plan,
                intervalPlan = IntervalSamples.plan(IntervalSamples.USER_A),
            ),
        )

        composeRule.onNodeWithText("측정 안내 FIRST").assertIsDisplayed()
        composeRule.onNodeWithTag(PreRunTestTags.TODAY_RUN).assertDoesNotExist()
        composeRule.onNodeWithTag(PreRunTestTags.CHECK_IN).assertDoesNotExist()
        composeRule.onNodeWithText("인터벌 구역").assertDoesNotExist()
        composeRule.onNodeWithText("선택 패널 MAINTENANCE").assertDoesNotExist()
        composeRule.onNodeWithTag(PreRunTestTags.RUN_MODE).assertExists()
    }

    @Test
    fun nullStateShowsLoadingOnly() {
        render(null)

        composeRule.onNodeWithTag(PreRunTestTags.LOADING).assertIsDisplayed()
        composeRule.onNodeWithTag(PreRunTestTags.PRIMARY_ACTION).assertDoesNotExist()
    }
}
