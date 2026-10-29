package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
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
import com.learnrun.feature.onboarding.OnboardingRoutes
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
                reminderContent({}, { skipped = true })
                Button(onClick = onCompleted, modifier = Modifier.testTag(COMPLETE)) { Text("완료") }
            }
        }
    }

    private fun show(
        signedIn: Boolean = true,
        graph: OnboardingGraph? = fakeGraph,
        signedInState: State<Boolean>? = null,
        source: Flow<Boolean> = completed,
    ) {
        composeRule.setContent {
            navController = rememberNavController()
            LearnRunTheme(darkTheme = false) {
                LearnRunNavHost(
                    hasValidMeasurement = false,
                    navController = navController,
                    signedIn = signedInState?.value ?: signedIn,
                    signupScreen = { onFinished ->
                        Button(onClick = { onFinished(true) }, modifier = Modifier.testTag(SIGNUP)) { Text("가입") }
                    },
                    onboardingCompleted = source,
                    onboardingGraph = graph,
                    // 이 테스트는 gate만 검증한다. 실제 012 연결은 OnboardingExternalIntegrationTest에서 검증한다.
                    onboardingReminder = { _, onSkip -> ReminderPlaceholder(onSkip = onSkip) },
                )
            }
        }
    }

    private fun route() = navController.currentDestination?.route

    @Test
    fun `온보딩을 마치지 않았으면 스테이지 홈 대신 온보딩 이어 하기로 보내고 안내를 보여 준다`() {
        show()

        composeRule.onNodeWithTag(COMPLETE).assertIsDisplayed()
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
    }
}
