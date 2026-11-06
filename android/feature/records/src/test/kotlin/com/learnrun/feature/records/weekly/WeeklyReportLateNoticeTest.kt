package com.learnrun.feature.records.weekly

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.weeklyreport.WeeklyAi
import com.learnrun.core.domain.weeklyreport.WeeklyReport
import com.learnrun.core.fixtures.records.WeeklyReportScenario
import com.learnrun.core.fixtures.records.WeeklyReportScenarios
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.TimeZone
import java.util.UUID

// 018 T061: 상세의 집계 기준 시각과 늦은 러닝 안내(FR-013, quickstart W12), AI 글이 없는 리포트(FR-025, W10).
// FAILED·TIMED_OUT·REJECTED는 core:data가 모두 WeeklyAi.Hidden으로 옮기므로(T038) 화면은 그 하나로 확인한다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class WeeklyReportLateNoticeTest {
    @get:Rule
    val compose = createComposeRule()

    private val best: RunId = Id(UUID.fromString("00000000-0000-4000-8000-0000000018b1"))
    private val worst: RunId = Id(UUID.fromString("00000000-0000-4000-8000-0000000018b2"))
    private val defaultZone = TimeZone.getDefault()

    @Before
    fun seoul() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"))
    }

    @After
    fun restoreZone() {
        TimeZone.setDefault(defaultZone)
    }

    @Test
    fun `이후 들어온 러닝이 있으면 집계 기준 시각과 안내를 보인다`() {
        show(report(WeeklyReportScenario.NORMAL).copy(aggregatedAt = Instant.parse("2026-10-28T18:05:00Z"), hasLaterRuns = true))

        compose.onNodeWithTag("weekly_report_basis").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("10월 29일 03:05 기준").assertIsDisplayed()
        compose.onNodeWithText("이후 들어온 러닝은 이 리포트에 없어요").assertIsDisplayed()
    }

    @Test
    fun `이후 들어온 러닝이 없으면 집계 기준 시각만 보인다`() {
        show(report(WeeklyReportScenario.NORMAL))

        compose.onNodeWithText("10월 26일 03:05 기준").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("이후 들어온 러닝은 이 리포트에 없어요").assertCountEquals(0)
    }

    @Test
    fun `AI 글이 없는 리포트는 AI 자리 없이 수치와 카드와 안내만 보이고 오류 문구가 없다`() {
        show(report(WeeklyReportScenario.AI_HIDDEN).copy(hasLaterRuns = true))

        compose.onNodeWithText("3회 · 12.4km · 1시간 18분").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("weekly_report_pick_BEST").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("weekly_report_pick_WORST").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithTag("weekly_report_trends").assertCountEquals(0)
        compose.onAllNodesWithTag("weekly_report_plan").assertCountEquals(0)
        compose.onAllNodesWithText("지난주 3회 12.4km를 1시간 18분 동안 달렸어요.").assertCountEquals(0)
        compose.onNodeWithText("이후 들어온 러닝은 이 리포트에 없어요").performScrollTo().assertIsDisplayed()
        listOf("오류", "실패했어요", "시간 초과", "다시 시도", "만들지 못했어요", "검사").forEach {
            compose.onAllNodesWithText(it, substring = true).assertCountEquals(0)
        }
    }

    private fun report(scenario: WeeklyReportScenario): WeeklyReport {
        val report = WeeklyReportScenarios.generate(scenario, best, worst)
        check(scenario != WeeklyReportScenario.AI_HIDDEN || report.ai == WeeklyAi.Hidden)
        return report
    }

    private fun show(report: WeeklyReport) {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                WeeklyReportDetailScreen(WeeklyReportDetailState(report, loaded = true), {}, {})
            }
        }
    }
}
