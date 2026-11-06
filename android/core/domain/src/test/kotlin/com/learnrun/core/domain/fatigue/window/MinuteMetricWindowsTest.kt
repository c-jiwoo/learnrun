package com.learnrun.core.domain.fatigue.window

import com.learnrun.core.domain.fatigue.FrameState
import com.learnrun.core.domain.fatigue.LiveRunFrame
import com.learnrun.core.domain.fatigue.MinuteMetric
import com.learnrun.core.domain.fatigue.input.RecordFrameSource
import com.learnrun.core.fixtures.fatigue.FatigueGapKind
import com.learnrun.core.fixtures.fatigue.FatigueRunBuilder
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MinuteMetricWindowsTest {
    private fun frames(block: FatigueRunBuilder.() -> Unit): List<LiveRunFrame> =
        RecordFrameSource.frames(FatigueScenarios.build("WINDOWS", block).run)

    private fun windows(
        frames: List<LiveRunFrame>,
        windows: MinuteMetricWindows = MinuteMetricWindows(),
    ): List<MinuteMetric> = frames.flatMap { windows.add(it) } + windows.flush()

    @Test
    fun `이동 1분마다 창 하나에 같은 출처 케이던스·심박 평균을 붙인다`() {
        val result =
            windows(
                frames {
                    phase(minutes = 10.0, paceSecPerKm = 360.0, cadenceSpm = 170.0, heartRateBpm = 150)
                },
            )

        assertEquals(10, result.size)
        result.forEachIndexed { i, window ->
            assertEquals(i * 60_000L, window.startMovingMs)
            assertEquals((i + 1) * 60_000L, window.endMovingMs)
            assertEquals(360.0, window.paceSecPerKm!!, 0.5)
            assertEquals(170.0, window.cadenceSpm!!, 1e-9)
            assertEquals(150.0, window.heartRateBpm!!, 1e-9)
            assertEquals(60, window.heartRateSampleCount)
        }
        // 첫 창은 경사 창(수평 30m)이 차기 전 GAP이 없는 초가 있어 GAP 페이스를 쓰지 않는다. 그 뒤는 평지라 원 페이스와 같다.
        assertNull(result.first().gapPaceSecPerKm)
        result.drop(1).forEach { assertEquals(it.paceSecPerKm!!, it.gapPaceSecPerKm!!, 0.5) }
    }

    @Test
    fun `일시정지·멈춤 동안은 시계를 멈추고 창을 끊지 않는다`() {
        val result =
            windows(
                frames {
                    phase(minutes = 6.0, paceSecPerKm = 360.0, cadenceSpm = 170.0)
                    gap(atMinutes = 2.0, seconds = 30, kind = FatigueGapKind.MANUAL_PAUSE)
                    gap(atMinutes = 4.0, seconds = 40, kind = FatigueGapKind.STOPPED)
                },
            )

        assertEquals(6, result.size)
        result.forEachIndexed { i, window ->
            assertEquals((i + 1) * 60_000L, window.endMovingMs)
            assertEquals(360.0, window.paceSecPerKm!!, 0.5)
        }
    }

    @Test
    fun `신호 끊김에서 창을 끊고 그 구간은 어느 창에도 넣지 않는다`() {
        val result =
            windows(
                frames {
                    phase(minutes = 5.0, paceSecPerKm = 360.0, cadenceSpm = 170.0)
                    // 이동 2:30~2:50 신호 끊김.
                    signalLost += 150_000L..170_000L
                },
            )

        // 2:00~2:30 창이 30초로 끊기고, 끊김 뒤 2:50부터 다시 센다.
        val cut = result.single { it.startMovingMs == 120_000L }
        assertEquals(150_000L, cut.endMovingMs)
        assertTrue(result.none { it.startMovingMs < 170_000L && it.endMovingMs > 150_000L })
        assertTrue(result.any { it.startMovingMs == 170_000L })
    }

    @Test
    fun `dropped 프레임이 든 창은 내보내지 않는다`() {
        val source = frames { phase(minutes = 4.0, paceSecPerKm = 360.0, cadenceSpm = 170.0) }
        // 이동 1:30 프레임에 샘플 버림이 있었다.
        val dropped = source.map { if (it.movingMs == 90_000L) it.copy(dropped = true) else it }

        val result = windows(dropped)

        assertEquals(listOf(0L, 120_000L, 180_000L), result.map { it.startMovingMs })
    }

    @Test
    fun `최근 10분 창만 남긴다`() {
        val windows = MinuteMetricWindows()
        frames { phase(minutes = 15.0, paceSecPerKm = 360.0) }.forEach { windows.add(it) }
        windows.flush()

        val recent = windows.recent
        assertEquals(15 * 60_000L, recent.last().endMovingMs)
        assertTrue(recent.first().endMovingMs >= recent.last().endMovingMs - MinuteMetricWindows.DEFAULT_RETAIN_MS)
        assertEquals(11, recent.size)
    }

    @Test
    fun `케이던스가 없으면 케이던스 평균이 비어 있다`() {
        val result =
            windows(
                frames {
                    phase(minutes = 2.0, paceSecPerKm = 360.0)
                    cadenceSource = null
                },
            )

        assertTrue(result.all { it.cadenceSpm == null && it.heartRateBpm == null && it.heartRateSampleCount == 0 })
    }

    @Test
    fun `첫 5초에 쉰 초가 있어 시작점 시각이 늦어져도 창은 같다`() {
        val source = frames { phase(minutes = 3.0, paceSecPerKm = 360.0, cadenceSpm = 170.0) }
        // 첫 프레임 5초 중 2초를 쉬었다. 이동 시간이 2초 줄고 프레임 상태는 PAUSED다.
        val shifted =
            source.mapIndexed { i, frame ->
                if (i == 0) frame.copy(state = FrameState.PAUSED, movingMs = 3_000L) else frame.copy(movingMs = frame.movingMs - 2_000L)
            }
        // 실제 출발 시각에 시작점을 직접 둔 경우.
        val origin =
            shifted.first().let {
                it.copy(at = it.at.minusSeconds(5), movingMs = 0, routeDeltaMeters = 0.0, cadence = emptyList(), heartRate = emptyList())
            }

        assertEquals(windows(listOf(origin) + shifted), windows(shifted))
    }
}
