package com.learnrun.app.navigation

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * 하위 화면에서 뒤로 갈 때 뒤로 키·뒤로 제스처 모두 페이드로만 나가고 줄어들지 않는다(S15P31E104-650).
 * 나가는 화면은 전환이 시작될 때 RESUMED에서 내려와야 지도(SurfaceView)를 ON_PAUSE에서 숨길 수 있다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class BackFadeTransitionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController

    private fun show(appTransitions: Boolean) {
        compose.setContent {
            nav = rememberNavController()
            val content: androidx.navigation.NavGraphBuilder.() -> Unit = {
                composable(LIST) { Box(Modifier.fillMaxSize().testTag(LIST)) }
                composable(DETAIL) { Box(Modifier.fillMaxSize().testTag(DETAIL)) }
            }
            if (appTransitions) {
                val t = NavFadeTransitions()
                NavHost(
                    navController = nav,
                    startDestination = LIST,
                    modifier = Modifier.fillMaxSize().testTag(HOST),
                    enterTransition = t.enter,
                    exitTransition = t.exit,
                    popEnterTransition = t.popEnter,
                    popExitTransition = t.popExit,
                    predictivePopEnterTransition = t.predictivePopEnter,
                    predictivePopExitTransition = t.predictivePopExit,
                    builder = content,
                )
            } else {
                NavHost(nav, startDestination = LIST, modifier = Modifier.fillMaxSize().testTag(HOST), builder = content)
            }
        }
        compose.runOnIdle { nav.navigate(DETAIL) }
        compose.waitForIdle()
    }

    private fun startBackGesture(progress: Float) {
        compose.mainClock.autoAdvance = false
        val dispatcher = compose.activity.onBackPressedDispatcher
        compose.runOnUiThread { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT)) }
        settle()
        // 손가락을 끄는 동안 진행 값이 여러 번 온다.
        listOf(progress / 2, progress).forEach { value ->
            compose.runOnUiThread { dispatcher.dispatchOnBackProgressed(BackEventCompat(100f, 0f, value, BackEventCompat.EDGE_LEFT)) }
            settle()
        }
    }

    // 뒤로 이벤트를 받는 코루틴이 main looper에 올라가므로 looper를 비우고 몇 프레임 진행한다.
    private fun settle() {
        repeat(4) {
            ShadowLooper.idleMainLooper()
            compose.mainClock.advanceTimeByFrame()
        }
    }

    private fun size(tag: String): IntSize {
        val bounds = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        return IntSize(bounds.width.toInt(), bounds.height.toInt())
    }

    private fun detailEntry(): NavBackStackEntry = nav.currentBackStack.value.last { it.destination.route == DETAIL }

    @Test
    fun `기본 NavHost는 뒤로 제스처에서 나가는 화면을 줄인다`() {
        // 앱 설정 없이 기본값이면 제스처 중 화면이 작아진다. 이 차이가 QA에서 본 "줄어들며 나감"이다.
        show(appTransitions = false)
        val full = size(HOST)

        startBackGesture(progress = 0.5f)

        assertTrue(size(DETAIL).width < full.width)
    }

    @Test
    fun `뒤로 제스처 중에도 나가는 화면 크기는 그대로다`() {
        show(appTransitions = true)
        val full = size(HOST)

        startBackGesture(progress = 0.5f)

        assertEquals(full, size(DETAIL))
        // 들어오는 목록 화면도 같이 그려지고(페이드), 나가는 화면은 RESUMED에서 내려와 지도를 숨길 수 있다.
        compose.onNodeWithTag(LIST).assertExists()
        assertFalse(detailEntry().lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    @Test
    fun `뒤로 제스처를 취소하면 화면이 다시 RESUMED가 된다`() {
        show(appTransitions = true)

        startBackGesture(progress = 0.3f)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.dispatchOnBackCancelled() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals(DETAIL, nav.currentDestination?.route)
        assertEquals(Lifecycle.State.RESUMED, detailEntry().lifecycle.currentState)
    }

    @Test
    fun `뒤로 키 pop은 크기를 바꾸지 않고 나가는 화면을 바로 RESUMED에서 내린다`() {
        show(appTransitions = true)
        val full = size(HOST)
        val leaving = detailEntry()

        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { nav.popBackStack() }
        compose.mainClock.advanceTimeBy(FRAME_MILLIS * 6)

        assertEquals(full, size(DETAIL))
        assertFalse(leaving.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.onNodeWithTag(DETAIL).assertDoesNotExist()
    }

    @Test
    fun `뒤로 제스처를 끝내면 목록으로 돌아간다`() {
        show(appTransitions = true)

        startBackGesture(progress = 0.8f)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals(LIST, nav.currentDestination?.route)
        compose.onNodeWithTag(DETAIL).assertDoesNotExist()
    }

    private companion object {
        const val LIST = "records_list"
        const val DETAIL = "records_detail"
        const val HOST = "host"
        const val FRAME_MILLIS = 16L
    }
}
