package com.learnrun.core.designsystem.component

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunMotion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// S15P31E104-568: 지금 탭을 다시 누른 신호가 오면 목록·스크롤 화면이 맨 위로 간다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ScrollToTopOnTabReselectTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `lazy list goes back to the first item on reselect`() {
        val reselect = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        lateinit var state: LazyListState
        compose.setContent {
            state = rememberLazyListState()
            CompositionLocalProvider(LocalTabReselect provides reselect) {
                ScrollToTopOnTabReselect(state)
                LazyColumn(state = state, modifier = Modifier.height(200.dp)) {
                    items(100) { Text("row $it", Modifier.height(40.dp)) }
                }
            }
        }
        compose.runOnIdle { runBlocking { state.scrollToItem(50) } }
        compose.runOnIdle { assertTrue(state.firstVisibleItemIndex > 0) }
        compose.runOnIdle { reselect.tryEmit(Unit) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(0, state.firstVisibleItemIndex) }
    }

    @Test fun `scroll column goes back to the top on reselect`() {
        val reselect = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        lateinit var state: ScrollState
        compose.setContent {
            state = rememberScrollState()
            CompositionLocalProvider(LocalTabReselect provides reselect) {
                ScrollToTopOnTabReselect(state)
                Column(Modifier.height(200.dp).verticalScroll(state)) {
                    repeat(100) { Text("row $it", Modifier.height(40.dp)) }
                }
            }
        }
        compose.runOnIdle { runBlocking { state.scrollTo(2_000) } }
        compose.runOnIdle { assertTrue(state.value > 0) }
        compose.runOnIdle { reselect.tryEmit(Unit) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(0, state.value) }
    }

    // S15P31E104-619: 손가락이나 fling이 목록을 잡고 있을 때 신호가 오면 animateScrollToItem이 우선순위에 밀려
    // CancellationException을 던졌고, 그 예외가 collect를 끝내 그 화면에서는 다시 눌러도 맨 위로 가지 않았다.
    @Test fun `lazy list still goes to top after a reselect during user scroll`() {
        val reselect = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        lateinit var state: LazyListState
        lateinit var scope: CoroutineScope
        compose.setContent {
            state = rememberLazyListState()
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalTabReselect provides reselect) {
                ScrollToTopOnTabReselect(state)
                LazyColumn(state = state, modifier = Modifier.height(200.dp)) {
                    items(100) { Text("row $it", Modifier.height(40.dp)) }
                }
            }
        }
        compose.runOnIdle { runBlocking { state.scrollToItem(50) } }
        // 손가락으로 끄는 중처럼 사용자 우선순위로 스크롤을 잡는다.
        val drag = compose.runOnIdle { scope.launch { state.scroll(MutatePriority.UserInput) { awaitCancellation() } } }
        compose.waitForIdle()
        compose.runOnIdle { reselect.tryEmit(Unit) }
        compose.waitForIdle()
        compose.runOnIdle { drag.cancel() }
        compose.runOnIdle { runBlocking { state.scrollToItem(50) } }

        compose.runOnIdle { reselect.tryEmit(Unit) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(0, state.firstVisibleItemIndex) }
    }

    @Test fun `scroll column still goes to top after a reselect during user scroll`() {
        val reselect = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        lateinit var state: ScrollState
        lateinit var scope: CoroutineScope
        compose.setContent {
            state = rememberScrollState()
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalTabReselect provides reselect) {
                ScrollToTopOnTabReselect(state)
                Column(Modifier.height(200.dp).verticalScroll(state)) {
                    repeat(100) { Text("row $it", Modifier.height(40.dp)) }
                }
            }
        }
        compose.runOnIdle { runBlocking { state.scrollTo(2_000) } }
        val drag = compose.runOnIdle { scope.launch { state.scroll(MutatePriority.UserInput) { awaitCancellation() } } }
        compose.waitForIdle()
        compose.runOnIdle { reselect.tryEmit(Unit) }
        compose.waitForIdle()
        compose.runOnIdle { drag.cancel() }
        compose.runOnIdle { runBlocking { state.scrollTo(2_000) } }

        compose.runOnIdle { reselect.tryEmit(Unit) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(0, state.value) }
    }

    // MR !637 리뷰: 맨 위로 올리는 중에 같은 우선순위의 다른 스크롤이 끼어들어 이번 이동이 취소돼도 다음 탭 신호는 받는다.
    @Test fun `scroll column still handles the next reselect after its scroll was cancelled`() {
        val reselect = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        lateinit var state: ScrollState
        lateinit var scope: CoroutineScope
        compose.setContent {
            state = rememberScrollState()
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalTabReselect provides reselect) {
                ScrollToTopOnTabReselect(state)
                Column(Modifier.height(200.dp).verticalScroll(state)) {
                    repeat(100) { Text("row $it", Modifier.height(40.dp)) }
                }
            }
        }
        compose.runOnIdle { runBlocking { state.scrollTo(2_000) } }
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { reselect.tryEmit(Unit) }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
        // 올리는 도중에 같은 우선순위 스크롤이 잡아 이번 이동을 취소시킨다.
        val other = compose.runOnIdle { scope.launch { state.scroll(MutatePriority.PreventUserInput) { awaitCancellation() } } }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertTrue(state.value > 0) }
        compose.runOnIdle { other.cancel() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        compose.runOnIdle { reselect.tryEmit(Unit) }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(0, state.value) }
    }

    @Test fun `scroll step uses what is left so it lands exactly on top at the end`() {
        assertEquals(0f, scrollToTopStep(remaining = 0f, previous = 0.3f, progress = 0.5f))
        assertEquals(50f, scrollToTopStep(remaining = 100f, previous = 0.5f, progress = 0.75f))
        assertEquals(80f, scrollToTopStep(remaining = 80f, previous = 0.9f, progress = 1f))
    }

    @Test fun `distance to top uses passed item sizes and their average for unknown ones`() {
        val sizes = ListItemSizes()
        sizes.record(0, 100)
        sizes.record(1, 1200)
        assertEquals(1340f, sizes.distanceToTop(index = 2, offset = 40, spacing = 0))
        // 2번 높이를 모르면 0·1번 평균(650)으로 채운다.
        assertEquals(100f + 1200f + 650f + 3 * 8f, sizes.distanceToTop(index = 3, offset = 0, spacing = 8))
    }

    // S15P31E104-619: animateScrollToItem은 보이는 항목 평균으로 거리를 어림해, 위에 키 큰 카드(누적 거리)가 있으면
    // 어림한 곳에서 거의 멈췄다가 다시 출발했다. 기기에서 0.2초 넘게 카드가 맨 위에 걸려 있었다.
    @Test fun `lazy list keeps moving past a tall item and reaches top within the motion time`() {
        val reselect = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        lateinit var state: LazyListState
        compose.setContent {
            state = rememberLazyListState()
            CompositionLocalProvider(LocalTabReselect provides reselect) {
                ScrollToTopOnTabReselect(state)
                LazyColumn(state = state, modifier = Modifier.height(VIEWPORT.dp)) {
                    item { Box(Modifier.height(TITLE.dp)) }
                    item { Box(Modifier.height(TALL.dp)) }
                    items(SMALL_COUNT) { Box(Modifier.height(SMALL.dp)) }
                }
            }
        }
        // 사용자가 끝까지 내려 본 것처럼 조금씩 스크롤해 지나온 항목 높이가 남게 한다.
        repeat(SCROLL_STEPS) {
            compose.runOnIdle { state.dispatchRawDelta(SCROLL_STEP_PX) }
            compose.waitForIdle()
        }
        compose.runOnIdle { assertTrue(!state.canScrollForward) }
        val density = compose.density.density
        val heights = listOf(TITLE, TALL) + List(SMALL_COUNT) { SMALL }

        fun position(): Float =
            compose.runOnIdle { heights.take(state.firstVisibleItemIndex).sum() * density + state.firstVisibleItemScrollOffset }

        compose.mainClock.autoAdvance = false
        compose.runOnIdle { reselect.tryEmit(Unit) }
        val duration = LearnRunMotion().scrollToTop.durationMillis
        val positions = mutableListOf<Pair<Long, Float>>()
        var elapsed = 0L
        while (elapsed <= duration + 4 * FRAME_MILLIS) {
            compose.mainClock.advanceTimeByFrame()
            elapsed += FRAME_MILLIS
            positions += elapsed to position()
        }

        assertEquals(0f, positions.last().second)
        compose.runOnIdle { assertEquals(0, state.firstVisibleItemIndex) }
        // 앞 2/3 동안은 프레임마다 위로 움직인다.
        positions
            .zipWithNext()
            .filter { (_, next) -> next.first in FRAME_MILLIS * 3..duration * 2 / 3L }
            .forEach { (prev, next) -> assertTrue("${next.first}ms에 멈춤: ${prev.second} → ${next.second}", prev.second - next.second >= 1f) }
    }

    @Test fun `scroll column moves continuously through a tall card after taking over a drag`() {
        val reselect = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        lateinit var state: ScrollState
        lateinit var scope: CoroutineScope
        compose.setContent {
            state = rememberScrollState()
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalTabReselect provides reselect) {
                ScrollToTopOnTabReselect(state)
                Column(Modifier.height(VIEWPORT.dp).verticalScroll(state)) {
                    Box(Modifier.height(TITLE.dp))
                    Box(Modifier.height(TALL.dp))
                    repeat(SMALL_COUNT) { Box(Modifier.height(SMALL.dp)) }
                }
            }
        }
        compose.runOnIdle { runBlocking { state.scrollTo(state.maxValue) } }
        val drag = compose.runOnIdle { scope.launch { state.scroll(MutatePriority.UserInput) { awaitCancellation() } } }
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { reselect.tryEmit(Unit) }
        val positions = mutableListOf<Int>()
        val duration = LearnRunMotion().scrollToTop.durationMillis
        repeat((duration / FRAME_MILLIS + 5).toInt()) {
            compose.mainClock.advanceTimeByFrame()
            positions += compose.runOnIdle { state.value }
        }
        assertTrue(drag.isCancelled)
        assertEquals(0, positions.last())
        positions.zipWithNext().forEach { (before, after) -> assertTrue("$before -> $after", after <= before) }
        positions.take((duration / FRAME_MILLIS * 2 / 3).toInt()).drop(2).zipWithNext().forEach { (before, after) ->
            assertTrue("paused at $before -> $after", after < before)
        }
    }

    private companion object {
        const val VIEWPORT = 600
        const val TITLE = 100
        const val TALL = 1200
        const val SMALL = 80
        const val SMALL_COUNT = 12
        const val SCROLL_STEPS = 40
        const val SCROLL_STEP_PX = 120f
        const val FRAME_MILLIS = 16L
    }
}
