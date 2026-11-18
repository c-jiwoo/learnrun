package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.onboarding.OnboardingRoutes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

// T154·T157: 온보딩 graph 연결과 미완료 계정의 진입 차단(002 FR-024). 실제 002 화면은 Hilt가 필요해 같은 route의 가짜 graph를 쓴다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class OnboardingGateNavigationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var navController: NavHostController
    private val completed = MutableStateFlow(false)
    private var skipped = false

    // 002 onboardingGraph와 같은 route. 이어 하기 화면에서 알림 slot과 완료 버튼을 보여 준다.
    private val fakeGraph: OnboardingGraph = { _, reminderContent, onCompleted ->
        navigation(startDestination = OnboardingRoutes.RESUME, route = OnboardingRoutes.GRAPH) {
            composable(OnboardingRoutes.RESUME) {
                reminderContent({}, { skipped = true }, { modifier, actions, content, centered ->
                    Column(modifier) {
                        content()
                        centered()
                        actions()
                    }
                })
                Button(onClick = onCompleted, modifier = Modifier.testTag(COMPLETE)) { Text("완료") }
            }
        }
    }

    private fun show(
        signedIn: Boolean = true,
        graph: OnboardingGraph? = fakeGraph,
        signedInState: State<Boolean>? = null,
        source: Flow<Boolean> = completed,
        reader: TodayRunPlanReader? = null,
        newAccount: Boolean = true,
        account: State<Id?>? = null,
    ) {
        composeRule.setContent {
            navController = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = false,
                    navController = navController,
                    signedIn = signedInState?.value ?: signedIn,
                    stageAccountId = account?.value,
                    signupScreen = { onFinished ->
                        Button(onClick = { onFinished(newAccount) }, modifier = Modifier.testTag(SIGNUP)) { Text("가입") }
                    },
                    onboardingCompleted = source,
                    onboardingGraph = graph,
                    todayRunPlanReader = reader,
                    // 이 테스트는 gate만 검증한다. 실제 012 연결은 OnboardingExternalIntegrationTest에서 검증한다.
                    onboardingReminder = { _, onSkip, frame -> frame(Modifier, {}, {}) { ReminderPlaceholder(onSkip = onSkip) } },
                )
            }
        }
    }

    private fun route() = navController.currentDestination?.route

    // S15P31E104-591: 앱을 켤 때는 이어 하기라 "온보딩을 마쳐요"를 띄우지 않는다(QA F36: 끝났다고 읽혔다).
    @Test
    fun `앱을 켤 때 온보딩을 마치지 않았으면 안내 없이 온보딩 이어 하기를 연다`() {
        show()

        composeRule.onNodeWithTag(COMPLETE).assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(OnboardingRoutes.RESUME, route()) }
        composeRule.onNodeWithText("온보딩을 마쳐요").assertDoesNotExist()
    }

    // S15P31E104-628: 진행 상태를 읽기 전에는 시작 덮개가 홈(잠긴 스테이지)과 하단 탭을 가리고 입력을 막는다.
    // 그 사이 "측정 시작"이나 탭을 눌러 온보딩을 마치지 않은 채 빠져나갈 수 있었다.
    @Test
    fun `앱을 켤 때 온보딩 진행 상태를 읽기 전에는 덮개가 탭 입력을 막고 미완료로 오면 이어 하기를 연다`() {
        val source = MutableSharedFlow<Boolean>()
        show(source = source)

        composeRule.onNodeWithTag(NavigationTestTags.STARTUP_LOADING).assertExists()
        composeRule.onNodeWithTag(NavigationTestTags.tab(TopLevelDestination.SETTINGS)).performClick()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE, route()) }

        composeRule.runOnIdle { runBlocking { source.emit(false) } }

        composeRule.onNodeWithTag(COMPLETE).assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(OnboardingRoutes.RESUME, route()) }
        composeRule.onNodeWithTag(NavigationTestTags.STARTUP_LOADING).assertDoesNotExist()
    }

    @Test
    fun `다른 계정으로 다시 로그인하면 새 계정 값이 올 때까지 덮고 마친 계정이면 홈을 보인다`() {
        val source = MutableSharedFlow<Boolean>()
        val signedIn = mutableStateOf(true)
        show(signedInState = signedIn, source = source)
        composeRule.runOnIdle { runBlocking { source.emit(true) } }
        composeRule.onNodeWithTag(NavigationTestTags.STARTUP_LOADING).assertDoesNotExist()
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_LOCKED).assertIsDisplayed()

        composeRule.runOnIdle { signedIn.value = false }
        composeRule.runOnIdle { signedIn.value = true }
        composeRule.runOnIdle { navController.navigate(LearnRunRoutes.STAGE) }

        // 이전 계정 값(완료)으로 홈을 보이지 않고 새 계정 값을 기다린다.
        composeRule.onNodeWithTag(NavigationTestTags.STARTUP_LOADING).assertExists()
        composeRule.runOnIdle { runBlocking { source.emit(true) } }
        composeRule.onNodeWithTag(NavigationTestTags.STARTUP_LOADING).assertDoesNotExist()
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_LOCKED).assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE, route()) }
    }

    // 로그아웃을 거치지 않고 계정만 바뀌어도(세션 만료 뒤 바로 다시 로그인 등) 이전 계정 값으로 판정하지 않는다.
    @Test
    fun `로그아웃 없이 계정만 바뀌어도 새 계정 값이 올 때까지 덮는다`() {
        val source = MutableSharedFlow<Boolean>()
        val account = mutableStateOf<Id?>(FIRST_ACCOUNT)
        show(source = source, account = account)
        composeRule.runOnIdle { runBlocking { source.emit(true) } }
        composeRule.onNodeWithTag(NavigationTestTags.STARTUP_LOADING).assertDoesNotExist()
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_LOCKED).assertIsDisplayed()

        composeRule.runOnIdle { account.value = SECOND_ACCOUNT }

        composeRule.onNodeWithTag(NavigationTestTags.STARTUP_LOADING).assertExists()
        composeRule.runOnIdle { runBlocking { source.emit(false) } }
        composeRule.onNodeWithTag(COMPLETE).assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(OnboardingRoutes.RESUME, route()) }
    }

    // 상한(3초)이 지나 덮개가 걷힌 뒤 미완료가 늦게 와도, 온보딩으로 넘어가는 전환 동안 나가는 홈을 다시 덮는다.
    @Test
    fun `시작 덮개 상한 뒤 미완료가 늦게 와도 온보딩으로 넘어가는 동안 홈을 덮는다`() {
        val source = MutableSharedFlow<Boolean>()
        show(source = source)
        composeRule.mainClock.autoAdvance = false
        composeRule.mainClock.advanceTimeBy(STARTUP_CAP_MILLIS)
        composeRule.onNodeWithTag(NavigationTestTags.STARTUP_LOADING).assertDoesNotExist()
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_LOCKED).assertExists()

        composeRule.runOnUiThread { runBlocking { source.emit(false) } }
        composeRule.mainClock.advanceTimeBy(FRAME_MILLIS)

        // 나가는 홈이 아직 그려지는 전환 중이다.
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_LOCKED).assertExists()
        composeRule.onNodeWithTag(NavigationTestTags.STARTUP_LOADING).assertExists()

        composeRule.mainClock.autoAdvance = true
        composeRule.onNodeWithTag(COMPLETE).assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(OnboardingRoutes.RESUME, route()) }
        composeRule.onNodeWithTag(NavigationTestTags.STARTUP_LOADING).assertDoesNotExist()
    }

    // S15P31E104-549와 같은 계정: 스테이지가 있으면 온보딩 진행 상태를 기다리지 않고 바로 홈을 보인다.
    @Test
    fun `스테이지가 있는 계정은 온보딩 진행 상태를 기다리지 않고 바로 홈을 보인다`() {
        show(source = MutableSharedFlow(), reader = FakeTodayRunPlanReader(readyStagePlan()))

        composeRule.onNodeWithTag(NavigationTestTags.STARTUP_LOADING).assertDoesNotExist()
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_HOME).assertIsDisplayed()
    }

    @Test
    fun `켠 뒤 막힌 곳으로 가려 하면 온보딩으로 돌리고 안내를 보여 준다`() {
        show()
        composeRule.runOnIdle { assertEquals(OnboardingRoutes.RESUME, route()) }

        composeRule.runOnIdle { navController.navigate(LearnRunRoutes.STAGE_RUN_START) }

        composeRule.runOnIdle { assertEquals(OnboardingRoutes.RESUME, route()) }
        composeRule.onNodeWithText("온보딩을 마쳐요").assertIsDisplayed()
    }

    @Test
    fun `달리기 시작과 측정 시작 진입도 온보딩으로 돌린다`() {
        completed.value = true
        show()
        composeRule.onNodeWithTag(NavigationTestTags.STAGE_LOCKED).assertIsDisplayed()
        composeRule.runOnIdle { completed.value = false }
        composeRule.runOnIdle { assertEquals(OnboardingRoutes.RESUME, route()) }

        listOf(LearnRunRoutes.STAGE_RUN_START, LearnRunRoutes.FIRST_ASSESSMENT_START, LearnRunRoutes.REASSESSMENT_START).forEach {
            composeRule.runOnIdle { navController.navigate(it) }
            composeRule.runOnIdle { assertEquals(OnboardingRoutes.RESUME, route()) }
        }
    }

    @Test
    fun `온보딩을 마쳤으면 스테이지 홈에 그대로 둔다`() {
        completed.value = true
        show()

        composeRule.onNodeWithTag(NavigationTestTags.STAGE_LOCKED).assertIsDisplayed()
        composeRule.onNodeWithText("온보딩을 마쳐요").assertDoesNotExist()
    }

    // S15P31E104-549: 다시 로그인해 받은 계정 DB에는 온보딩 진행 상태 행이 없어 미완료로 온다. 스테이지가 있으면 홈에 둔다.
    @Test
    fun `스테이지가 있는 계정은 온보딩 진행 상태가 미완료로 와도 홈에 그대로 둔다`() {
        show(reader = FakeTodayRunPlanReader(readyStagePlan()))

        composeRule.onNodeWithTag(NavigationTestTags.STAGE_HOME).assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE, route()) }
        composeRule.onNodeWithText("온보딩을 마쳐요").assertDoesNotExist()
    }

    @Test
    fun `홈 계획을 읽는 중에는 돌리지 않고 스테이지가 없다고 확인되면 온보딩으로 보낸다`() {
        val reader = FakeTodayRunPlanReader()
        show(reader = reader)
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE, route()) }

        composeRule.runOnIdle { reader.publish(TodayRunPlan(1L, StageReadiness.NEEDS_ONBOARDING)) }

        composeRule.onNodeWithTag(COMPLETE).assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(OnboardingRoutes.RESUME, route()) }
        // S15P31E104-591: 값이 늦게 와도 그 첫 판정은 켤 때라 안내가 없다.
        composeRule.onNodeWithText("온보딩을 마쳐요").assertDoesNotExist()
    }

    // S15P31E104-591: 로그인 화면에서 시작해 기존 계정으로 들어오면, 로그인 화면에서 값이 먼저 와도 홈에서의 첫 판정을 켤 때로 본다.
    @Test
    fun `로그아웃 상태로 켜서 기존 계정으로 로그인하면 안내 없이 온보딩 이어 하기를 연다`() {
        val signedIn = mutableStateOf(false)
        show(signedInState = signedIn, newAccount = false)
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.SIGNUP, route()) }
        composeRule.runOnIdle { signedIn.value = true }
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.SIGNUP, route()) }

        composeRule.onNodeWithTag(SIGNUP).performClick()

        composeRule.onNodeWithTag(COMPLETE).assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(OnboardingRoutes.RESUME, route()) }
        composeRule.onNodeWithText("온보딩을 마쳐요").assertDoesNotExist()
    }

    @Test
    fun `스테이지 준비 상태에 따라 온보딩으로 돌릴지 정한다`() {
        val stage = LearnRunRoutes.STAGE
        assertTrue(needsOnboarding(stage, completed = false, stageReady = false))
        assertFalse(needsOnboarding(stage, completed = false, stageReady = true))
        assertFalse(needsOnboarding(stage, completed = false, stageReady = null))
        assertFalse(needsOnboarding(stage, completed = true, stageReady = false))
        assertFalse(needsOnboarding(stage, completed = null, stageReady = false))
        assertFalse(needsOnboarding(LearnRunRoutes.SETTINGS, completed = false, stageReady = false))
    }

    @Test
    fun `첫 실행 흐름이 끝나면 스테이지가 있을 때만 첫 측정 대신 홈으로 간다`() {
        assertEquals(LearnRunRoutes.STAGE, firstRunFlowExit(stageReady = true))
        assertEquals(LearnRunRoutes.FIRST_ASSESSMENT_START, firstRunFlowExit(stageReady = false))
        assertEquals(LearnRunRoutes.FIRST_ASSESSMENT_START, firstRunFlowExit(stageReady = null))
    }

    @Test
    fun `다른 계정으로 다시 로그인하면 새 계정 값이 오기 전에는 이전 계정 값으로 막지 않는다`() {
        // 계정마다 값을 새로 내는 저장소처럼, 다시 구독해도 이전 값을 다시 주지 않는다.
        val source = MutableSharedFlow<Boolean>()
        val signedIn = mutableStateOf(true)
        show(signedInState = signedIn, source = source)
        composeRule.runOnIdle { runBlocking { source.emit(false) } }
        composeRule.runOnIdle { assertEquals(OnboardingRoutes.RESUME, route()) }

        composeRule.runOnIdle { signedIn.value = false }
        composeRule.runOnIdle { signedIn.value = true }
        composeRule.runOnIdle { navController.navigate(LearnRunRoutes.STAGE) }

        composeRule.runOnIdle { assertEquals(LearnRunRoutes.STAGE, route()) }
    }

    @Test
    fun `새 계정 가입을 마치면 온보딩으로 가고 완료하면 권한 설명으로 간다`() {
        show(signedIn = false)

        composeRule.onNodeWithTag(SIGNUP).performClick()
        composeRule.runOnIdle { assertEquals(OnboardingRoutes.RESUME, route()) }
        composeRule.runOnIdle { completed.value = true }
        composeRule.onNodeWithTag(COMPLETE).performClick()

        composeRule.runOnIdle { assertEquals(LearnRunRoutes.PERMISSION, route()) }
        // 온보딩은 뒤로 가기로 돌아오지 않는다.
        composeRule.runOnIdle { assertTrue(navController.currentBackStack.value.none { it.destination.route == OnboardingRoutes.RESUME }) }
    }

    @Test
    fun `첫 실행 흐름에서는 하단 탭을 숨기고 홈에 들어가면 다시 보여 준다`() {
        show(signedIn = false)
        val settingsTab = NavigationTestTags.tab(TopLevelDestination.SETTINGS)

        composeRule.onNodeWithTag(SIGNUP).performClick()
        composeRule.onNodeWithTag(COMPLETE).assertIsDisplayed()
        composeRule.onNodeWithTag(settingsTab).assertDoesNotExist()

        composeRule.runOnIdle { completed.value = true }
        composeRule.onNodeWithTag(COMPLETE).performClick()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.PERMISSION, route()) }
        composeRule.onNodeWithTag(settingsTab).assertDoesNotExist()

        composeRule.runOnIdle { navController.navigate(LearnRunRoutes.BATTERY_GUIDE) }
        composeRule.onNodeWithTag(settingsTab).assertDoesNotExist()

        composeRule.runOnIdle { navController.navigate(LearnRunRoutes.STAGE) }
        composeRule.onNodeWithTag(settingsTab).assertIsDisplayed()
    }

    @Test
    fun `알림 slot의 건너뛰기 결과를 온보딩 graph에 전달한다`() {
        show()

        composeRule.onNodeWithTag(OnboardingGateTestTags.REMINDER_SKIP).performClick()

        composeRule.runOnIdle { assertTrue(skipped) }
    }

    @Test
    fun `graph가 없으면 온보딩 자리 표시 화면으로 돌린다`() {
        show(graph = null)

        composeRule.onNodeWithTag(NavigationTestTags.PLACEHOLDER).assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(LearnRunRoutes.ONBOARDING, route()) }
    }

    private companion object {
        const val SIGNUP = "test_signup"
        const val COMPLETE = "test_onboarding_complete"
        const val STARTUP_CAP_MILLIS = 3_100L
        const val FRAME_MILLIS = 100L
        val FIRST_ACCOUNT = Id(UUID.fromString("0f6c9d1e-5a3b-4c2d-9e8f-1a2b3c4d5e6f"))
        val SECOND_ACCOUNT = Id(UUID.fromString("7a8b9c0d-1e2f-4a3b-8c4d-5e6f7a8b9c0d"))
    }
}
