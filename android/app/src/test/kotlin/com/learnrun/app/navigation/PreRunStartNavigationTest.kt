package com.learnrun.app.navigation

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.interval.HeartRateBasis
import com.learnrun.core.domain.interval.IntervalPlan
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PreRunDraft
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.domain.watch.WatchStatusProvider
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.prerun.FakeRunSessionController
import com.learnrun.core.fixtures.prerun.PreRunPlans
import com.learnrun.core.fixtures.watch.FakeWatchStatusProvider
import com.learnrun.feature.interval.plan.IntervalPlanSectionTestTags
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/** 앱 slot·체크인·시작 버튼·006 오류·화면 이동을 실제 005 코드로 검증한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class PreRunStartNavigationTest {
    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()
    private val ids = SeededIdGenerator(50271)
    private val owner = ids.newId()
    private val clock = FixedClock(Instant.parse("2026-10-22T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 1, clock, owner)
    private val profiles = InMemoryProfileRepository(owner, clock, ids)
    private val controller = FakeRunSessionController(ids)
    private val drafts = Drafts()
    private val runRequested = mutableStateOf(false)
    private val gps = MutableStateFlow(GpsStatus.READY)
    private lateinit var nav: NavHostController

    private val watchSender =
        com.learnrun.core.fixtures.watch
            .FakeWatchPrepSender(clock)
    private val stageStore =
        com.learnrun.core.fixtures.fake.InMemoryStageRepository(
            owner,
            clock,
            com.learnrun.core.fixtures.fake
                .InMemoryRunRepository(owner, clock, ids),
        )
    private val watchStages =
        object : com.learnrun.core.domain.port.StageRepository by stageStore {
            override suspend fun prepareStart(
                request: com.learnrun.core.domain.port.StartRequest,
            ): DomainResult<com.learnrun.core.domain.model.run.RunStartSnapshot> =
                DomainResult.Success(
                    requireNotNull(
                        com.learnrun.core.fixtures.tracking.TrackingStarts
                            .maintenance25Min(startedAt = clock.now())
                            .startSnapshot,
                    ).copy(runId = requireNotNull(request.runId)),
                )
        }

    private fun show(
        consumer: RunSessionController = controller,
        watchOnly: Boolean = false,
        phonePosition: PhonePosition? = PhonePosition.HAND,
        mode: RunMode = if (watchOnly) RunMode.WATCH else RunMode.PHONE,
        watch: WatchStatusProvider? = if (watchOnly) FakeWatchStatusProvider(WatchStatus.CONNECTED) else null,
        birthYear: Int? = null,
        openedFrom: String? = null,
    ) = runTest {
        profiles.patch(
            ProfilePatch(
                axis = Patch.Set(bundle.profile.axis),
                goal = Patch.Set(bundle.profile.goal),
                experience = Patch.Set(bundle.profile.experience),
                weeklyFrequency = Patch.Set(bundle.profile.weeklyFrequency),
                defaultPhonePosition = Patch.Set(phonePosition),
                defaultRunMode = Patch.Set(mode),
                birthYear = Patch.Set(birthYear),
            ),
        )
        val reader = FakeTodayRunPlanReader(PreRunPlans.ready(bundle))
        composeRule.setContent {
            nav = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    navController = nav,
                    todayRunPlanReader = reader,
                    profiles = profiles,
                    stages = if (watchOnly) watchStages else null,
                    stageAccountId = owner,
                    preRunDrafts = drafts,
                    preRunClock = clock,
                    preRunIds = ids,
                    preRunController = consumer,
                    preRunGps = if (watchOnly) flowOf(GpsStatus.PERMISSION_REQUIRED) else gps,
                    preRunWatchStatus = watch,
                    preRunWatchSender = if (watchOnly) watchSender else null,
                    runRequested = runRequested.value,
                )
            }
        }
        // 알림처럼 다른 화면 위에서 준비 화면을 여는 경우를 흉내 낸다.
        openedFrom?.let { route -> composeRule.runOnUiThread { nav.navigate(route) } }
        composeRule.runOnUiThread { nav.navigate(LearnRunRoutes.STAGE_RUN_START) }
        composeRule.onNodeWithTag("checkin_pain_no").performScrollTo().performClick()
        composeRule.onNodeWithTag("checkin_fatigue_2").performScrollTo().performClick()
        composeRule.onNodeWithTag("checkin_confirm").performScrollTo().performClick()
        if (watchOnly || (gps.value == GpsStatus.READY && phonePosition != null)) {
            composeRule.onNodeWithText(if (watchOnly) "워치로 보내기" else "러닝 시작").assertIsEnabled()
        }
    }

    @Test
    fun `달리기 전 설정 화면에서는 하단 메뉴 아일랜드를 숨기고 홈으로 돌아오면 다시 보인다`() {
        show()
        composeRule.onNodeWithTag(NavigationTestTags.NAV_ISLAND).assertDoesNotExist()

        composeRule.runOnUiThread { nav.popBackStack() }
        composeRule.onNodeWithTag(NavigationTestTags.NAV_ISLAND).assertExists()
    }

    @Test
    fun `휴대폰 위치를 선택해도 GPS 준비 전에는 잠기고 준비 완료 후 선택값으로 시작한다`() {
        gps.value = GpsStatus.SEARCHING
        show(phonePosition = null)
        composeRule.onNodeWithText("러닝 시작").assertIsNotEnabled()
        composeRule.onNodeWithTag("prerun_position_HAND").performScrollTo().performClick()
        composeRule.onNodeWithText("러닝 시작").assertIsNotEnabled()
        composeRule.runOnIdle { gps.value = GpsStatus.READY }
        composeRule.onNodeWithText("러닝 시작").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.RUN, nav.currentDestination?.route) }
        val request = controller.startRequests.single()
        assertEquals(PhonePosition.HAND, request.start.phonePosition)
    }

    @Test
    fun `PHONE_WATCH 인터벌은 생년이 없으면 013 기본 심박 기준으로 시작한다`() {
        show(mode = RunMode.PHONE_WATCH, watch = FakeWatchStatusProvider(WatchStatus.CONNECTED))
        composeRule.onNodeWithTag("stage_selection_interval").performScrollTo().performClick()
        composeRule.onNodeWithTag(IntervalPlanSectionTestTags.SECTION).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("러닝 시작").performClick()
        val plan = controller.startRequests.single().policyInput as IntervalPlan
        assertEquals(HeartRateBasis(190, true), plan.heartRateBasis)
    }

    @Test
    fun `PHONE_WATCH 인터벌은 저장한 생년과 주입한 올해로 심박 기준을 만든다`() {
        show(mode = RunMode.PHONE_WATCH, watch = FakeWatchStatusProvider(WatchStatus.CONNECTED), birthYear = 1998)
        composeRule.onNodeWithTag("stage_selection_interval").performScrollTo().performClick()
        composeRule.onNodeWithTag(IntervalPlanSectionTestTags.SECTION).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("러닝 시작").performClick()
        val plan = controller.startRequests.single().policyInput as IntervalPlan
        assertEquals(HeartRateBasis(192, false), plan.heartRateBasis)
    }

    @Test
    fun `연결 상태 port로 휴대폰과 워치를 고르면 시작 응답 동안 대기 문구를 표시한다`() {
        val gate = CompletableDeferred<Unit>()
        val consumer =
            object : RunSessionController by controller {
                override suspend fun start(request: RunStartRequest): DomainResult<RunId> {
                    gate.await()
                    return controller.start(request)
                }
            }
        show(consumer, mode = RunMode.PHONE_WATCH, watch = FakeWatchStatusProvider(WatchStatus.CONNECTED))
        composeRule.onNodeWithText("러닝 시작").performClick()
        composeRule.onNodeWithText("워치 연결을 확인하고 있어요").assertIsDisplayed()
        composeRule.onNodeWithText("러닝 시작").assertIsNotEnabled()
        composeRule.runOnUiThread { gate.complete(Unit) }
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.RUN, nav.currentDestination?.route) }
        assertEquals(
            RunMode.PHONE_WATCH,
            controller.startRequests
                .single()
                .start.mode,
        )
        assertNull(
            controller.startRequests
                .single()
                .start.phonePosition,
        )
    }

    @Test
    fun `실제 연결 상태가 끊기면 준비 화면의 워치 방식은 즉시 잠긴다`() {
        val watch = FakeWatchStatusProvider(WatchStatus.CONNECTED)
        show(mode = RunMode.PHONE_WATCH, watch = watch)
        composeRule.runOnIdle { watch.emit(WatchStatus.DISCONNECTED) }
        composeRule.onNodeWithText("러닝 시작").assertIsNotEnabled()
        assertEquals(0, controller.startRequests.size)
    }

    @Test
    fun `실제 선택 패널은 인터벌 구역을 열고 인터벌을 끄면 구성을 버린다`() {
        show()
        composeRule.onNodeWithTag("stage_selection_interval").performScrollTo().performClick()
        composeRule.onNodeWithTag(IntervalPlanSectionTestTags.SECTION).performScrollTo().assertIsDisplayed()
        // 시작 화면에서는 기록 도전을 고르지 않는다(004 FR-020).
        composeRule.onNodeWithTag("stage_selection_challenge").assertDoesNotExist()
        composeRule.onNodeWithTag("stage_selection_interval").performScrollTo().performClick()
        composeRule.onNodeWithTag(IntervalPlanSectionTestTags.SECTION).assertDoesNotExist()
        composeRule.onNodeWithText("러닝 시작").performClick()
        assertEquals(
            RunKind.MAINTENANCE,
            controller.startRequests
                .single()
                .start.kind,
        )
    }

    @Test
    fun `실제 인터벌 선택 패널과 구성 slot이 같은 계획을 시작 요청으로 보낸다`() {
        show()
        composeRule.onNodeWithTag("stage_selection_interval").performScrollTo().performClick()
        composeRule.onNodeWithTag(IntervalPlanSectionTestTags.SECTION).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("러닝 시작").performClick()
        val request = controller.startRequests.single()
        assertEquals(RunKind.INTERVAL, request.start.kind)
        org.junit.Assert.assertTrue(request.policyInput is IntervalPlan)
    }

    @Test
    fun `워치 전달 성공은 달리기를 시작하지 않고 준비 화면에 안내를 남긴다`() {
        show(watchOnly = true)
        composeRule.onNodeWithText("워치로 보내기").performClick()
        composeRule.onNodeWithTag("prerun_watch_sent").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE_RUN_START, nav.currentDestination?.route) }
        assertEquals(0, controller.startRequests.size)
        assertEquals(1, watchSender.calls.size)
        assertEquals(
            watchSender.calls
                .single()
                .snapshot.runId,
            watchSender.calls
                .single()
                .request.start.runId,
        )
        assertNull(drafts.value)
    }

    @Test
    fun `워치로 보낸 뒤 홈으로 키는 준비 화면을 나간다`() {
        show(watchOnly = true)
        composeRule.onNodeWithText("워치로 보내기").performClick()
        composeRule.onNodeWithTag("prerun_watch_sent_home").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE, nav.currentDestination?.route) }
        assertEquals(1, watchSender.calls.size)
    }

    @Test
    fun `다른 화면 위에서 연 준비 화면도 워치로 보낸 뒤 홈으로 키는 스테이지 홈으로 간다`() {
        show(watchOnly = true, openedFrom = LearnRunRoutes.SETTINGS)
        composeRule.onNodeWithText("워치로 보내기").performClick()
        composeRule.onNodeWithTag("prerun_watch_sent_home").performClick()
        composeRule.runOnIdle {
            assertEquals(LearnRunRoutes.STAGE, nav.currentDestination?.route)
            assertNull(nav.currentBackStack.value.firstOrNull { it.destination.route == LearnRunRoutes.SETTINGS })
        }
    }

    @Test
    fun `워치로 보낸 뒤 시스템 뒤로 가기는 준비 화면을 나간다`() {
        show(watchOnly = true)
        composeRule.onNodeWithText("워치로 보내기").performClick()
        composeRule.onNodeWithTag("prerun_watch_sent").assertIsDisplayed()
        composeRule.runOnUiThread { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.runOnIdle { org.junit.Assert.assertNotEquals(LearnRunRoutes.STAGE_RUN_START, nav.currentDestination?.route) }
    }

    @Test
    fun `위치 서비스 카드는 시스템 위치 설정을 열고 시작 요청을 보내지 않는다`() {
        gps.value = GpsStatus.LOCATION_OFF
        show()
        composeRule.onNodeWithText("위치 설정 열기").performClick()
        composeRule.runOnIdle {
            assertEquals(
                Settings.ACTION_LOCATION_SOURCE_SETTINGS,
                shadowOf(composeRule.activity).nextStartedActivityForResult.intent.action,
            )
        }
        assertEquals(0, controller.startRequests.size)
    }

    @Test
    fun `시작 버튼이 006 요청을 보내고 성공한 뒤 달리기 화면으로 이동한다`() {
        show()
        composeRule.onNodeWithText("러닝 시작").performClick()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.RUN, nav.currentDestination?.route) }
        assertEquals(1, controller.startRequests.size)
        assertEquals(
            2,
            controller.startRequests
                .single()
                .start.checkIn
                ?.fatigue,
        )
        assertNull(drafts.value)
    }

    @Test
    fun `서비스 시작 실패는 오류와 초안을 남기고 같은 버튼으로 재시도한다`() {
        controller.enqueueStartResult(DomainResult.Failure(DomainError.Validation("FOREGROUND_START_FAILED", "foregroundService")))
        show()
        composeRule.onNodeWithText("러닝 시작").performClick()
        composeRule.onNodeWithText("러닝을 시작하지 못했어요. 다시 시도해 주세요").assertIsDisplayed()
        assertNotNull(drafts.value)
        composeRule.onNodeWithText("러닝 시작").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.RUN, nav.currentDestination?.route) }
        assertEquals(2, controller.startRequests.size)
    }

    @Test
    fun `006이 먼저 화면을 전환해도 시작 후 정리와 준비 화면 제거는 끝까지 수행한다`() {
        val finishStart = CompletableDeferred<Unit>()
        val consumer =
            object : RunSessionController by controller {
                override suspend fun start(request: RunStartRequest): DomainResult<RunId> {
                    runRequested.value = true
                    finishStart.await()
                    return controller.start(request)
                }
            }
        show(consumer)
        composeRule.onNodeWithText("러닝 시작").performClick()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.RUN, nav.currentDestination?.route) }
        composeRule.runOnUiThread { finishStart.complete(Unit) }
        composeRule.waitForIdle()
        assertNull(drafts.value)
        assertEquals(1, controller.startRequests.size)
        composeRule.runOnUiThread { runRequested.value = false }
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE, nav.currentDestination?.route) }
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
}
