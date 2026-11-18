package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.fatigue.input.RecordFrameSource
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.system.measureNanoTime

class FatigueEnginePerformanceTest {
    @Test
    fun `2시간 달리기 tick 평균 1ms 이하이며 창이 늘지 않는다`() {
        val rows = mutableListOf("kind,ticks,averageMs,maxRetainedWindows")
        run {
            val scenario = FatigueScenarios.build("TWO_HOURS") { phase(120.0, 360.0, 172.0, 140) }
            val frames = RecordFrameSource.frames(scenario.run)
            assertEquals(1440, frames.size)

            fun engine() =
                FatigueEngine(scenario.context(), FatigueEngine.defaultDetectors()) { kind, at ->
                    FatigueEngine.replayId(scenario.run.id, kind, at)
                }
            // 프레임 변환과 JIT 준비를 측정에서 빼고 실제 step 안의 MinutePaceSeries 계산은 포함한다.
            val warm = engine()
            frames.forEach(warm::step)
            val measured = engine()
            var maxWindows = 0
            val nanos =
                frames.sumOf { frame ->
                    val duration = measureNanoTime { measured.step(frame) }
                    // 엔진 외부 계약을 늘리지 않고 실제 보관 중인 두 레인의 창 수를 검사한다.
                    listOf("steadyLane", "heartRateLane").forEach { name ->
                        val lane =
                            FatigueEngine::class.java
                                .getDeclaredField(name)
                                .apply { isAccessible = true }
                                .get(measured)
                        val field = lane.javaClass.getDeclaredField("windows").apply { isAccessible = true }
                        val windows = field.get(lane) as List<*>
                        maxWindows = maxOf(maxWindows, windows.size)
                        assertTrue(windows.size <= 11, "10분 경계 창 포함 최대 11개: ${windows.size}")
                    }
                    duration
                }
            val averageMs = nanos / frames.size / 1_000_000.0
            rows += "${scenario.run.kind},${frames.size},$averageMs,$maxWindows"
            File("build/reports/fatigue/performance.csv").apply {
                parentFile.mkdirs()
                writeText(rows.joinToString("\n"))
            }
            assertTrue(maxWindows >= 10, "보관 검사에 실제 창이 있어야 한다")
            assertTrue(averageMs <= 1.0, "평균 tick 처리 $averageMs ms > 1ms")
        }
    }
}
