package com.learnrun.app.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 화면이 바뀌는 동안 버튼을 연타해도 같은 화면은 한 번만 쌓이고, 전환이 끝나면 다시 누를 수 있다(S15P31E104-617). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class NavigationTouchGuardTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController

    private fun show() {
        compose.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = "list", modifier = Modifier.blockTouchesWhileNavigating(nav)) {
                composable("list") {
                    Box(Modifier.fillMaxSize()) {
                        Button(onClick = { nav.navigate("goal") }, Modifier.testTag("open")) { Text("운동 목표") }
                    }
                }
                composable("goal") {
                    Button(onClick = { nav.popBackStack() }, Modifier.testTag("back")) { Text("뒤로") }
                }
            }
        }
    }

    private fun stack() = nav.currentBackStack.value.mapNotNull { it.destination.route }

    @Test
    fun `전환 중 연타는 무시해 같은 화면이 한 번만 쌓인다`() {
        show()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("open").performClick()
        // 사라지는 화면의 버튼이 아직 보이는 전환 중에 몇 번 더 누른다.
        repeat(4) {
            compose.mainClock.advanceTimeBy(50)
            compose.onNodeWithTag("open").performClick()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(listOf("list", "goal"), stack())
        compose.onNodeWithTag("back").performClick()
        compose.waitForIdle()
        assertEquals(listOf("list"), stack())
    }

    @Test
    fun `전환이 끝나면 다시 누를 수 있다`() {
        show()
        compose.onNodeWithTag("open").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("back").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("open").performClick()
        compose.waitForIdle()
        assertEquals(listOf("list", "goal"), stack())
    }

    @Test
    fun `맨 위 화면이 RESUMED가 되지 않아도 MAX_BLOCK_MILLIS 뒤에는 다시 누를 수 있다`() {
        // NavHost가 보는 lifecycle을 STARTED에 묶어 두면 맨 위 entry가 RESUMED가 되지 못한다.
        val stuck =
            object : LifecycleOwner {
                val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.STARTED }
                override val lifecycle: Lifecycle get() = registry
            }
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides stuck) {
                nav = rememberNavController()
                NavHost(nav, startDestination = "list", modifier = Modifier.blockTouchesWhileNavigating(nav)) {
                    composable("list") {
                        Button(onClick = { nav.navigate("goal") }, Modifier.testTag("open")) { Text("운동 목표") }
                    }
                    composable("goal") {}
                }
            }
        }
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("open").performClick()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(listOf("list"), stack())
        compose.mainClock.advanceTimeBy(MAX_BLOCK_MILLIS + 100)
        compose.onNodeWithTag("open").performClick()
        compose.mainClock.advanceTimeByFrame()
        assertEquals(listOf("list", "goal"), stack())
    }
}
