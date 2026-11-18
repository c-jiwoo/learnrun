package com.learnrun.feature.records.weekly

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.weeklyreport.WeeklyAi
import com.learnrun.core.domain.weeklyreport.WeeklyGoal
import com.learnrun.core.domain.weeklyreport.WeeklyGoalStatus
import com.learnrun.core.domain.weeklyreport.WeeklyReport
import com.learnrun.core.domain.weeklyreport.WeeklyReportListItem
import com.learnrun.core.domain.weeklyreport.WeeklyReportRefresh
import com.learnrun.core.fixtures.records.FakeWeeklyReportRepository
import com.learnrun.core.fixtures.records.WeeklyReportScenario
import com.learnrun.core.fixtures.records.WeeklyReportScenarios
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.util.UUID

// 018 T039: 주간 리포트 목록·상세(FR-015~FR-020·FR-025·FR-028). 시안이 없어 문구·순서·생략·누름 동작으로 확인한다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class WeeklyReportScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val best: RunId = Id(UUID.fromString("00000000-0000-4000-8000-0000000018b1"))
    private val worst: RunId = Id(UUID.fromString("00000000-0000-4000-8000-0000000018b2"))

    @Test
    fun `목록은 주 기간과 횟수 총 거리를 보이고 읽지 않은 리포트에만 새 리포트를 붙인다`() {
        var opened: LocalDate? = null
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                WeeklyReportListScreen(
                    WeeklyReportListState(
                        listOf(
                            WeeklyReportListItem(LocalDate.parse("2026-10-19"), 3, 12_400.0, isNew = true),
                            WeeklyReportListItem(LocalDate.parse("2026-10-12"), 2, 8_000.0, isNew = false),
                        ),
                    ),
                    onBack = {},
                    onOpen = { opened = it },
                )
            }
        }

        compose.onNodeWithText("10월 19일 ~ 10월 25일").assertIsDisplayed()
        compose.onNodeWithText("3회").assertIsDisplayed()
        compose.onNodeWithText("12.4km").assertIsDisplayed()
        compose.onNodeWithText("리포트 열기").assertIsDisplayed()
        // 빈 목록 안내와 같은 말이라 목록 위 안내 줄은 두지 않는다.
        compose.onAllNodesWithText("월요일 아침마다 지난주 리포트가 나와요").assertCountEquals(0)
        compose.onNodeWithText("10월 12일 ~ 10월 18일").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("2회 · 8.0km").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("새 리포트").assertCountEquals(1)

        compose.onNodeWithText("리포트 열기").performScrollTo().performClick()
        assertEquals(LocalDate.parse("2026-10-19"), opened)
        compose.onNodeWithText("10월 12일 ~ 10월 18일").performScrollTo().performClick()
        assertEquals(LocalDate.parse("2026-10-12"), opened)
    }

    @Test
    fun `리포트가 없으면 빈 안내를 보인다`() {
        compose.setContent {
            LearnRunTheme(darkTheme = false) { WeeklyReportListScreen(WeeklyReportListState(emptyList()), {}, {}) }
        }

        compose.onNodeWithText("아직 주간 리포트가 없어요").assertIsDisplayed()
    }

    @Test
    fun `상세는 한 주 요약 짚어보기 추세와 몸 상태 다음 주 계획 순서다`() {
        showDetail(WeeklyReportScenario.NORMAL)

        val order =
            listOf("weekly_report_summary", "weekly_report_picks", "weekly_report_trends", "weekly_report_plan").map {
                compose
                    .onNodeWithTag(it)
                    .fetchSemanticsNode()
                    .positionInRoot.y
            }
        assertEquals(order.sorted(), order)
        visible("이 주에 3회 달렸어요")
        listOf("12.4km", "1시간 18분").forEach { visible(it) }
        visible("3/3")
        // 횟수는 제목이, 달성은 주간 목표 칸이 말해 횟수 칸과 달성 알약은 없다.
        listOf("주간 목표 달성", "달린 횟수").forEach { compose.onAllNodesWithText(it).assertCountEquals(0) }
        visible("전 주보다 1회 더")
        visible("지난주 3회 12.4km를 1시간 18분 동안 달렸어요.")
        visible("가장 좋았던 러닝")
        visible("아쉬웠던 러닝")
        visible("후반에 발걸음이 조금 느려졌어요.")
        visible("세 번째 러닝에서 기록 도전을 해 봐요.")
    }

    @Test
    fun `AI 글이 숨겨지면 수치와 카드만 보이고 오류 문구가 없다`() {
        showDetail(WeeklyReportScenario.AI_HIDDEN)

        visible("1시간 18분")
        compose.onNodeWithTag("weekly_report_pick_BEST").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithTag("weekly_report_trends").assertCountEquals(0)
        compose.onAllNodesWithTag("weekly_report_plan").assertCountEquals(0)
        compose.onAllNodesWithText("지난주 3회 12.4km를 1시간 18분 동안 달렸어요.").assertCountEquals(0)
        listOf("오류", "실패했어요", "다시 시도", "만들지 못했어요").forEach {
            compose.onAllNodesWithText(it, substring = true).assertCountEquals(0)
        }
    }

    @Test
    fun `짚어보기가 없으면 그 영역을 빼고 목표 해당 없음과 비교 없음 안내를 보인다`() {
        showDetail(WeeklyReportScenario.NO_PICKS)

        compose.onAllNodesWithTag("weekly_report_picks").assertCountEquals(0)
        visible("해당 없음")
        visible("비교할 지난 기록이 없어요")
        compose.onNodeWithTag("weekly_report_trends").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `목표를 못 채운 주는 달성 알약 없이 채운 수와 목표를 숫자 칸에 보인다`() {
        val report = WeeklyReportScenarios.generate(WeeklyReportScenario.NORMAL, best, worst)
        showReport(report.copy(summary = report.summary.copy(goal = WeeklyGoal(WeeklyGoalStatus.NOT_ACHIEVED, 2, 3))))

        visible("2/3")
        compose.onAllNodesWithText("주간 목표 달성").assertCountEquals(0)
        compose.onAllNodesWithText("해당 없음").assertCountEquals(0)
    }

    @Test
    fun `AI 추세만 있거나 계획만 있으면 코치 노트에 있는 쪽만 보인다`() {
        val report = WeeklyReportScenarios.generate(WeeklyReportScenario.NORMAL, best, worst)
        val sections = (report.ai as WeeklyAi.Shown).sections
        var shown by mutableStateOf(report.copy(ai = WeeklyAi.Shown(sections.copy(plan = emptyList()))))
        showReport { shown }

        compose.onNodeWithTag("weekly_report_trends").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithTag("weekly_report_plan").assertCountEquals(0)

        compose.runOnIdle { shown = report.copy(ai = WeeklyAi.Shown(sections.copy(trends = emptyList()))) }
        compose.onNodeWithTag("weekly_report_plan").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithTag("weekly_report_trends").assertCountEquals(0)

        compose.runOnIdle { shown = report.copy(ai = WeeklyAi.Shown(sections.copy(trends = emptyList(), plan = emptyList()))) }
        compose.onAllNodesWithText("AI가 이 주 기록을 읽고 썼어요").assertCountEquals(0)
    }

    @Test
    fun `짚어보기가 하나면 지난주 러닝 카드 하나다`() {
        showDetail(WeeklyReportScenario.ONE_PICK)

        visible("지난주 러닝")
        compose.onAllNodesWithText("아쉬웠던 러닝").assertCountEquals(0)
    }

    @Test
    fun `카드를 누르면 그 run 상세를 연다`() {
        val opened = mutableListOf<RunId>()
        showDetail(WeeklyReportScenario.NORMAL) { opened += it }

        compose.onNodeWithText("아쉬웠던 러닝").performScrollTo().performClick()
        compose.onNodeWithText("가장 좋았던 러닝").performScrollTo().performClick()

        assertEquals(listOf(worst, best), opened)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `상세가 보일 때만 한 번 읽음을 남기고 없으면 단건 조회를 한다`() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val week = WeeklyReportScenarios.WEEK
            val repository = FakeWeeklyReportRepository()
            val model = WeeklyReportDetailViewModel(week, repository)

            assertEquals(listOf(week), repository.refreshRequests)
            assertTrue(!repository.isRead(week))

            repository.put(WeeklyReportScenarios.generate(WeeklyReportScenario.NORMAL, best, worst))
            // 화면이 보이기 전에는 읽음을 남기지 않는다.
            assertTrue(!repository.isRead(week))
            model.setVisible(true)
            assertTrue(repository.isRead(week))
            model.setVisible(false)
            model.setVisible(true)
            assertEquals(
                week,
                model.state.value.report
                    ?.weekStart,
            )
            assertEquals(listOf(week), repository.refreshRequests)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `푸시로 연 주 리포트가 서버에 없으면 불러오는 중에서 멈추지 않고 없다고 알린다`() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val week = WeeklyReportScenarios.WEEK
            val model = WeeklyReportDetailViewModel(week, FakeWeeklyReportRepository())

            assertEquals(WeeklyReportRefresh.MISSING, model.state.value.refresh)
            compose.setContent { LearnRunTheme(darkTheme = false) { WeeklyReportDetailScreen(model.state.value, {}, {}, {}) } }
            compose.onNodeWithText("이 주 리포트가 없어요").assertIsDisplayed()
            compose.onAllNodesWithText("주간 리포트를 불러오는 중이에요").assertCountEquals(0)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `불러오지 못하면 다시 시도로 다시 조회하고 받으면 리포트를 보인다`() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        try {
            val week = WeeklyReportScenarios.WEEK
            val repository = FakeWeeklyReportRepository().apply { refreshResult = WeeklyReportRefresh.FAILED }
            val model = WeeklyReportDetailViewModel(week, repository)
            assertEquals(WeeklyReportRefresh.FAILED, model.state.value.refresh)

            compose.setContent {
                val live by model.state.collectAsState()
                LearnRunTheme(darkTheme = false) { WeeklyReportDetailScreen(live, {}, {}, model::retry) }
            }
            compose.onNodeWithText("리포트를 불러오지 못했어요").assertIsDisplayed()

            // 다시 시도를 누르면 한 번 더 조회한다. 그 뒤 리포트가 들어오면 실패 안내가 사라지고 리포트를 보인다.
            compose.onNodeWithText("다시 시도").performClick()
            compose.waitForIdle()
            assertEquals(listOf(week, week), repository.refreshRequests)
            repository.put(WeeklyReportScenarios.generate(WeeklyReportScenario.NORMAL, best, worst))
            compose.waitForIdle()
            compose.onAllNodesWithText("리포트를 불러오지 못했어요").assertCountEquals(0)
            assertEquals(
                week,
                model.state.value.report
                    ?.weekStart,
            )
            assertEquals(null, model.state.value.refresh)
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun showDetail(
        scenario: WeeklyReportScenario,
        onOpenRun: (RunId) -> Unit = {},
    ) {
        val report = WeeklyReportScenarios.generate(scenario, best, worst)
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                WeeklyReportDetailScreen(WeeklyReportDetailState(report, loaded = true), {}, onOpenRun, {})
            }
        }
    }

    private fun showReport(report: WeeklyReport) = showReport { report }

    private fun showReport(report: () -> WeeklyReport) {
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                WeeklyReportDetailScreen(WeeklyReportDetailState(report(), loaded = true), {}, {}, {})
            }
        }
    }

    private fun visible(text: String) {
        compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
    }
}
