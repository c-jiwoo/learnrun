package com.learnrun.feature.records.distance

import androidx.compose.runtime.MonotonicFrameClock
import com.learnrun.feature.records.distance.scene.DistanceSceneLayout
import com.learnrun.feature.records.distance.scene.DistanceSceneState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DistanceSceneStateTest {
    private fun TestScope.clock() =
        object : MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
                delay(16)
                return onFrame(testScheduler.currentTime * 1_000_000)
            }
        }

    @Test
    fun `card taps cycle near home and return from a distant target`() =
        runTest {
            for (reduced in listOf(true, false)) {
                val clock = clock()
                val scope = CoroutineScope(coroutineContext + clock)
                val layout = DistanceSceneLayout()
                val state = DistanceSceneState(layout, 37_420.0, null, reduced, scope, 1f, { _, key -> key })
                state.attachViewport(390)
                val entry = launch(clock) { state.enter() }
                advanceTimeBy(5_000)
                runCurrent()
                assertTrue(entry.isCompleted)
                assertEquals(listOf("MARIANA_TRENCH"), state.reelLines)

                state.onCardTap()
                advanceTimeBy(2_000)
                runCurrent()
                assertEquals(listOf("PANAMA_CANAL"), state.reelLines)
                assertTrue(state.atHome())
                state.onCardTap()
                advanceTimeBy(2_000)
                runCurrent()
                assertEquals(listOf("MARIANA_TRENCH"), state.reelLines)

                state.focusTarget("MOON")
                advanceTimeBy(2_000)
                runCurrent()
                assertEquals("MOON", state.focusKey)
                state.onCardTap()
                advanceTimeBy(2_000)
                runCurrent()
                assertTrue(state.atHome())
                assertNull(state.focusKey)
                assertEquals(listOf("MARIANA_TRENCH"), state.reelLines)
            }
        }

    @Test
    fun `running from last shown locks interaction and finishes with no fresh targets`() =
        runTest {
            val clock = clock()
            val scope = CoroutineScope(coroutineContext + clock)
            val layout = DistanceSceneLayout()
            val state = DistanceSceneState(layout, 84_000.0, 76_000.0, false, scope, 1f, { _, key -> key })
            state.attachViewport(390)
            val entry = launch(clock) { state.enter() }
            runCurrent()
            assertTrue(state.celebrating)
            assertFalse(state.goalVisible)
            assertTrue(state.isFresh("PANAMA_CANAL"))
            val phrase = state.reelLines
            state.focusTarget("MOON")
            state.onCardTap()
            state.goHome()
            state.onUserScrollStarted()
            state.onScrollSettled()
            assertNull(state.focusKey)
            assertEquals(phrase, state.reelLines)
            advanceTimeBy(10_000)
            runCurrent()
            assertTrue(entry.isCompleted)
            assertFalse(state.celebrating)
            assertTrue(state.goalVisible)
            assertTrue(state.fresh.isEmpty())
            assertEquals(84_000.0, state.displayMeters)
            assertEquals(layout.markerX(84_000.0), state.mascotX)
            assertEquals(1, state.glows["PANAMA_CANAL"])
            assertEquals(listOf("PANAMA_CANAL"), state.reelLines)
            state.enter()
            assertEquals(1, state.glows["PANAMA_CANAL"])
        }

    @Test
    fun `cancelled entry releases locks and can be entered again`() =
        runTest {
            val clock = clock()
            val scope = CoroutineScope(coroutineContext + clock)
            val state = DistanceSceneState(DistanceSceneLayout(), 84_000.0, 76_000.0, false, scope, 1f, { _, key -> key })
            state.attachViewport(390)
            val entry = launch(clock) { state.enter() }
            runCurrent()
            assertTrue(state.celebrating)
            entry.cancel()
            runCurrent()
            assertFalse(state.celebrating)
            assertTrue(state.goalVisible)
            assertTrue(state.fresh.isEmpty())
            assertFalse(state.reelSpinning)
            val retry = launch(clock) { state.enter() }
            advanceTimeBy(10_000)
            runCurrent()
            assertTrue(retry.isCompleted)
            assertFalse(state.celebrating)
            assertTrue(state.fresh.isEmpty())
            assertEquals(84_000.0, state.displayMeters)
        }

    @Test
    fun `reduced motion shows the final state without celebrating`() =
        runTest {
            val state = DistanceSceneState(DistanceSceneLayout(), 84_000.0, 76_000.0, true, backgroundScope, 1f, { _, key -> key })
            state.attachViewport(390)
            state.enter()
            assertEquals(84_000.0, state.displayMeters)
            assertEquals(listOf("PANAMA_CANAL"), state.reelLines)
            assertFalse(state.celebrating)
            assertTrue(state.fresh.isEmpty())
            assertTrue(state.atHome())
            assertTrue(state.glows.isEmpty())
        }

    @Test
    fun `manual scroll updates focus and returning home clears it`() =
        runTest {
            for (reduced in listOf(true, false)) {
                val clock = clock()
                val scope = CoroutineScope(coroutineContext + clock)
                val layout = DistanceSceneLayout()
                val state = DistanceSceneState(layout, 12_000.0, null, reduced, scope, 1f, { _, key -> key })
                state.attachViewport(390)
                launch(clock) { state.enter() }
                advanceTimeBy(5_000)
                runCurrent()
                state.onUserScrollStarted()
                state.scroll.scrollTo(layout.centeredScroll(layout.slotOf("PANAMA_CANAL")!!.x, 390f).toInt())
                state.onScrollSettled()
                assertEquals("PANAMA_CANAL", state.focusKey)
                state.onUserScrollStarted()
                state.scroll.scrollTo(layout.homeScroll(12_000.0, 390f).toInt())
                state.onScrollSettled()
                assertNull(state.focusKey)
            }
        }

    @Test
    fun `nearby target stays selected after programmatic scroll settles`() =
        runTest {
            val layout = DistanceSceneLayout()
            val state = DistanceSceneState(layout, 12_000.0, null, true, backgroundScope, 1f, { _, key -> key })
            state.attachViewport(390)
            state.enter()
            state.focusTarget("MARIANA_TRENCH")
            runCurrent()
            assertTrue(state.atHome())
            state.onScrollSettled()
            assertEquals("MARIANA_TRENCH", state.focusKey)
            assertEquals(listOf("MARIANA_TRENCH"), state.reelLines)

            state.onUserScrollStarted()
            state.scroll.scrollTo(layout.homeScroll(12_000.0, 390f).toInt())
            state.onScrollSettled()
            assertNull(state.focusKey)
        }

    @Test
    fun `이번 방문에 이미 등장했으면 연출 없이 끝난 모습에서 시작한다`() =
        runTest {
            val layout = DistanceSceneLayout()
            val state =
                DistanceSceneState(layout, 84_000.0, 76_000.0, false, backgroundScope, 1f, { _, key -> key }, entered = true)
            // 다시 만들어진 첫 프레임부터 숫자·문구가 끝 값이다.
            assertEquals(84_000.0, state.displayMeters)
            assertEquals(listOf(layout.homeKey(84_000.0)), state.reelLines)
            state.attachViewport(390)
            assertTrue(state.atHome())
            state.enter()
            assertTrue(state.atHome())
            assertFalse(state.celebrating)
            assertTrue(state.fresh.isEmpty())
        }

    @Test
    fun `목록 스크롤로 다시 만들어지면 옮겨 둔 위치와 표시줄 대상을 되살린다`() =
        runTest {
            val layout = DistanceSceneLayout()
            val moon = layout.centeredScroll(layout.slotOf("MOON")!!.x, 390f)
            val state =
                DistanceSceneState(
                    layout,
                    12_000.0,
                    null,
                    false,
                    backgroundScope,
                    1f,
                    { _, key -> key },
                    entered = true,
                    restoredScroll = moon,
                )
            state.attachViewport(390)
            // 첫 프레임부터 옮겨 둔 곳이다. 내 위치로 갔다가 돌아오지 않는다.
            assertEquals(moon, state.sceneScroll, 1f)
            state.enter()
            assertEquals(moon, state.sceneScroll, 1f)
            assertFalse(state.atHome())
            assertEquals("MOON", state.focusKey)
        }

    @Test
    fun `새 방문이면 옮겨 둔 위치가 있어도 내 위치에서 등장한다`() =
        runTest {
            val layout = DistanceSceneLayout()
            val moon = layout.centeredScroll(layout.slotOf("MOON")!!.x, 390f)
            val state =
                DistanceSceneState(layout, 12_000.0, null, true, backgroundScope, 1f, { _, key -> key }, restoredScroll = moon)
            state.attachViewport(390)
            state.enter()
            assertTrue(state.atHome())
            assertNull(state.focusKey)
        }

    @Test
    fun `달려오기 연출이 끝나기 전에는 등장이 끝나지 않은 것으로 본다`() =
        runTest {
            val clock = clock()
            val scope = CoroutineScope(coroutineContext + clock)
            val state = DistanceSceneState(DistanceSceneLayout(), 84_000.0, 76_000.0, false, scope, 1f, { _, key -> key })
            state.attachViewport(390)
            assertFalse(state.entryDone)
            val entry = launch(clock) { state.enter() }
            advanceTimeBy(300)
            runCurrent()
            // 연출 중 위치는 목록 재생성 때 되살릴 위치로 남기지 않는다.
            assertFalse(state.entryDone)
            advanceTimeBy(10_000)
            runCurrent()
            assertTrue(entry.isCompleted)
            assertTrue(state.entryDone)
        }
}
