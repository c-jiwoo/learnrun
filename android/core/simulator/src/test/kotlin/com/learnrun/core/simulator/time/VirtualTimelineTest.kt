package com.learnrun.core.simulator.time

import com.learnrun.core.simulator.scenario.ScenarioClock
import com.learnrun.core.simulator.time.VirtualTimeline.Phase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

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

    // T117: 앱 재생은 엔진이 다른 스레드에서 돈다. 한 번에 여러 초를 진행해도 깨운 코루틴이 다음 대기를 걸 때까지 기다려 1초 tick을 빠뜨리지 않는다.
    @Test
    fun `다른 스레드의 1초 tick은 한 번에 여러 초를 진행해도 하나도 빠지지 않는다`() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val timeline = VirtualTimeline(origin, wakeSettleMs = 2_000)
            val ticks = CopyOnWriteArrayList<Long>()
            val job =
                CoroutineScope(executor.asCoroutineDispatcher()).launch {
                    while (ticks.size < 10) {
                        timeline.waiter.delay(1_000 - timeline.nowMs % 1_000)
                        Thread.sleep(5) // 엔진 tick 처리 시간
                        ticks += timeline.nowMs
                    }
                }
            awaitDeadline(timeline)

            timeline.advanceTo(10_000)

            assertEquals((1..10).map { it * 1_000L }, ticks.toList())
            runBlocking { withTimeout(2_000) { job.join() } }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `깨운 코루틴이 다음 대기를 걸지 않으면 상한 시간만 기다리고 진행한다`() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val timeline = VirtualTimeline(origin, wakeSettleMs = 100)
            val gate = CompletableDeferred<Unit>()
            val job =
                CoroutineScope(executor.asCoroutineDispatcher()).launch {
                    timeline.waiter.delay(1_000)
                    gate.await()
                }
            awaitDeadline(timeline)

            val started = System.nanoTime()
            timeline.advanceTo(5_000)
            val tookMs = (System.nanoTime() - started) / 1_000_000

            assertEquals(5_000L, timeline.nowMs)
            assertTrue(tookMs in 100..1_500, "걸린 시간 ${tookMs}ms")
            job.cancel()
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `다른 스레드에 넘긴 입력은 처리를 마칠 때까지 같은 시각 tick보다 먼저 끝난다`() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val timeline = VirtualTimeline(origin, wakeSettleMs = 2_000)
            val handled = CopyOnWriteArrayList<Long>()
            val seenAtTick = mutableListOf<Int>()
            (1..5).forEach { second ->
                timeline.schedule(second * 1_000L, Phase.INPUT) {
                    val at = timeline.nowMs
                    timeline.handOff(1)
                    executor.execute {
                        Thread.sleep(20) // 엔진이 입력을 처리하는 시간
                        handled += at
                        timeline.handled()
                    }
                }
                timeline.schedule(second * 1_000L, Phase.TICK) { seenAtTick += handled.size }
            }

            timeline.advanceTo(5_000)

            assertEquals(listOf(1, 2, 3, 4, 5), seenAtTick)
        } finally {
            executor.shutdownNow()
        }
    }

    // T120: 다시 대기로 돌아오지 않는 코루틴(음성 큐) 때문에 오래 멈추지 않게 깨운 코루틴 상한은 짧게 두고, 입력 처리 상한은 따로 둔다.
    @Test
    fun `입력 처리 상한은 깨운 코루틴 상한과 따로 적용한다`() {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val timeline = VirtualTimeline(origin, wakeSettleMs = 100, handOffSettleMs = 2_000)
            val handled = CopyOnWriteArrayList<Long>()
            val seenAtTick = mutableListOf<Int>()
            timeline.schedule(1_000, Phase.INPUT) {
                timeline.handOff(1)
                executor.execute {
                    Thread.sleep(300) // 깨운 코루틴 상한보다 오래 걸리는 입력 처리
                    handled += 1_000
                    timeline.handled()
                }
            }
            timeline.schedule(1_000, Phase.TICK) { seenAtTick += handled.size }
            val gate = CompletableDeferred<Unit>()
            val job =
                CoroutineScope(executor.asCoroutineDispatcher()).launch {
                    timeline.waiter.delay(2_000)
                    gate.await() // 다시 대기로 돌아오지 않는다
                }
            awaitDeadline(timeline)

            val started = System.nanoTime()
            timeline.advanceTo(3_000)
            val tookMs = (System.nanoTime() - started) / 1_000_000

            assertEquals(listOf(1), seenAtTick)
            // 입력 300ms + 깨운 코루틴 상한 100ms 근처에서 끝난다. 2초를 기다리지 않는다.
            assertTrue(tookMs in 350..1_500, "걸린 시간 ${tookMs}ms")
            job.cancel()
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `처리 완료가 오지 않으면 상한 시간만 기다리고 상한이 0이면 기다리지 않는다`() {
        val capped = VirtualTimeline(origin, wakeSettleMs = 100)
        capped.schedule(1_000, Phase.INPUT) { capped.handOff(1) }
        val started = System.nanoTime()
        capped.advanceTo(2_000)
        val tookMs = (System.nanoTime() - started) / 1_000_000
        assertTrue(tookMs in 100..1_500, "걸린 시간 ${tookMs}ms")

        val jvm = VirtualTimeline(origin)
        jvm.schedule(1_000, Phase.INPUT) { jvm.handOff(1) }
        val jvmStarted = System.nanoTime()
        jvm.advanceTo(2_000)
        assertTrue((System.nanoTime() - jvmStarted) / 1_000_000 < 100)
    }

    @Test
    fun `가상 대기에 들어간 코루틴이 있는지 알려 주고 입력 deadline은 세지 않는다`() {
        val dispatcher = StandardTestDispatcher()
        val scope = TestScope(dispatcher)
        val timeline = VirtualTimeline(origin, settle = { scope.runCurrent() })
        timeline.schedule(500, Phase.INPUT) {}
        assertTrue(!timeline.hasSleepingWaiter())

        val job = scope.launch { timeline.waiter.delay(1_000) }
        scope.runCurrent()
        assertTrue(timeline.hasSleepingWaiter())

        timeline.advanceTo(1_000)
        assertTrue(!timeline.hasSleepingWaiter())
        assertTrue(job.isCompleted)
    }

    private fun awaitDeadline(timeline: VirtualTimeline) {
        val until = System.nanoTime() + 2_000_000_000L
        while (timeline.nextDeadlineMs() == null) {
            check(System.nanoTime() < until) { "대기가 등록되지 않았다" }
            Thread.sleep(1)
        }
    }
}
