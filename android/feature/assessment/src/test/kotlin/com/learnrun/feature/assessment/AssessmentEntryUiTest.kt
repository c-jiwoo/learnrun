package com.learnrun.feature.assessment

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.assessment.model.AssessmentHudState
import com.learnrun.core.domain.assessment.model.AssessmentPlan
import com.learnrun.core.domain.assessment.model.EndTarget
import com.learnrun.core.domain.assessment.model.Remaining
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.feature.assessment.guide.FirstAssessmentGuideCard
import com.learnrun.feature.assessment.hud.AssessmentHud
import com.learnrun.feature.assessment.hud.AssessmentHudTestTags
import com.learnrun.feature.assessment.locked.StageLockedContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

/**
 * T021: 잠금 화면·첫 측정 안내 카드·측정 HUD(FR-001~005, FR-016, quickstart 1-1·1-5·1-12).
 * 에뮬레이터 없이 돌도록 Robolectric으로 둔다. 나의 기록·설정 탭 접근은 app NavigationShellTest가 본다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AssessmentEntryUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val userId = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000021"))

    private fun plan(
        experience: Experience,
        axis: Axis,
        goal: Goal?,
    ): AssessmentPlan {
        val profile = UserProfile.initial(userId).copy(experience = experience, axis = axis, goal = goal)
        return (AssessmentPlanFactory.create(profile, null) as DomainResult.Success).value
    }

    @Test
    fun lockedContentShowsMessageAndStartButton() {
        var started = 0
        composeRule.setContent { LearnRunTheme(darkTheme = false) { StageLockedContent(onStart = { started++ }) } }

        composeRule.onNodeWithText("실력 측정을 마치면 스테이지가 열려요").assertIsDisplayed()
        composeRule.onNodeWithText("측정 시작").performClick()
        assertEquals(1, started)
    }

    // T122: 측정은 끝났지만 첫 여정을 시작하지 않았으면 이어서 시작하는 키와 다시 재기를 보인다(FR-016).
    @Test
    fun lockedContentAfterMeasurementOffersFirstJourney() {
        var continued = 0
        var restarted = 0
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                StageLockedContent(onStart = { restarted++ }, onContinueSelection = { continued++ })
            }
        }

        // 측정을 마쳤으면 굵은 줄 자리에 첫 여정 안내를 두고 "실력 측정을 마치면" 줄은 보이지 않는다(2026-11-16).
        composeRule.onNodeWithText("측정은 끝났어요. 첫 여정을 정하면 스테이지가 열려요").assertIsDisplayed()
        composeRule.onNodeWithText("실력 측정을 마치면 스테이지가 열려요").assertDoesNotExist()
        composeRule.onNodeWithText("시작 강도", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("이어서 첫 여정 시작하기").performClick()
        composeRule.onNodeWithText("다시 재기").performClick()
        assertEquals(1, continued)
        assertEquals(1, restarted)
    }

    @Test
    fun guideCardForNewRunnerWithoutGoal() {
        val plan = plan(Experience.NEW, Axis.DURATION, goal = null)
        composeRule.setContent { LearnRunTheme(darkTheme = false) { FirstAssessmentGuideCard(plan = plan) } }

        // S15P31E104-659: 제목은 종료 조건을 말하고, 편한 속도 안내 문구는 빠졌다.
        composeRule.onNodeWithText("측정은 이럴 때 끝나요").assertIsDisplayed()
        composeRule.onNodeWithText("편한 속도로", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("걷기는 멈춤이 아니에요", substring = true).assertDoesNotExist()
        // 목표가 없으면 목표 줄만 빠지고 따로 안내하지 않는다(2026-11-16).
        composeRule.onNodeWithText("채우면", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("달리면", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("90분", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("\"더 이상 못 뛰겠어요\"를 누르면").assertIsDisplayed()
        composeRule.onNodeWithText("20초 이상 멈추면").assertIsDisplayed()
        composeRule.onNodeWithText("실력 측정을 해야 스테이지가 만들어져요").assertIsDisplayed()
    }

    @Test
    fun guideCardForRunnerWithDistanceGoal() {
        val plan = plan(Experience.CURRENT, Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0))
        composeRule.setContent { LearnRunTheme(darkTheme = false) { FirstAssessmentGuideCard(plan = plan) } }

        composeRule.onNodeWithText("편한 속도로", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("목표 5km를 달리면").assertIsDisplayed()
        composeRule.onNodeWithText("90분", substring = true).assertIsDisplayed()
    }

    // S15P31E104-659 리뷰: 시간 목표 줄과 을/를(받침 있음 "분"·없음 "초"·"m"), 재측정 띠 없음.
    @Test
    fun guideCardForDurationGoalUsesEulAfterMinutes() {
        val plan = plan(Experience.CURRENT, Axis.DURATION, goal = null).copy(endTarget = EndTarget.Duration(600_000))
        composeRule.setContent { LearnRunTheme(darkTheme = false) { FirstAssessmentGuideCard(plan = plan) } }

        composeRule.onNodeWithText("목표 10분을 채우면").assertIsDisplayed()
        composeRule.onNodeWithText("10분를", substring = true).assertDoesNotExist()
    }

    @Test
    fun guideCardForSecondsGoalUsesReul() {
        val plan = plan(Experience.CURRENT, Axis.DURATION, goal = null).copy(endTarget = EndTarget.Duration(30_000))
        composeRule.setContent { LearnRunTheme(darkTheme = false) { FirstAssessmentGuideCard(plan = plan) } }

        composeRule.onNodeWithText("목표 30초를 채우면").assertIsDisplayed()
    }

    @Test
    fun guideCardForMetersGoalUsesReul() {
        val plan = plan(Experience.CURRENT, Axis.DISTANCE, goal = null).copy(endTarget = EndTarget.Distance(500.0))
        composeRule.setContent { LearnRunTheme(darkTheme = false) { FirstAssessmentGuideCard(plan = plan) } }

        composeRule.onNodeWithText("목표 500m를 달리면").assertIsDisplayed()
    }

    @Test
    fun guideCardForReassessmentHasTitleButNoFirstNotice() {
        val plan = plan(Experience.CURRENT, Axis.DURATION, goal = null).copy(type = MeasurementType.REASSESSMENT)
        composeRule.setContent { LearnRunTheme(darkTheme = false) { FirstAssessmentGuideCard(plan = plan) } }

        composeRule.onNodeWithText("측정은 이럴 때 끝나요").assertIsDisplayed()
        composeRule.onNodeWithText("실력 측정을 해야 스테이지가 만들어져요").assertDoesNotExist()
    }

    @Test
    fun guideCardForRunnerWithDurationGoalHasNoMinimumNote() {
        val plan = plan(Experience.CURRENT, Axis.DURATION, Goal(Axis.DURATION, durationMs = 30 * 60_000L))
        composeRule.setContent { LearnRunTheme(darkTheme = false) { FirstAssessmentGuideCard(plan = plan) } }

        // 이동 10분 조건 괄호는 S15P31E104-659에서 뺐다.
        composeRule.onNodeWithText("목표 30분을 채우면").assertIsDisplayed()
        composeRule.onNodeWithText("분은 달린 뒤", substring = true).assertDoesNotExist()
    }

    @Test
    fun hudShowsRemainingGoalAndStopButton() {
        var stopped = 0
        val state =
            AssessmentHudState(
                movingMs = 500_000,
                distanceMeters = 1_200.0,
                currentPaceSecPerKm = 415.0,
                remaining = Remaining.GoalDistance(3_800.0),
            )
        composeRule.setContent { LearnRunTheme(darkTheme = false) { AssessmentHud(state = state, onStop = { stopped++ }) } }

        composeRule.onNodeWithText("8:20").assertIsDisplayed()
        composeRule.onNodeWithText("1.20km").assertIsDisplayed()
        composeRule.onNodeWithText("6'55\"").assertIsDisplayed()
        composeRule.onNodeWithText("목표까지 3.80km", substring = true).assertIsDisplayed()
        // S15P31E104-575: 이동 10분 전이면 바로 끝내지 않고 남은 시간과 함께 묻는다. 계속 달리기는 닫기만 한다.
        composeRule.onNodeWithText("더 이상 못 뛰겠어요").performClick()
        composeRule.onNodeWithTag(AssessmentHudTestTags.STOP_CONFIRM).assertIsDisplayed()
        composeRule.onNodeWithText("지금 끝내면 무효예요").assertIsDisplayed()
        composeRule.onNodeWithText("1분 40초만 더 달리면", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("계속 달리기").performClick()
        composeRule.onNodeWithTag(AssessmentHudTestTags.STOP_CONFIRM).assertDoesNotExist()
        assertEquals(0, stopped)

        // 끝내기는 러닝 목표 전 종료 확인과 같이 길게 눌러야 한다(2026-11-16 사용자 후속 의견).
        composeRule.onNodeWithText("더 이상 못 뛰겠어요").performClick()
        composeRule.onNodeWithTag(AssessmentHudTestTags.STOP_CONFIRM_END).performClick()
        assertEquals(0, stopped)
        composeRule.onNodeWithTag(AssessmentHudTestTags.STOP_CONFIRM_END).performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(1_600)
        assertEquals(1, stopped)
    }

    // S15P31E104-575: 화면 타이머는 10분이어도 판정 이동 시간이 모자라거나, 거리가 300m 미만이면 묻는다.
    @Test
    fun hudConfirmsWhenJudgedMovingOrDistanceIsShort() {
        var state by mutableStateOf(
            AssessmentHudState(
                movingMs = 600_000,
                distanceMeters = 1_600.0,
                currentPaceSecPerKm = 415.0,
                remaining = Remaining.GoalDistance(3_400.0),
                judgedMovingMs = 595_000,
            ),
        )
        var stopped = 0
        composeRule.setContent { LearnRunTheme(darkTheme = false) { AssessmentHud(state = state, onStop = { stopped++ }) } }

        composeRule.onNodeWithText("더 이상 못 뛰겠어요").performClick()
        composeRule.onNodeWithText("5초만 더 달리면", substring = true).assertIsDisplayed()

        // 묻는 동안 기준을 채우면 창을 닫는다.
        composeRule.runOnIdle { state = state.copy(judgedMovingMs = 601_000) }
        composeRule.onNodeWithTag(AssessmentHudTestTags.STOP_CONFIRM).assertDoesNotExist()

        composeRule.runOnIdle { state = state.copy(judgedMovingMs = 660_000, distanceMeters = 250.0) }
        composeRule.onNodeWithText("더 이상 못 뛰겠어요").performClick()
        composeRule.onNodeWithText("300m는 달려야", substring = true).assertIsDisplayed()
        assertEquals(0, stopped)
    }

    // S15P31E104-575: 이동 10분을 넘긴 뒤에는 묻지 않고 바로 끝낸다.
    @Test
    fun hudStopsRightAwayAfterMinimumMoving() {
        var stopped = 0
        val state =
            AssessmentHudState(
                movingMs = 600_000,
                distanceMeters = 1_600.0,
                currentPaceSecPerKm = 415.0,
                remaining = Remaining.GoalDistance(3_400.0),
            )
        composeRule.setContent { LearnRunTheme(darkTheme = false) { AssessmentHud(state = state, onStop = { stopped++ }) } }

        composeRule.onNodeWithText("더 이상 못 뛰겠어요").performClick()

        composeRule.onNodeWithTag(AssessmentHudTestTags.STOP_CONFIRM).assertDoesNotExist()
        assertEquals(1, stopped)
    }

    // 019 FR-007·FR-008: 타이머는 이동 시간이고, 멈추면 측정이 끝나기까지 남은 초를 보인다.
    @Test
    fun hudShowsMovingTimeAndStopCountdown() {
        val state =
            AssessmentHudState(
                movingMs = 500_000,
                distanceMeters = 1_200.0,
                currentPaceSecPerKm = null,
                remaining = Remaining.GoalDistance(3_800.0),
                stopEndsInMs = 11_200,
            )
        composeRule.setContent { LearnRunTheme(darkTheme = false) { AssessmentHud(state = state, onStop = {}) } }

        composeRule.onNodeWithText("이동 시간").assertIsDisplayed()
        composeRule.onNodeWithText("8:20").assertIsDisplayed()
        composeRule.onNodeWithText("멈췄어요 · 12초 뒤 측정이 끝나요").assertIsDisplayed()
    }

    @Test
    fun hudHidesStopCountdownWhileMoving() {
        val state =
            AssessmentHudState(
                movingMs = 500_000,
                distanceMeters = 1_200.0,
                currentPaceSecPerKm = 415.0,
                remaining = Remaining.GoalDistance(3_800.0),
            )
        composeRule.setContent { LearnRunTheme(darkTheme = false) { AssessmentHud(state = state, onStop = {}) } }

        composeRule.onNodeWithText("측정이 끝나요", substring = true).assertDoesNotExist()
    }

    @Test
    fun hudShowsSafetyLimitWithoutGoal() {
        val state =
            AssessmentHudState(
                movingMs = 90_000,
                distanceMeters = 230.0,
                currentPaceSecPerKm = null,
                remaining = Remaining.SafetyLimit(5_310_000),
            )
        composeRule.setContent { LearnRunTheme(darkTheme = false) { AssessmentHud(state = state, onStop = {}) } }

        composeRule.onNodeWithText("안전 상한까지 88분 30초", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("구간", substring = true).assertDoesNotExist()
    }

    @Test
    fun hudShowsTimeToTenMinutesAfterGoalReachedEarly() {
        val state =
            AssessmentHudState(
                movingMs = 360_000,
                distanceMeters = 1_000.0,
                currentPaceSecPerKm = 360.0,
                remaining = Remaining.MinimumMoving(240_000),
            )
        composeRule.setContent { LearnRunTheme(darkTheme = false) { AssessmentHud(state = state, onStop = {}) } }

        composeRule.onNodeWithText("목표에 닿았어요. 10분까지 4분 더 달려요").assertIsDisplayed()
    }
}
