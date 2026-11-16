package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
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

    // S15P31E104-644: 홈은 탭을 오가도 같은 화면 기록이라, 탭으로 새로 열 때 바뀌는 key로 다시 재생한다.
    @Test fun `restored screen replays when the tab entrance key changed`() {
        val restoration = StateRestorationTester(compose)
        var key by mutableIntStateOf(0)
        lateinit var entrance: StaggeredEntrance
        restoration.setContent {
            CompositionLocalProvider(LocalTabEntranceKey provides key) {
                LearnRunTheme(darkTheme = false) {
                    entrance = rememberStaggeredEntrance()
                    Text("row", Modifier.staggeredEnter(entrance, 0))
                }
            }
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(1f, entrance.progress) }

        // 다른 탭에 다녀와 홈을 다시 연다. 저장된 상태가 되살아나도 key가 바뀌었으니 처음부터 올라온다.
        compose.mainClock.autoAdvance = false
        key = 1
        restoration.emulateSavedInstanceStateRestore()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertEquals(0f, entrance.progress) }
        compose.mainClock.advanceTimeBy((motion.enter.durationMillis + 200).toLong())
        compose.runOnIdle { assertEquals(1f, entrance.progress) }

        // 하위 화면에서 뒤로 돌아온 것처럼 key가 그대로면 끝난 모습이다.
        restoration.emulateSavedInstanceStateRestore()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertEquals(1f, entrance.progress) }
    }

    @Test fun `key change while shown replays from the start`() {
        compose.mainClock.autoAdvance = false
        var key by mutableIntStateOf(0)
        lateinit var entrance: StaggeredEntrance
        compose.setContent {
            CompositionLocalProvider(LocalTabEntranceKey provides key) {
                LearnRunTheme(darkTheme = false) {
                    entrance = rememberStaggeredEntrance()
                    Text("row", Modifier.staggeredEnter(entrance, 0))
                }
            }
        }
        compose.mainClock.advanceTimeBy((motion.enter.durationMillis + 200).toLong())
        compose.runOnIdle { assertEquals(1f, entrance.progress) }

        // 화면이 떠 있는 채로 key가 바뀌면(앱 시작 덮개가 걷힐 때) 처음부터 다시 올라온다.
        compose.runOnIdle { key = 1 }
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertTrue(entrance.progress < 1f) }
        compose.mainClock.advanceTimeBy((motion.enter.durationMillis + 200).toLong())
        compose.runOnIdle { assertEquals(1f, entrance.progress) }
    }
}
