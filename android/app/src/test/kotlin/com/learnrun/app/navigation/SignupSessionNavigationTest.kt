package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.learnrun.app.settings.SettingsItem
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.records.navigation.RecordsDestinations
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * S15P31E104-584: 로그인 전에 앱을 켜면 그래프 시작 화면이 가입 화면이다. 가입을 마치면 가입 화면은 빠지므로
 * popUpTo(시작 화면)가 무시돼 탭을 오갈 때마다 back stack이 쌓였다. 가입한 그 실행에서도 앱을 다시 켠 것처럼 움직이는지 본다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SignupSessionNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController

    private fun stack(): List<String?> = compose.runOnIdle { nav.currentBackStack.value.map { it.destination.route } }

    private fun tab(destination: TopLevelDestination) {
        compose.onNodeWithTag(NavigationTestTags.tab(destination)).performClick()
        compose.waitForIdle()
    }

    private fun navigate(route: String) {
        compose.runOnIdle { nav.navigate(route) }
        compose.waitForIdle()
    }

    private fun signUpInThisLaunch() {
        val signedIn = mutableStateOf(false)
        compose.setContent {
            nav = rememberNavController()
            LearnRunTheme(darkTheme = false) { LearnRunNavHost(navController = nav, signedIn = signedIn.value) }
        }
        compose.runOnIdle { signedIn.value = true }
        // 가입 화면의 완료 이동과 같다.
        compose.runOnIdle {
            nav.navigate(LearnRunRoutes.STAGE) { popUpTo(LearnRunRoutes.SIGNUP) { inclusive = true } }
        }
        compose.waitForIdle()
    }

    @Test
    fun `가입한 실행에서도 탭을 오갈 때 back stack이 쌓이지 않는다`() {
        signUpInThisLaunch()
        tab(TopLevelDestination.RECORDS)
        navigate(RecordsDestinations.GROWTH)
        tab(TopLevelDestination.SETTINGS)

        assertEquals(listOf(null, LearnRunRoutes.STAGE, LearnRunRoutes.SETTINGS), stack())

        // 기록 탭은 성장세를 되살리지 않고 첫 화면을 열며(S15P31E104-619), 홈 탭은 홈만 남긴다.
        tab(TopLevelDestination.RECORDS)
        assertEquals(RecordsDestinations.LIST, stack().last())
        tab(TopLevelDestination.STAGE)
        assertEquals(listOf(null, LearnRunRoutes.STAGE), stack())
    }

    @Test
    fun `가입한 실행에서 설정 하위 화면을 거쳐도 다른 탭으로 가면 홈 위만 남는다`() {
        signUpInThisLaunch()
        tab(TopLevelDestination.SETTINGS)
        navigate(LearnRunRoutes.settingsItem(SettingsItem.GOAL))
        compose.runOnIdle { nav.popBackStack() }
        compose.waitForIdle()
        tab(TopLevelDestination.RECORDS)

        assertEquals(listOf(null, LearnRunRoutes.STAGE, LearnRunRoutes.RECORDS, RecordsDestinations.LIST), stack())
    }

    @Test
    fun `가입한 실행에서 측정 확인으로 홈에 가도 홈이 하나만 남는다`() {
        signUpInThisLaunch()
        tab(TopLevelDestination.RECORDS)
        navigate(RecordsDestinations.GROWTH)

        // 측정 수준 안내의 '확인'(AssessmentNavigation.onFinished)과 같은 이동이다.
        compose.runOnIdle {
            nav.navigate(LearnRunRoutes.STAGE) {
                popUpTo(nav.homeRootId())
                launchSingleTop = true
            }
        }
        compose.waitForIdle()

        assertEquals(listOf(null, LearnRunRoutes.STAGE), stack())
    }

    @Test
    fun `홈이 back stack에 없으면 그래프를 기준으로 삼는다`() {
        val signedIn = mutableStateOf(false)
        compose.setContent {
            nav = rememberNavController()
            LearnRunTheme(darkTheme = false) { LearnRunNavHost(navController = nav, signedIn = signedIn.value) }
        }

        compose.runOnIdle { assertEquals(nav.graph.id, nav.homeRootId()) }

        compose.runOnIdle { signedIn.value = true }
        compose.runOnIdle {
            nav.navigate(LearnRunRoutes.STAGE) { popUpTo(LearnRunRoutes.SIGNUP) { inclusive = true } }
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(nav.getBackStackEntry(LearnRunRoutes.STAGE).destination.id, nav.homeRootId()) }
    }
}
