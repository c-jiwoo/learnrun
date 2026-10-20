package com.learnrun.feature.interval.plan

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.interval.HeartRateBasis
import com.learnrun.core.domain.interval.IntervalPlan
import com.learnrun.core.domain.interval.IntervalPlanInput
import com.learnrun.core.domain.interval.IntervalPlanner
import com.learnrun.core.fixtures.interval.IntervalSamples
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T008: 005 시작 화면 인터벌 구역(quickstart 1절, FR-001~005, SC-002).
 * 에뮬레이터 없이 돌도록 Robolectric으로 둔다. plan은 005 ViewModel처럼 IntervalPlanner.build로 만든다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IntervalPlanSectionTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun plan(input: IntervalPlanInput): IntervalPlan = (IntervalPlanner.build(input) as DomainResult.Success).value

    private fun show(plan: IntervalPlan) {
        composeRule.setContent { LearnRunTheme(darkTheme = false) { IntervalPlanSection(plan = plan) } }
    }

    // 구역 안 글자를 화면 순서대로 읽는다.
    private fun sectionTexts(): List<String> =
        composeRule
            .onAllNodes(hasAnyAncestor(hasTestTag(IntervalPlanSectionTestTags.SECTION)), useUnmergedTree = true)
            .fetchSemanticsNodes()
            .mapNotNull { node -> node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } }

    @Test
    fun userAShowsDefaultPlanWithFastCountFirst() {
        show(plan(IntervalSamples.input(IntervalSamples.USER_A)))

        assertEquals("오늘은 빠르게 6번 달려요", sectionTexts().first())
        composeRule.onNodeWithText("워밍업").assertIsDisplayed()
        composeRule.onNodeWithText("5분").assertIsDisplayed()
        composeRule.onNodeWithText("빠르게 1분 + 천천히 2분 × 6").assertIsDisplayed()
        composeRule.onNodeWithText("쿨다운").assertIsDisplayed()
        composeRule.onNodeWithText("3분").assertIsDisplayed()
        composeRule.onNodeWithText("빠른 구간 목표 페이스").assertIsDisplayed()
        composeRule.onNodeWithText("6'30\" ~ 7'00\"").assertIsDisplayed()
        composeRule.onNodeWithText("천천히 또는 걷기").assertIsDisplayed()
        composeRule.onAllNodesWithText("bpm", substring = true).assertCountEquals(0)
    }

    @Test
    fun userBShowsWalkRunPlanWithStagePace() {
        show(plan(IntervalSamples.input(IntervalSamples.USER_B)))

        assertEquals("오늘은 달리기 구간이 6번이에요", sectionTexts().first())
        composeRule.onNodeWithText("달리기 1분 + 걷기 2분 × 6").assertIsDisplayed()
        composeRule.onNodeWithText("달리기 구간 목표 페이스").assertIsDisplayed()
        composeRule.onNodeWithText("7'00\" ~ 7'30\"").assertIsDisplayed()
        composeRule.onNodeWithText("걷기").assertIsDisplayed()
    }

    @Test
    fun userCShowsHeartRatePerSegment() {
        show(plan(IntervalSamples.input(IntervalSamples.USER_C)))

        composeRule.onNodeWithText("빠른 구간 목표 심박").assertIsDisplayed()
        composeRule.onNodeWithText("152~171bpm").assertIsDisplayed()
        composeRule.onNodeWithText("회복 구간 목표 심박").assertIsDisplayed()
        composeRule.onNodeWithText("114~133bpm").assertIsDisplayed()
        composeRule.onAllNodesWithText("추정", substring = true).assertCountEquals(0)
    }

    @Test
    fun estimatedHeartRateIsMarked() {
        val user = IntervalSamples.USER_C.copy(heartRateBasis = HeartRateBasis(190, estimated = true))
        show(plan(IntervalSamples.input(user)))

        composeRule.onNodeWithText("152~171bpm 추정").assertIsDisplayed()
        composeRule.onNodeWithText("114~133bpm 추정").assertIsDisplayed()
        composeRule.onNodeWithText("최대 심박 190bpm으로 추정", substring = true).assertIsDisplayed()
    }

    @Test
    fun sectionHasNoButton() {
        show(plan(IntervalSamples.input(IntervalSamples.USER_C)))

        composeRule.onAllNodes(hasClickAction()).assertCountEquals(0)
    }
}
