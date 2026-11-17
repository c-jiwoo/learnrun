package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.prerun.model.PreRunMode
import com.learnrun.core.domain.stage.TodayRunPlanReadException
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.assessment.locked.StageLockedTestTags
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
// 기본 Robolectric 화면(320×470dp)은 실제 폰보다 작아 홈 아래 안내 카드가 섬 노드를 덮는다. 섬을 눌러 단계 시트를 열 수 있게 폰 크기로 띄운다.
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class StageHomeNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController

    private fun show(
        reader: TodayRunPlanReader,
        drafts: PreRunDraftRepository? = null,
    ) {
        composeRule.setContent {
            navController = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = false,
                    todayRunPlanReader = reader,
                    navController = navController,
                    stageAccountId = if (drafts == null) null else Id(UUID.fromString("bd42fbf5-b242-4cbb-8b31-1dff759a8765")),
                    preRunDrafts = drafts,
                )
            }
        }
    }

    @Test
    fun homeConflictShowsRetryAndRecovers() {
        var attempts = 0
        val source =
            object : TodayRunPlanReader {
                override fun observe() =
                    flow {
                        attempts++
                        if (attempts == 1) throw TodayRunPlanReadException(DomainError.Validation("STAGE_LADDER_CONFLICT"))
                        emit(readyStagePlan())
                        awaitCancellation()
                    }
            }
        show(source)
        composeRule.onNodeWithTag("stage_load_error").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_loading").assertDoesNotExist()
        composeRule.onNodeWithText("홈 정보를 불러오지 못했어요").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(1, attempts) }
        composeRule.onNodeWithTag("stage_load_retry").assertIsEnabled().performClick()
        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("5", substring = true)
        composeRule.onNodeWithTag("stage_load_error").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(2, attempts) }
    }

    @Test
    fun `첫 plan 방출 전에는 잠금이나 출발 버튼 대신 로딩을 표시한다`() {
        val reader = FakeTodayRunPlanReader()
        show(reader)
        composeRule.onNodeWithTag("stage_loading").assertIsDisplayed()
        composeRule.onNodeWithTag(StageLockedTestTags.START).assertDoesNotExist()
        composeRule.onNodeWithTag("stage_start_run").assertDoesNotExist()

        composeRule.runOnIdle { reader.publish(readyStagePlan()) }
        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("5", substring = true)
        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20", substring = true)
    }

    @Test
    fun `홈은 reader의 최신 주간 안내와 목표를 표시한다`() {
        val reader = FakeTodayRunPlanReader(readyStagePlan())
        show(reader)
        composeRule.runOnIdle { reader.publish(readyStagePlan(completedRuns = 2, current = 6)) }

        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("6", substring = true)
        // 요약 카드 첫 칸은 "현재"가 아니라 "적정 스테이지"다(S15P31E104-662).
        composeRule.onNodeWithText("적정 스테이지", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("적정 스테이지 6,", substring = true).assertIsDisplayed()
        // 오늘 추천 회차(기록 도전) 섬을 눌러 단계 시트를 연다.
        openSheet("stage_node_next")
        composeRule.onNodeWithTag("stage_next_kind").assertTextContains("기록 도전", substring = true)
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("24", substring = true)
    }

    @Test
    fun `홈 출발은 스테이지 준비로 가고 선택은 최신 plan으로 해석한다`() {
        val reader = FakeTodayRunPlanReader(readyStagePlan())
        show(reader)
        openStageStart()
        composeRule.runOnIdle {
            assertEquals(LearnRunRoutes.STAGE_RUN_START, navController.currentDestination?.route)
            assertEquals(null, navController.currentBackStackEntry?.arguments?.getString(LearnRunRoutes.STAGE_RUN_CHALLENGE))
        }
        // 지금 스테이지로 달리면 스테이지 줄이 없다(2026-11-16).
        composeRule.onNodeWithTag("stage_selection_stage").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()

        composeRule.runOnIdle { reader.publish(readyStagePlan(current = 6)) }
        composeRule.onNodeWithTag("stage_selection_stage").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("22", substring = true)
    }

    @Test
    fun `출발 버튼을 빠르게 두 번 눌러도 준비 화면은 하나만 쌓여 뒤로가기 한 번에 홈으로 간다`() {
        show(FakeTodayRunPlanReader(readyStagePlan()))
        if (composeRule.onAllNodesWithTag("stage_start_run").fetchSemanticsNodes().isEmpty()) openSheet("stage_node_current")
        val click =
            composeRule
                .onNodeWithTag("stage_start_run")
                .fetchSemanticsNode()
                .config[SemanticsActions.OnClick]
                .action!!
        // 같은 프레임 안에서 두 번 누른다. 첫 이동 뒤 홈이 아직 화면에 남아 있는 사이에 두 번째 누름이 들어온 경우다.
        composeRule.runOnUiThread {
            click()
            click()
        }
        composeRule.runOnIdle {
            assertEquals(LearnRunRoutes.STAGE_RUN_START, navController.currentDestination?.route)
            navController.popBackStack()
            assertEquals(LearnRunRoutes.STAGE, navController.currentDestination?.route)
        }
    }

    @Test
    fun `홈에서 잠긴 스테이지를 골라 그 스테이지 기록 도전 준비로 간다`() {
        show(FakeTodayRunPlanReader(readyStagePlan()))
        openChallengeStart(8)

        composeRule.runOnIdle {
            assertEquals(LearnRunRoutes.STAGE_RUN_START, navController.currentDestination?.route)
            assertEquals("8", navController.currentBackStackEntry?.arguments?.getString(LearnRunRoutes.STAGE_RUN_CHALLENGE))
        }
        composeRule.onNodeWithTag("stage_selection_stage").assertTextContains("도전 스테이지", substring = true)
        composeRule.onNodeWithTag("stage_selection_stage").assertTextContains("도전 스테이지 8 · 현재 5")
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("26", substring = true)
        composeRule.onNodeWithTag("stage_selection_to_maintenance").performScrollTo().performClick()
        composeRule.onNodeWithTag("stage_selection_stage").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
    }

    @Test
    fun `도전 단계 route 인자는 숫자만 받고 없으면 기본 선택으로 연다`() {
        assertEquals("run-start/stage", LearnRunRoutes.stageRunStart())
        assertEquals("run-start/stage?challenge=8", LearnRunRoutes.stageRunStart(8))
        assertEquals("run-start/stage?lower=3", LearnRunRoutes.stageRunStart(lowerStage = 3))
        show(FakeTodayRunPlanReader(readyStagePlan()))
        composeRule.runOnUiThread { navController.navigate("run-start/stage?challenge=abc") }

        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE_RUN_START, navController.currentDestination?.route) }
        composeRule.onNodeWithTag("stage_selection_stage").assertDoesNotExist()
    }

    @Test
    fun `새 출발 준비 진입은 이전 선택을 이어 쓰지 않는다`() {
        show(FakeTodayRunPlanReader(readyStagePlan()))
        openChallengeStart(6)
        composeRule.onNodeWithTag("stage_selection_stage").assertTextContains("도전 스테이지", substring = true)
        composeRule.runOnUiThread { navController.popBackStack() }
        composeRule.runOnUiThread { navController.navigate(LearnRunRoutes.stageRunStart()) }

        composeRule.onNodeWithTag("stage_selection_stage").assertDoesNotExist()
    }

    @Test
    fun `체크인을 마친 뒤 돌아오면 홈에서 고른 지난 단계와 체크인을 복원한다`() {
        val drafts = Drafts()
        show(FakeTodayRunPlanReader(readyStagePlan()), drafts)
        // 스테이지는 홈 섬 시트에서만 고른다. 지난 단계 섬을 눌러 출발하면 route 인자로 넘어간다.
        composeRule.onNodeWithTag("stage_node_previous").performClick()
        composeRule.onNodeWithTag("stage_start_run").performClick()
        composeRule.runOnIdle {
            assertEquals("4", navController.currentBackStackEntry?.arguments?.getString(LearnRunRoutes.STAGE_RUN_LOWER))
        }
        composeRule.onNodeWithTag("stage_selection_picker").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_stage").assertTextContains("스테이지 4 · 현재 5")
        composeRule.onNodeWithTag("checkin_pain_no").performScrollTo().performClick()
        composeRule.onNodeWithTag("checkin_fatigue_2").performScrollTo().performClick()
        composeRule.onNodeWithContentDescription("뒤로").performClick()
        composeRule.onNodeWithTag("stage_start_run").performClick()
        composeRule.onNodeWithTag("stage_selection_stage").assertTextContains("스테이지 4 · 현재 5")
        composeRule.onNodeWithTag("checkin_pain_no").performScrollTo().assertIsSelected()
        composeRule.onNodeWithTag("checkin_fatigue_2").performScrollTo().assertIsSelected()
    }

    // S15P31E104-573: 러닝을 마쳐 계획이 바뀐 뒤 홈에 돌아오면 달리기 전에 열었던 시트를 다시 열지 않는다.
    @Test
    fun `러닝을 마쳐 계획이 바뀌면 홈에서 지난 시트를 다시 열지 않는다`() {
        val plan = readyStagePlan().copy(version = 1)
        val reader = FakeTodayRunPlanReader(plan)
        show(reader)
        composeRule.onNodeWithTag("stage_node_previous").performClick()
        composeRule.onNodeWithTag("stage_start_run").performClick()
        composeRule.onNodeWithContentDescription("뒤로").performClick()
        // 준비 화면에서 뒤로 오면 시트는 그대로다(위 테스트와 같은 의도).
        composeRule.onNodeWithTag("stage_start_run").assertIsDisplayed()

        composeRule.runOnIdle { reader.publish(readyStagePlan(completedRuns = 1).copy(version = 2)) }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("stage_start_run").assertDoesNotExist()
    }

    // S15P31E104-594: 도전이 오늘 추천이어도 홈의 현재 스테이지 시트(기록 유지)에서 출발하면 현재 스테이지 기록 유지 준비를 연다(QA 5차 F63).
    @Test
    fun `도전이 추천이어도 현재 스테이지 시트에서 출발하면 기록 유지 준비를 연다`() {
        show(FakeTodayRunPlanReader(readyStagePlan(completedRuns = 2)))
        composeRule.onNodeWithTag("stage_node_current").performClick()
        composeRule.onNodeWithTag("stage_start_run").performClick()

        composeRule.runOnIdle {
            assertEquals("true", navController.currentBackStackEntry?.arguments?.getString(LearnRunRoutes.STAGE_RUN_MAINTENANCE))
        }
        composeRule.onNodeWithTag("stage_selection_stage").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20", substring = true)
    }

    @Test
    fun `선택 없이 들어오면 지금처럼 오늘 추천인 도전으로 연다`() {
        show(FakeTodayRunPlanReader(readyStagePlan(completedRuns = 2)))
        composeRule.runOnUiThread { navController.navigate(LearnRunRoutes.stageRunStart()) }

        composeRule.onNodeWithTag("stage_selection_stage").assertTextContains("도전 스테이지", substring = true)
        composeRule.onNodeWithTag("stage_selection_stage").assertTextContains("6", substring = true)
    }

    @Test
    fun `마지막 기본 도전 회차도 현재 단계 기록 유지로 바꿀 수 있다`() {
        show(FakeTodayRunPlanReader(readyStagePlan(completedRuns = 2)))
        // 오늘 추천(도전)으로 여는 진입이다. 현재 스테이지 시트는 이제 기록 유지로 연다(S15P31E104-594).
        openRecommendedStart()
        composeRule.onNodeWithTag("stage_selection_stage").assertTextContains("도전 스테이지", substring = true)
        composeRule.onNodeWithTag("stage_selection_stage").assertTextContains("6", substring = true)

        composeRule.onNodeWithTag("stage_selection_to_maintenance").performScrollTo().performClick()
        composeRule.onNodeWithTag("stage_selection_stage").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("20", substring = true)
    }

    @Test
    fun `선택한 도전이 더 이상 유효하지 않으면 현재 단계 유지로 돌아간다`() {
        val reader = FakeTodayRunPlanReader(maximumStagePlan(atMaximum = false))
        show(reader)
        openRecommendedStart()
        composeRule.onNodeWithTag("stage_selection_stage").assertTextContains("도전 스테이지", substring = true)
        composeRule.runOnIdle {
            reader.publish(maximumStagePlan())
        }

        composeRule.onNodeWithTag("stage_selection_stage").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("70", substring = true)
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_invalid").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_locked").assertDoesNotExist()
    }

    @Test
    fun `첫 측정 잠금 버튼은 FIRST 측정 준비로 간다`() {
        show(FakeTodayRunPlanReader(TodayRunPlan(1L, StageReadiness.NEEDS_FIRST_ASSESSMENT)))
        composeRule.onNodeWithTag(StageLockedTestTags.START).performClick()

        composeRule.onNodeWithTag("run_start_assessment_first").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_selection_maintenance").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.FIRST_ASSESSMENT_START, navController.currentDestination?.route) }
    }

    @Test
    fun `첫 측정 잠금은 제목과 문구·버튼을 한 묶음으로 화면 가운데에 둔다`() {
        show(FakeTodayRunPlanReader(TodayRunPlan(1L, StageReadiness.NEEDS_FIRST_ASSESSMENT)))
        val title = composeRule.onNodeWithText("스테이지가 아직 잠겨 있어요").getUnclippedBoundsInRoot()
        val message = composeRule.onNodeWithText("실력 측정을 마치면 스테이지가 열려요").getUnclippedBoundsInRoot()
        val screen = composeRule.onNodeWithTag(NavigationTestTags.STAGE_LOCKED).getUnclippedBoundsInRoot()

        // 제목 바로 아래(8dp 안쪽)에 문구가 오고, 제목은 화면 맨 위가 아니라 묶음째 가운데로 내려와 있다(2026-11-16).
        assertTrue(message.top - title.bottom <= 8.dp + 1.dp)
        assertTrue(title.top - screen.top > 48.dp)
    }

    @Test
    fun `첫 측정 잠금은 다른 탭 이용 후에도 유지되고 자유 달리기를 노출하지 않는다`() {
        show(FakeTodayRunPlanReader(TodayRunPlan(1L, StageReadiness.NEEDS_FIRST_ASSESSMENT)))
        composeRule.onNodeWithTag(StageLockedTestTags.LOCKED).assertIsDisplayed()
        composeRule.onNodeWithText("실력 측정을 마치면 스테이지가 열려요").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_start_run").assertDoesNotExist()
        for (tab in listOf(TopLevelDestination.RECORDS, TopLevelDestination.SETTINGS)) {
            composeRule.onNodeWithTag(NavigationTestTags.tab(tab)).performClick()
            composeRule.runOnIdle { assertTrue(navController.currentDestination!!.hierarchy.any { it.route == tab.route }) }
            composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.STAGE)).performClick()
            composeRule.onNodeWithTag(StageLockedTestTags.START).assertIsDisplayed()
            composeRule.onNodeWithTag("stage_start_run").assertDoesNotExist()
        }
    }

    @Test
    fun `여정 마지막 단계의 다음 목표 정하기는 다음 목표 화면으로 가고 뒤로 오면 준비 화면이 남는다`() {
        show(FakeTodayRunPlanReader(maximumStagePlan()))
        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("60", substring = true)
        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_start_run").assertIsEnabled()
        openStageStart()
        composeRule.onNodeWithTag("stage_selection_stage").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("70", substring = true)
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_next_goal").performScrollTo().performClick()

        composeRule.onNodeWithTag(NavigationTestTags.NEXT_GOAL).assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.NEXT_GOAL, navController.currentDestination?.route) }
        composeRule.runOnUiThread { navController.popBackStack() }
        composeRule.onNodeWithTag("stage_selection_next_goal").assertIsDisplayed()
    }

    // T157: 홈 안내 카드의 다음 목표 정하기도 같은 화면으로 간다(FR-039).
    @Test
    fun `홈 안내 카드의 다음 목표 정하기는 다음 목표 화면을 연다`() {
        show(FakeTodayRunPlanReader(maximumStagePlan()))
        composeRule.onNodeWithTag("stage_home_next_goal").performScrollTo().performClick()

        composeRule.onNodeWithTag(NavigationTestTags.NEXT_GOAL).assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.NEXT_GOAL, navController.currentDestination?.route) }
    }

    @Test
    fun `240분 상한에서도 홈과 현재 단계 유지 선택이 열려 있다`() {
        show(FakeTodayRunPlanReader(maximumStagePlan(firstStage = 1, firstDurationMs = 14_340_000)))
        composeRule.onNodeWithTag("stage_current_stage").assertTextContains("2", substring = true)
        openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_start_run").assertIsEnabled()
        openStageStart()
        composeRule.onNodeWithTag("stage_selection_stage").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_goal").assertTextContains("240", substring = true)
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_next_goal").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("stage_selection_locked").assertDoesNotExist()
    }

    @Test
    fun `준비 중 첫 측정이 필요해지면 FIRST 측정 준비로 전환한다`() {
        val reader = FakeTodayRunPlanReader(readyStagePlan())
        show(reader)
        openStageStart()
        composeRule.runOnIdle { reader.publish(TodayRunPlan(9L, StageReadiness.NEEDS_FIRST_ASSESSMENT)) }

        composeRule.onNodeWithTag("run_start_assessment_first").assertIsDisplayed()
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
    }

    @Test
    fun `준비 중 온보딩이 필요해지면 온보딩으로 전환한다`() {
        val reader = FakeTodayRunPlanReader(readyStagePlan())
        show(reader)
        openStageStart()
        composeRule.runOnIdle { reader.publish(TodayRunPlan(9L, StageReadiness.NEEDS_ONBOARDING)) }
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.ONBOARDING, navController.currentDestination?.route) }
    }

    @Test
    fun `사다리 선택이 필요한데 결과가 없으면 첫 측정으로 추측하지 않고 오류를 보여준다`() {
        val reader = FakeTodayRunPlanReader(readyStagePlan())
        show(reader)
        openStageStart()
        composeRule.runOnIdle { reader.publish(TodayRunPlan(9L, StageReadiness.NEEDS_LADDER_SELECTION)) }
        composeRule.onNodeWithText("선택할 측정 결과를 불러오지 못했어요. 홈으로 돌아가 다시 시도해 주세요").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE_RUN_START, navController.currentDestination?.route) }
    }

    // 홈 출발은 섬 노드를 눌러 연 단계 시트 안에 있다.
    private fun openSheet(nodeTag: String) {
        composeRule.onNodeWithTag(nodeTag).performClick()
        composeRule.waitForIdle()
    }

    // 선택 없이 여는 진입(알림 등). 오늘의 기본 선택으로 열리므로 도전이 추천이면 도전 준비다.
    private fun openRecommendedStart() {
        composeRule.runOnUiThread { navController.navigate(LearnRunRoutes.stageRunStart()) }
        composeRule.waitForIdle()
    }

    private fun openStageStart() {
        if (composeRule.onAllNodesWithTag("stage_start_run").fetchSemanticsNodes().isEmpty()) openSheet("stage_node_current")
        composeRule.onNodeWithTag("stage_start_run").performClick()
    }

    // 홈 전체 여정에서 위 단계 섬을 골라 그 단계 시트의 기록 도전 준비를 누른다.
    private fun openChallengeStart(stage: Int) {
        composeRule.onNodeWithTag("stage_home_banner").performClick()
        composeRule.onNodeWithTag("stage_journey_node_$stage").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("stage_next_kind").assertTextContains("기록 도전", substring = true)
        composeRule.onNodeWithTag("stage_start_run").performClick()
    }

    private class Drafts : PreRunDraftRepository {
        private var value: PreRunDraft? = null

        override suspend fun get(): DomainResult<PreRunDraft?> = DomainResult.Success(value)

        override suspend fun save(draft: PreRunDraft): DomainResult<Unit> {
            value = draft
            return DomainResult.Success(Unit)
        }

        override suspend fun discardOnExit(): DomainResult<Unit> {
            if (value?.mode == PreRunMode.ASSESSMENT || value?.checkInCompletedAt == null) value = null
            return DomainResult.Success(Unit)
        }

        override suspend fun complete(): DomainResult<Unit> {
            value = null
            return DomainResult.Success(Unit)
        }
    }
}
