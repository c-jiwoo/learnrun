package com.learnrun.core.domain.fatigue.window

import com.learnrun.core.domain.fatigue.FrameState
import com.learnrun.core.domain.fatigue.LiveRunFrame
import com.learnrun.core.domain.fatigue.input.RecordFrameSource
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PaceSpikeFilterTest {
    private fun filter(frames: List<LiveRunFrame>): List<LiveRunFrame> =
        PaceSpikeFilter().let { f ->
            frames.flatMap { f.add(it) } +
                f.flush()
        }

    @Test
    fun `10초 GPS 튐은 지워진다`() {
        val frames = RecordFrameSource.frames(FatigueScenarios.gpsSpike10s().run)
        val normal = 5 * 1_000.0 / 360.0

        val filtered = filter(frames)

        assertEquals(frames.size, filtered.size)
        assertTrue(frames.any { it.routeDeltaMeters > normal * 2 })
        // 경사 창이 차기 전 첫 프레임들은 빼고 본다.
        filtered.drop(3).filter { it.state == FrameState.RUNNING }.forEach { assertEquals(normal, it.routeDeltaMeters, 0.05) }
    }

    @Test
    fun `30초 넘게 이어진 계단식 저하는 그대로 남는다`() {
        val frames = RecordFrameSource.frames(FatigueScenarios.cadenceDrop15Min().run)

        val filtered = filter(frames)

        frames.zip(filtered).forEach { (before, after) -> assertEquals(before.routeDeltaMeters, after.routeDeltaMeters, 0.05) }
    }

    @Test
    fun `1분 10초 저하는 남고 30초 저하는 지워진다`() {
        fun slowFrames(seconds: Int): Int {
            val run =
                FatigueScenarios
                    .build("SLOW_$seconds") {
                        phase(minutes = 5.0, paceSecPerKm = 360.0)
                        phase(minutes = seconds / 60.0, paceSecPerKm = 403.2)
                        phase(minutes = 5.0, paceSecPerKm = 360.0)
                    }.run
            return filter(RecordFrameSource.frames(run)).count { it.routeDeltaMeters < 5 * 1_000.0 / 380.0 }
        }

        assertEquals(14, slowFrames(70))
        assertEquals(0, slowFrames(30))
    }

    @Test
    fun `RUNNING이 아닌 프레임은 그대로 내보낸다`() {
        val frames = RecordFrameSource.frames(FatigueScenarios.autoPause30s().run)

        val filtered = filter(frames)

        frames.zip(filtered).filter { it.first.state != FrameState.RUNNING }.forEach { (before, after) -> assertEquals(before, after) }
        assertEquals(frames.map { it.at }, filtered.map { it.at })
    }
}
