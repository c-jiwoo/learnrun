package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunMotion
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// S15P31E104-619: 기록 탭 카드처럼 지연 목록 항목이 화면 하나의 시계로 차례로 올라온다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class StaggeredEntranceTest {
    @get:Rule val compose = createComposeRule()

    private val motion = LearnRunMotion()

    private fun setList(onEntrance: (StaggeredEntrance) -> Unit = {}): LazyListState {
        lateinit var state: LazyListState
        compose.setContent {
            LearnRunTheme(darkTheme = false) {
                val entrance = rememberStaggeredEntrance()
                onEntrance(entrance)
                state = rememberLazyListState()
                LazyColumn(state = state, modifier = Modifier.height(200.dp)) {
                    items(100) { Text("row $it", Modifier.height(40.dp).staggeredEnter(entrance, minOf(it, 3))) }
                }
            }
        }
        return state
    }

    @Test fun `clock runs once for the visible order and then stays finished`() {
        compose.mainClock.autoAdvance = false
        lateinit var entrance: StaggeredEntrance
        val state = setList { entrance = it }
        compose.mainClock.advanceTimeBy(100)
        compose.runOnIdle {
            assertFalse(entrance.done)
            assertEquals(3, entrance.lastIndex)
        }

        compose.mainClock.advanceTimeBy((motion.staggerMillis * 3 + motion.enter.durationMillis + 200).toLong())
        compose.runOnIdle { assertTrue(entrance.done) }

        // 스크롤로 나갔다 돌아온 항목은 다시 올라오지 않는다(019 QA-11).
        compose.mainClock.autoAdvance = true
        compose.runOnIdle { runBlocking { state.scrollToItem(80) } }
        compose.runOnIdle { runBlocking { state.scrollToItem(0) } }
        compose.runOnIdle { assertTrue(entrance.done) }
    }

    @Test fun `restored screen does not replay`() {
        val restoration = StateRestorationTester(compose)
        lateinit var entrance: StaggeredEntrance
        restoration.setContent {
            LearnRunTheme(darkTheme = false) {
                entrance = rememberStaggeredEntrance()
                Text("row", Modifier.staggeredEnter(entrance, 0))
            }
        }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(entrance.done) }

        compose.mainClock.autoAdvance = false
        restoration.emulateSavedInstanceStateRestore()
        compose.mainClock.advanceTimeBy(16)
        compose.runOnIdle { assertTrue(entrance.done) }
    }

    @Test fun `preview shows the final state`() {
        compose.mainClock.autoAdvance = false
        lateinit var entrance: StaggeredEntrance
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                LearnRunTheme(darkTheme = false) {
                    entrance = rememberStaggeredEntrance()
                    Text("row", Modifier.staggeredEnter(entrance, 0))
                }
            }
        }
        compose.runOnIdle { assertTrue(entrance.done) }
    }
}
