package com.learnrun.core.simulator.time

import com.learnrun.core.simulator.scenario.ScenarioClock
import com.learnrun.core.simulator.time.VirtualTimeline.Phase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId

// T019: 배속·도중 전환에서 deadline을 하나도 건너뛰지 않고, 일시정지 중에는 진행하지 않으며, 같은 시각 처리 순서가 고정된다.
@OptIn(ExperimentalCoroutinesApi::class)
class VirtualTimelineTest {
    private val origin =
        ScenarioClock(
            startedAt = OffsetDateTime.parse("2026-05-01T06:00:00+09:00"),
            zoneId = ZoneId.of("Asia/Seoul"),
            monotonicOriginNanos = 5_000_000_000L,
            bootCount = 3,
        )

    @Test
    fun `배속 1·10·60과 도중 전환에서 모든 deadline을 순서대로 한 번씩 처리한다`() {
        val timeline = VirtualTimeline(origin)
        val fired = mutableListOf<Long>()
        val expected = (1..300).map { it * 1_000L }
        expected.forEach { at -> timeline.schedule(at, Phase.TICK) { fired += timeline.nowMs } }

        timeline.advanceReal(10_000) // ×1 → 10초
        timeline.speed = 10
        timeline.advanceReal(3_000) // ×10 → 40초
        timeline.advanceReal(777) // 끝이 deadline 사이에 걸려도 남은 것은 다음에 처리한다
        timeline.speed = 60
        timeline.advanceReal(4_000) // ×60 → 287.77초
        timeline.speed = 1
        timeline.advanceReal(20_000)

        // 각 deadline은 자기 시각을 현재 시각으로 보며 처리된다.
        assertEquals(expected, fired)
        assertEquals(307_770L, timeline.nowMs)
    }

    @Test
    fun `같은 실제 시간이면 배속에 비례해 진행하고 지원하지 않는 배속은 거절한다`() {
        val slow = VirtualTimeline(origin, initialSpeed = 1)
        val fast = VirtualTimeline(origin, initialSpeed = 60)

        slow.advanceReal(1_500)
        fast.advanceReal(1_500)

        assertEquals(1_500L, slow.nowMs)
        assertEquals(90_000L, fast.nowMs)
        assertThrows(IllegalArgumentException::class.java) { slow.speed = 5 }
    }

    @Test
    fun `일시정지 중에는 시간도 deadline도 진행하지 않고 재개하면 남은 대기부터 이어 간다`() {
        val timeline = VirtualTimeline(origin, initialSpeed = 10)
        val fired = mutableListOf<Long>()
        timeline.schedule(5_000, Phase.TICK) { fired += timeline.nowMs }
        timeline.advanceReal(200) // 2초

        timeline.paused = true
        assertEquals(0, timeline.advanceReal(60_000))
        assertEquals(0, timeline.advanceTo(10_000))
        assertEquals(2_000L, timeline.nowMs)
        assertTrue(fired.isEmpty())

        timeline.paused = false
        timeline.advanceReal(300) // 5초 도달
        assertEquals(listOf(5_000L), fired)
        assertEquals(5_000L, timeline.nowMs)
    }

    @Test
    fun `deadline 처리 중 일시정지하면 같은 진행에서 남은 deadline을 처리하지 않는다`() {
        val timeline = VirtualTimeline(origin)
        val fired = mutableListOf<Long>()
        timeline.schedule(1_000, Phase.EVENT) {
            fired += 1_000
            timeline.paused = true
        }
        timeline.schedule(2_000, Phase.EVENT) { fired += 2_000 }

        timeline.advanceTo(3_000)

        assertEquals(listOf(1_000L), fired)
        assertEquals(1_000L, timeline.nowMs)
    }

    @Test
    fun `같은 시각은 이벤트·명령 → 입력 채널 → tick·wake → 파생 처리 순서이고 같은 단계는 등록 순서다`() {
        val timeline = VirtualTimeline(origin)
        val order = mutableListOf<String>()
        timeline.schedule(1_000, Phase.DERIVED) { order += "derived" }
        timeline.schedule(1_000, Phase.TICK) { order += "tick" }
        timeline.schedule(1_000, Phase.INPUT) { order += "location" }
        timeline.schedule(1_000, Phase.INPUT) { order += "steps" }
        timeline.schedule(1_000, Phase.EVENT) { order += "event" }
        timeline.schedule(999, Phase.DERIVED) { order += "before" }

        timeline.advanceTo(1_000)

        assertEquals(listOf("before", "event", "location", "steps", "tick", "derived"), order)
    }

    @Test
    fun `취소한 deadline은 처리하지 않고 지난 시각에는 등록할 수 없다`() {
        val timeline = VirtualTimeline(origin)
        var fired = false
        timeline.schedule(1_000, Phase.TICK) { fired = true }.cancel()
        timeline.advanceTo(2_000)

        assertTrue(!fired)
        assertNull(timeline.nextDeadlineMs())
        assertThrows(IllegalArgumentException::class.java) { timeline.schedule(1_999, Phase.TICK) {} }
    }

    @Test
    fun `시계·monotonic은 시나리오 원점에 가상 경과 시간을 더한 값이다`() {
        val timeline = VirtualTimeline(origin)
        timeline.advanceTo(90_500)

        assertEquals(Instant.parse("2026-04-30T21:01:30.500Z"), timeline.clock.now())
        assertEquals(ZoneId.of("Asia/Seoul"), timeline.clock.zoneId())
        assertEquals(5_000_000_000L + 90_500L * 1_000_000L, timeline.monotonic.elapsedRealtimeNanos())
        assertEquals(3, timeline.monotonic.bootCount())
    }

    @Test
    fun `대기와 timeout은 가상 시간으로 끝난다`() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val timeline = VirtualTimeline(origin, settle = { scope.runCurrent() })
        val woke = mutableListOf<Long>()
        var timedOut: String? = "not-run"
        var finished: String? = null
        val gate = CompletableDeferred<String>()

        scope.launch {
            timeline.waiter.delay(3_000)
            woke += timeline.nowMs
        }
        scope.launch { timedOut = timeline.waiter.withTimeoutOrNull(2_000) { CompletableDeferred<String>().await() } }
        scope.launch { finished = timeline.waiter.withTimeoutOrNull(10_000) { gate.await() } }
        scope.runCurrent()

        timeline.advanceTo(1_999)
        assertEquals("not-run", timedOut)
        timeline.advanceTo(2_000)
        assertNull(timedOut)

        gate.complete("done")
        scope.runCurrent()
        timeline.advanceTo(3_000)

        assertEquals(listOf(3_000L), woke)
        assertEquals("done", finished)
        // 끝난 timeout의 deadline은 남지 않는다.
        assertNull(timeline.nextDeadlineMs())
    }
}
