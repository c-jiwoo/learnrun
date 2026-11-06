package com.learnrun.feature.prerun

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.learnrun.core.designsystem.format.TimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.model.PendingReplacement
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.feature.prerun.section.PreRunHeader
import com.learnrun.feature.prerun.section.TodayRunCard
import com.learnrun.feature.prerun.section.goalText
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/** 헤더의 단계, 카드의 이번 주 회차, 목표 문구 단위와 예약 교체 미리보기를 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TodayRunCardTest {
    @get:Rule val composeRule = createComposeRule()
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val plan =
        PreRunPlans.ready(
            SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, SeededIdGenerator(5021).newId()),
        )
    private val target = requireNotNull(plan.maintenance)

    private fun show(
        goal: Goal,
        replacement: PendingReplacement? = null,
    ) {
        composeRule.setContent {
            LearnRunTheme(darkTheme = false) {
                val state =
                    PreRunState(
                        PreRunScreenMode.STAGE,
                        todayPlan = plan.copy(pendingReplacement = replacement),
                        resolvedTarget = target.copy(axis = goal.axis, goal = goal),
                        weekOrdinal = 1,
                    )
                // 헤더는 단계만, 목표·회차·페이스와 예약 교체 안내는 카드가 보여 준다.
                Column {
                    PreRunHeader(state, onBack = {})
                    TodayRunCard(state) {}
                }
            }
        }
    }

    @Test
    fun `헤더 제목은 단계만 보이고 카드 제목은 스테이지 정보이며 회차 줄은 없다`() {
        show(Goal(Axis.DISTANCE, distanceMeters = 1500.0))
        composeRule.onNodeWithText("스테이지 ${target.selectedStageNumber}").assertIsDisplayed()
        composeRule.onNodeWithText("스테이지 ${target.selectedStageNumber} · ", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("스테이지 정보").assertIsDisplayed()
        composeRule.onNodeWithText("이번 주 1번째 러닝").assertDoesNotExist()
    }

    // 목표·목표 페이스는 단계 선택(004 RunSelectionPanel)이 보여 준다. 여기서는 예약 교체 미리보기에 쓰는 목표 문구만 확인한다.
    @Test
    fun `거리 목표는 소수 킬로미터를 잘라내지 않는다`() {
        assertEquals("1.5km 달리기", goalText(Goal(Axis.DISTANCE, distanceMeters = 1500.0), TimeFormatter()))
    }

    @Test
    fun `기록 목표는 거리와 목표 시간을 함께 표시한다`() {
        assertEquals(
            "5km · 목표 25:00",
            goalText(Goal(Axis.RECORD, distanceMeters = 5000.0, targetTimeMs = 1_500_000L), TimeFormatter()),
        )
    }

    @Test
    fun `예약 교체의 단계 목표 페이스를 현재 목표와 구분해서 미리 보여준다`() {
        val replacement = PendingReplacement(3, Goal(Axis.DURATION, durationMs = 900_000L), target.paceRange)
        show(target.goal, replacement)
        composeRule.onNodeWithText("다음 러닝부터 스테이지 3 목표로 바뀌어요").assertIsDisplayed()
        composeRule.onNodeWithText("새 목표 15:00 이어 달리기").assertIsDisplayed()
        composeRule.onNodeWithText("새 목표 페이스", substring = true).assertIsDisplayed()
    }
}
