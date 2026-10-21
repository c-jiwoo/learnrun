package com.learnrun.core.domain.fatigue.input

import com.learnrun.core.domain.fatigue.FrameState
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.tracking.RunSample
import com.learnrun.core.fixtures.fatigue.FatigueGapKind
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class RecordFrameSourceTest {
    @Test
    fun `같은 1Hz 데이터를 LiveFrameAssembler에 넣은 결과와 같다`() {
        val run =
            FatigueScenarios
                .build("SAME_INPUT") {
                    phase(minutes = 2.0, paceSecPerKm = 360.0, cadenceSpm = 170.0, heartRateBpm = 140)
                    phase(minutes = 1.0, paceSecPerKm = 400.0, cadenceSpm = 162.0, heartRateBpm = 150)
                    altitude = false
                }.run
        val points = run.tracking.routePoints
        var distance = 0.0
        // 006이 같은 달리기에서 냈을 1Hz 샘플. 경로 점이 1초마다 있어 거리 누적이 같다.
        val live =
            points.drop(1).mapIndexed { i, point ->
                distance += RecordFrameSource.distanceMeters(points[i], point)
                val cadence = run.tracking.cadenceSamples.single { it.at == point.at }
                RunSample(
                    at = point.at,
                    elapsedMs = Duration.between(run.startedAt, point.at).toMillis(),
                    movingMs = Duration.between(run.startedAt, point.at).toMillis(),
                    distanceMeters = distance,
                    speedMps = null,
                    paceSecPerKm = null,
                    liveGap = null,
                    cadenceSpm = cadence.spm,
                    cadenceSource = cadence.source,
                    heartRateBpm =
                        run.tracking.heartRateSamples!!
                            .single { it.at == point.at }
                            .bpm,
                    altitudeMeters = null,
                    excluded = false,
                    excludedReason = null,
                    policyTag = null,
                    paceState = null,
                )
            }
        val assembler = LiveFrameAssembler()
        val expected = live.mapNotNull { assembler.add(it) } + listOfNotNull(assembler.flush())

        val actual = RecordFrameSource.frames(run)

        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (e, a) ->
            assertEquals(e.copy(routeDeltaMeters = 0.0, distanceMeters = 0.0), a.copy(routeDeltaMeters = 0.0, distanceMeters = 0.0))
            assertEquals(e.routeDeltaMeters, a.routeDeltaMeters, 1e-6)
            assertEquals(e.distanceMeters, a.distanceMeters, 1e-6)
        }
    }

    @Test
    fun `pauses와 segments로 프레임 상태를 만들고 비이동 구간은 이동 시간에 넣지 않는다`() {
        val run =
            FatigueScenarios
                .build("GAPS") {
                    phase(minutes = 20.0, paceSecPerKm = 360.0, cadenceSpm = 170.0)
                    gap(atMinutes = 4.0, seconds = 30, kind = FatigueGapKind.AUTO_PAUSE)
                    gap(atMinutes = 8.0, seconds = 40, kind = FatigueGapKind.STOPPED)
                    gap(atMinutes = 12.0, seconds = 20, kind = FatigueGapKind.APP_GAP)
                    signalLost += 16 * 60_000L..16 * 60_000L + 20_000L
                }.run
        val frames = RecordFrameSource.frames(run)
        val byState = frames.groupBy { it.state }

        assertEquals(30_000L / 5_000, byState.getValue(FrameState.PAUSED).size.toLong())
        assertEquals(40_000L / 5_000, byState.getValue(FrameState.STOPPED_EXCLUDED).size.toLong())
        // 앱 공백 20초 + 신호 끊김 20초. 앱 공백만 이동 시간에서 빠진다.
        assertEquals((20_000L + 20_000L) / 5_000, byState.getValue(FrameState.SIGNAL_LOST).size.toLong())
        assertEquals(run.tracking.movingMs, frames.last().movingMs)
        frames.filter { it.state == FrameState.PAUSED || it.state == FrameState.STOPPED_EXCLUDED }.forEach {
            assertEquals(0.0, it.routeDeltaMeters, 1e-9)
        }
    }

    @Test
    fun `GAP 거리는 기기 고도로 만들고 고도가 없으면 null이다`() {
        val flat = FatigueScenarios.build("FLAT") { phase(minutes = 3.0, paceSecPerKm = 360.0) }.run
        val noElevation =
            FatigueScenarios
                .build("NO_ELEVATION") {
                    phase(minutes = 3.0, paceSecPerKm = 360.0)
                    altitude = false
                }.run

        // 평지라 경사 창(수평 30m)이 찬 뒤에는 GAP 거리가 실제 거리와 같다.
        val last = RecordFrameSource.frames(flat).last()
        assertNotNull(last.gapDistanceMeters)
        assertEquals(last.routeDeltaMeters, last.gapDistanceMeters!!, 0.05)
        assertTrue(RecordFrameSource.frames(noElevation).all { it.gapDistanceMeters == null })
    }

    @Test
    fun `심박은 trusted이고 WATCH_LIVE인 샘플만 쓴다`() {
        fun heartRates(source: HeartRateSource) =
            RecordFrameSource
                .frames(
                    FatigueScenarios
                        .build("HR_$source") {
                            phase(minutes = 1.0, paceSecPerKm = 360.0, heartRateBpm = 150)
                            heartRateSource = source
                        }.run,
                ).sumOf { it.heartRate.size }

        assertEquals(60, heartRates(HeartRateSource.WATCH_LIVE))
        assertEquals(0, heartRates(HeartRateSource.WATCH_RETRY))
        assertEquals(0, heartRates(HeartRateSource.HEALTH_CONNECT))
    }
}
