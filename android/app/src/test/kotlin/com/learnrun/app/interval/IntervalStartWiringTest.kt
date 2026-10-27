package com.learnrun.app.interval

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.app.navigation.FakeTodayRunPlanReader
import com.learnrun.app.navigation.LearnRunNavHost
import com.learnrun.app.navigation.LearnRunRoutes
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.interval.IntervalPlan
import com.learnrun.core.domain.interval.IntervalPolicy
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.tracking.NoPolicyInput
import com.learnrun.core.domain.tracking.RunPolicyKey
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.FakeRunSessionController
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.interval.plan.IntervalPlanSectionTestTags
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/**
 * 007 T035: 005 시작 화면과 007 구성 slot·006 시작 요청이 이어지는지 실제 앱 NavHost로 확인한다.
 * 연결 코드는 005(`PreRunRoute`·`ObservePreRunState`)와 앱(`LearnRunNavHost`)이 만들고, 007은 결과만 본다.
 * 시작 요청이 Room에 계획 구간과 함께 저장되는 실제 006·001 경로는 `StartRunIntegrationTest`가 본다.
 * 여기서는 같은 요청을 006이 시작 때 부르는 [IntervalPolicy.initialRecord]에 넣어 저장할 값을 확인한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class IntervalStartWiringTest {
    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()
    private val ids = SeededIdGenerator(70035)
    private val owner = ids.newId()
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, owner)
    private val profiles = InMemoryProfileRepository(owner, clock, ids)
    private val controller = FakeRunSessionController(ids)
    private lateinit var nav: NavHostController

    @Test
    fun `인터벌을 고르면 구성 구역이 펼쳐지고 시작 버튼이 INTERVAL 정책과 같은 계획을 006에 넘긴다`() {
        show()
        composeRule.onNodeWithTag(IntervalPlanSectionTestTags.SECTION).assertDoesNotExist()
        composeRule.onNodeWithTag(INTERVAL_TOGGLE).performScrollTo().performClick()
        composeRule.onNodeWithTag(IntervalPlanSectionTestTags.SECTION).performScrollTo().assertIsDisplayed()

        val request = startAndCapture()
        assertEquals(RunKind.INTERVAL, request.start.kind)
        assertEquals(RunPolicyKey.INTERVAL, request.policy)
        val plan = request.policyInput as IntervalPlan
        // 기본 구성(FR-002): 워밍업, 빠른·회복 6회, 쿨다운.
        assertEquals(SegmentKind.WARMUP, plan.segments.first().kind)
        assertEquals(SegmentKind.COOLDOWN, plan.segments.last().kind)
        assertEquals(6, plan.repetitions)

        // 006이 시작 때 run에 함께 저장하는 계획 구간·요약.
        val supplement = requireNotNull(IntervalPolicy.initialRecord(plan, startSnapshot(request)))
        assertEquals(plan.segments.map { it.plannedMs }, supplement.intervals.map { it.plannedMs })
        assertEquals(plan.segments.map { it.targetPace }, supplement.intervals.map { it.targetPace })
        assertTrue(supplement.intervals.all { it.startedAt == null && it.endedAt == null })
        val summary = requireNotNull(supplement.intervalSummary)
        assertEquals(plan.repetitions * 2, summary.plannedWorkSegments)
    }

    @Test
    fun `인터벌을 고른 뒤 기록 도전으로 바꾸면 구성이 접히고 인터벌 없이 도전으로 시작한다`() {
        show()
        composeRule.onNodeWithTag(INTERVAL_TOGGLE).performScrollTo().performClick()
        composeRule.onNodeWithTag(IntervalPlanSectionTestTags.SECTION).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(CHALLENGE_TOGGLE).performScrollTo().performClick()
        composeRule.onNodeWithTag(IntervalPlanSectionTestTags.SECTION).assertDoesNotExist()

        assertChallengeWithoutInterval(startAndCapture())
    }

    @Test
    fun `인터벌이 예정된 회차에서 기록 도전을 고르면 인터벌 없이 도전으로 시작한다`() {
        show(PreRunPlans.ready(bundle).copy(defaultSelection = RunSelection(RunSlotKind.INTERVAL)))
        composeRule.onNodeWithTag(IntervalPlanSectionTestTags.SECTION).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag(CHALLENGE_TOGGLE).performScrollTo().performClick()
        composeRule.onNodeWithTag(IntervalPlanSectionTestTags.SECTION).assertDoesNotExist()

        assertChallengeWithoutInterval(startAndCapture())
    }

    private fun assertChallengeWithoutInterval(request: RunStartRequest) {
        assertEquals(RunKind.CHALLENGE, request.start.kind)
        assertEquals(RunPolicyKey.STAGE, request.policy)
        assertEquals(NoPolicyInput, request.policyInput)
        assertNull(IntervalPolicy.initialRecord(request.policyInput, startSnapshot(request)))
    }

    private fun startAndCapture(): RunStartRequest {
        composeRule.onNodeWithText("달리기 시작").performClick()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.RUN, nav.currentDestination?.route) }
        return controller.startRequests.single()
    }

    private fun startSnapshot(request: RunStartRequest) =
        request.start.startSnapshot ?: requireNotNull(TrackingStarts.maintenance25Min(startedAt = clock.now()).startSnapshot)

    private fun show(plan: TodayRunPlan = PreRunPlans.ready(bundle)) =
        runTest {
            profiles.patch(
                ProfilePatch(
                    axis = Patch.Set(bundle.profile.axis),
                    goal = Patch.Set(bundle.profile.goal),
                    experience = Patch.Set(bundle.profile.experience),
                    weeklyFrequency = Patch.Set(bundle.profile.weeklyFrequency),
                    defaultPhonePosition = Patch.Set(PhonePosition.HAND),
                    defaultRunMode = Patch.Set(RunMode.PHONE),
                ),
            )
            val reader = FakeTodayRunPlanReader(plan)
            composeRule.setContent {
                nav = rememberNavController()
                LearnRunTheme(darkTheme = false) {
                    LearnRunNavHost(
                        navController = nav,
                        todayRunPlanReader = reader,
                        profiles = profiles,
                        stageAccountId = owner,
                        preRunDrafts = Drafts(),
                        preRunClock = clock,
                        preRunIds = ids,
                        preRunController = controller,
                        preRunGps = MutableStateFlow(GpsStatus.READY),
                    )
                }
            }
            composeRule.runOnUiThread { nav.navigate(LearnRunRoutes.STAGE_RUN_START) }
            composeRule.onNodeWithTag("checkin_pain_no").performScrollTo().performClick()
            composeRule.onNodeWithTag("checkin_fatigue_2").performScrollTo().performClick()
            composeRule.onNodeWithTag("checkin_confirm").performScrollTo().performClick()
        }

    private class Drafts : PreRunDraftRepository {
        var value: PreRunDraft? = null

        override suspend fun get() = DomainResult.Success(value)

        override suspend fun save(draft: PreRunDraft): DomainResult<Unit> {
            value = draft
            return DomainResult.Success(Unit)
        }

        override suspend fun discardOnExit(): DomainResult<Unit> = DomainResult.Success(Unit)

        override suspend fun complete(): DomainResult<Unit> {
            value = null
            return DomainResult.Success(Unit)
        }
    }

    private companion object {
        const val INTERVAL_TOGGLE = "stage_selection_interval"
        const val CHALLENGE_TOGGLE = "stage_selection_challenge"
    }
}
