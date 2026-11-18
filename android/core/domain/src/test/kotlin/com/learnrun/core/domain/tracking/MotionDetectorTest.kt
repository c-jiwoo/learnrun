package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.tracking.MotionDetector.Transition
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T015: 멈춤·재개 판정(research 7절). 1초마다 속도·걸음 누적값을 넣는다.
class MotionDetectorTest {
    @Test
    fun `거리 확인에 쓸 멈춤과 재개 후보 시각은 확정 전까지만 유지한다`() {
        val detector = MotionDetector()
        repeat(10) { detector.update(it * 1_000L, 2.5, null) }
        detector.update(10_000, 0.1, null)
        assertNull(detector.pendingStopSinceMs)
        detector.update(11_000, 0.1, null)
        assertEquals(11_000L, detector.pendingStopSinceMs)
        for (second in 12L..15L) detector.update(second * 1_000, 0.1, null)
        assertTrue(detector.stopped)
        assertNull(detector.pendingStopSinceMs)
        assertNull(detector.pendingResumeSinceMs)
        detector.update(16_000, 2.5, null)
        detector.update(17_000, 2.5, null)
        assertEquals(17_000L, detector.pendingResumeSinceMs)
        detector.update(18_000, 2.5, null)
        val resumed = detector.update(19_000, 2.5, null)
        assertEquals(Transition.Resumed(17_000), resumed.transition)
        assertNull(detector.pendingResumeSinceMs)
        detector.reset()
        assertNull(detector.pendingStopSinceMs)
    }

    private val run = 2.5
    private val still = 0.1

    /** [speeds] 초마다 속도, [spm]은 그 초 걸음 속도. 결과 목록을 돌려준다. */
    private fun feed(
        detector: MotionDetector,
        speeds: List<Double>,
        spm: (Int) -> Double = { if (speeds[it] > 1.0) 170.0 else 0.0 },
    ): List<MotionDetector.Result> {
        var steps = 0.0
        return speeds.mapIndexed { second, speed ->
            steps += spm(second) / 60
            detector.update(second * 1_000L, speed, steps)
        }
    }

    @Test
    fun `속도 중앙값이 1_5kmh 아래로 5초 이어지면 멈춤이고 시작 시각은 느려진 초다`() {
        val results = feed(MotionDetector(), List(10) { run } + List(10) { still })

        val stop = results.indexOfFirst { it.transition is Transition.Stopped }
        // 3점 중앙값이라 느린 값이 두 개 들어온 11초부터 느림으로 본다. 5초가 차는 15초에 멈춤이다.
        assertEquals(15, stop)
        assertEquals(Transition.Stopped(11_000), results[stop].transition)
        assertTrue(results.last().stopped)
        assertEquals(19_000L - 11_000, results.last().stoppedForMs)
    }

    @Test
    fun `3kmh 이상이 3초 이어지면 재개한다`() {
        // 걸음 없이 속도만 돌아오는 경우(걸음 센서 없음). 빨라진 값이 중앙값이 되는 21초부터 3초째인 23초에 재개한다.
        val speeds = List(10) { run } + List(10) { still } + List(5) { run }
        val results = feed(MotionDetector(), speeds) { if (it < 10) 170.0 else 0.0 }

        val resumed = results.indexOfFirst { it.transition is Transition.Resumed }
        assertEquals(23, resumed)
        assertEquals(Transition.Resumed(21_000), results[resumed].transition)
        assertFalse(results.last().stopped)
        assertEquals(10_000L, results.last().totalStoppedMs)
    }

    @Test
    fun `3초 연속 걸음과 1_5kmh 이상 속도면 그 걸음이 시작된 시각에 재개한다`() {
        val results = feed(MotionDetector(), List(10) { run } + List(10) { still } + List(5) { run })

        val resumed = results.indexOfFirst { it.transition is Transition.Resumed }
        // 20초부터 걸음이 붙어 22초에 3초가 찬다. 속도 중앙값도 21초부터 1.5km/h를 넘는다.
        assertEquals(22, resumed)
        assertEquals(Transition.Resumed(20_000), results[resumed].transition)
        assertEquals(9_000L, results.last().totalStoppedMs)
    }

    @Test
    fun `걸음이 잡혀도 속도 중앙값이 1_5kmh 아래로 5초면 멈춤이다`() {
        // T234: 걸음은 멈춤을 막지 않는다. 0.35m/s(1.26km/h)로 걸음과 함께 움직여도 걸음이 없을 때와 같은 15초에 멈춘다.
        val speeds = List(10) { run } + List(15) { 0.35 }
        val results = feed(MotionDetector(), speeds) { 60.0 }

        val stop = results.indexOfFirst { it.transition is Transition.Stopped }
        assertEquals(15, stop)
        assertEquals(Transition.Stopped(11_000), results[stop].transition)
    }

    @Test
    fun `속도 중앙값이 1kmh 미만이면 걸음이 잡혀도 멈춤이다`() {
        // T186: 제자리에서 휴대폰을 흔들면 걸음만 잡히고 속도는 거의 없다. 걸음이 없을 때와 같은 15초에 멈춘다.
        val speeds = List(10) { run } + List(15) { still }
        val results = feed(MotionDetector(), speeds) { 120.0 }

        val stop = results.indexOfFirst { it.transition is Transition.Stopped }
        assertEquals(15, stop)
        assertEquals(Transition.Stopped(11_000), results[stop].transition)
        assertTrue(results.last().stopped)
    }

    @Test
    fun `4kmh로 2분 걸으면 멈춤이 0회다`() {
        val walk = 4.0 / 3.6
        val results = feed(MotionDetector(), List(120) { walk }) { 110.0 }

        assertEquals(0, results.count { it.transition is Transition.Stopped })
    }

    @Test
    fun `멈춘 시간은 멈춤마다 누적한다`() {
        val pattern = List(10) { run } + List(10) { still } + List(10) { run } + List(8) { still } + List(10) { run }
        val results = feed(MotionDetector(), pattern)

        assertEquals(2, results.count { it.transition is Transition.Stopped })
        // 첫 멈춤 11~20초(9초), 두 번째 31~38초(7초). 느림 판정은 중앙값 때문에 1초 늦고, 재개는 걸음이 다시 붙은 시각이다.
        assertEquals(9_000L + 7_000L, results.last().totalStoppedMs)
    }

    @Test
    fun `속도가 없는 초는 판정을 바꾸지 않는다`() {
        val detector = MotionDetector()
        feed(detector, List(10) { run })

        val gap = (10 until 30).map { detector.update(it * 1_000L, null, null) }

        assertTrue(gap.none { it.stopped })
    }

    // S15P31E104-602: 터널처럼 위치가 끊긴 앞뒤의 표본이 공백 전체를 멈춤·재개로 확정하지 않는다.
    @Test
    fun `공백 앞뒤의 느린 표본은 공백을 건너 멈춤으로 확정하지 않는다`() {
        val detector = MotionDetector()
        feed(detector, List(10) { run })
        detector.update(10_000, still, null)
        detector.update(11_000, still, null)
        assertEquals(11_000L, detector.pendingStopSinceMs)

        // 위치가 15초 끊긴다. 2초가 넘으면 확정 전 후보를 버린다.
        val gap = (12 until 27).map { detector.update(it * 1_000L, null, null) }
        assertTrue(gap.none { it.stopped })
        assertNull(detector.pendingStopSinceMs)

        // 끊긴 뒤 느린 표본은 처음부터 센다. 공백 전 시각으로 거슬러 멈추지 않고, 5초가 차야 멈춘다.
        val after = (27 until 33).map { detector.update(it * 1_000L, still, null) }
        assertEquals(4, after.indexOfFirst { it.transition != null })
        assertEquals(Transition.Stopped(27_000), after[4].transition)
    }

    @Test
    fun `공백 앞뒤의 빠른 표본은 공백을 건너 재개로 확정하지 않는다`() {
        val detector = MotionDetector()
        feed(detector, List(10) { run } + List(10) { still }) { 0.0 }
        assertTrue(detector.stopped)
        detector.update(20_000, run, null)
        detector.update(21_000, run, null)
        assertEquals(21_000L, detector.pendingResumeSinceMs)

        val gap = (22 until 40).map { detector.update(it * 1_000L, null, null) }
        assertTrue(gap.all { it.stopped })
        assertTrue(gap.none { it.transition != null })
        assertNull(detector.pendingResumeSinceMs)

        // 끊긴 뒤 첫 빠른 값인 40초부터 3초째인 42초에 재개한다. 재개 시각은 공백 앞 21초가 아니다.
        val after = (40 until 44).map { detector.update(it * 1_000L, run, null) }
        assertEquals(2, after.indexOfFirst { it.transition != null })
        assertEquals(Transition.Resumed(40_000), after[2].transition)
    }

    @Test
    fun `위치 정확도가 20m를 넘는 점의 속도는 멈춤 판정에 쓰지 않는다`() {
        val config = TrackingRuleConfig.DEFAULT
        val fix = { accuracy: Double -> LocationFix(0, 37.5, 127.0, null, accuracy, speedMps = 0.0) }

        assertEquals(0.0, config.motionSpeedMps(fix(config.maxAccuracyMeters)))
        assertNull(config.motionSpeedMps(fix(config.maxAccuracyMeters + 1)))
        assertNull(config.motionSpeedMps(fix(5.0).copy(speedAccuracyMps = config.maxSpeedAccuracyMps + 1)))
    }

    @Test
    fun `속도 없는 초가 한 번이면 끊긴 것으로 보지 않는다`() {
        val detector = MotionDetector()
        feed(detector, List(10) { run })
        detector.update(10_000, still, null)
        detector.update(11_000, still, null)
        detector.update(12_000, null, null)
        assertEquals(11_000L, detector.pendingStopSinceMs)
        detector.update(13_000, still, null)
        detector.update(14_000, still, null)
        val stop = detector.update(15_000, still, null)
        assertEquals(Transition.Stopped(11_000), stop.transition)
    }

    @Test
    fun `신호 대기 30초 재생에서 멈춤 1회와 재개 1회가 나온다`() {
        val track = TrackReplaySource.load(ReplayStream.SIGNAL_WAIT_30S)
        val detector = MotionDetector()
        val steps = track.steps.associateBy { it.elapsedRealtimeNanos }
        val results =
            track.fixes
                .map { fix ->
                    detector.update(fix.elapsedRealtimeNanos / 1_000_000, fix.speedMps, steps[fix.elapsedRealtimeNanos]?.totalSteps)
                }.toList()

        assertEquals(1, results.count { it.transition is Transition.Stopped })
        assertEquals(1, results.count { it.transition is Transition.Resumed })
        val stoppedMs = results.last().totalStoppedMs
        assertTrue(stoppedMs in 28_000L..31_000L, "멈춘 시간 $stoppedMs")
    }

    // ---------- 위치 멈춤(T234) ----------

    // 서 있는 동안 위치 흔들림(m). 정확도 8m 안에서 앞뒤로 1.5m까지 흔들린다.
    private val sway = listOf(0.0, 1.5, -1.0, 0.5, -1.5, 1.0)

    private fun at(
        second: Int,
        northMeters: Double,
        speed: Double,
    ) = LocationFix(
        elapsedRealtimeNanos = second * 1_000_000_000L,
        latitude = 37.5 + northMeters / 111_320.0,
        longitude = 127.0,
        altitudeMeters = null,
        accuracyMeters = 8.0,
        speedMps = speed,
    )

    /** [plan]은 초마다 (북쪽 위치 m, Doppler 속도). 걸음은 매초 2보씩 는다(흔들기·걷기 모두). */
    private fun feedPositions(
        detector: MotionDetector,
        plan: List<Pair<Double, Double>>,
    ): List<MotionDetector.Result> {
        var steps = 0.0
        return plan.mapIndexed { second, (north, speed) ->
            steps += 2.0
            detector.update(second * 1_000L, speed, steps, at(second, north, speed))
        }
    }

    // 10초 동안 2.5m/s로 달린 뒤 [seconds]초 동안 [standSpeed]로 흔든다. 위치는 25m 지점에서 [sway]만큼 흔들린다.
    private fun runThenShake(
        seconds: Int,
        standSpeed: Double,
    ): List<Pair<Double, Double>> = List(10) { it * run to run } + List(seconds) { 25.0 + sway[it % sway.size] to standSpeed }

    @Test
    fun `흔들어 속도가 2kmh여도 위치가 5m 안에 15초 머물면 멈춤이고 시작은 기준점을 잡은 시각이다`() {
        // 0.6m/s(2.16km/h)는 속도 기준(1.5km/h)으로는 움직이는 중이다.
        val results = feedPositions(MotionDetector(), runThenShake(30, 0.6))

        // 달리던 8초(20m) 점에서 잡은 기준점이 선 자리(25m)까지 5m 안이라 그대로 이어진다. 8초부터 15초가 차는 22초에 멈춘다.
        // 선 시각보다 최대 반경 ÷ 달리던 속도(여기서는 2초)만큼 이르게 시작할 수 있다.
        val stop = results.indexOfFirst { it.transition is Transition.Stopped }
        assertEquals(22, stop)
        assertEquals(Transition.Stopped(8_000), results[stop].transition)
        assertTrue(results.drop(stop).all { it.stopped })
    }

    @Test
    fun `제자리에 5초 넘게 머물면 멈춤 확정 전부터 흔들림으로 본다`() {
        val detector = MotionDetector()
        val plan = runThenShake(8, 0.6)
        var steps = 0.0
        val holding =
            plan.mapIndexed { second, (north, speed) ->
                steps += 2.0
                detector.update(second * 1_000L, speed, steps, at(second, north, speed))
                detector.holdingStill
            }

        // 8초에 기준점을 잡고 12초에 5초가 찬다.
        assertEquals(12, holding.indexOfFirst { it })
        assertEquals(8_000L, detector.pendingStopSinceMs)
    }

    @Test
    fun `2kmh로 실제로 걸으면 위치 멈춤이 아니다`() {
        val walk = 2.0 / 3.6
        val plan = List(120) { it * walk + sway[it % sway.size] to walk }
        val results = feedPositions(MotionDetector(), plan)

        assertTrue(results.none { it.stopped })
    }

    @Test
    fun `흔들어 속도가 3kmh를 넘어도 멈춘 자리를 벗어나지 않으면 재개하지 않는다`() {
        val detector = MotionDetector()
        val shake = runThenShake(40, 1.0)
        val results = feedPositions(detector, shake + List(10) { 25.0 + (it + 1) * run to run })

        assertEquals(1, results.count { it.transition is Transition.Stopped })
        // 흔드는 동안 3.6km/h가 이어져도 재개하지 않는다.
        assertTrue(results.subList(25, 50).all { it.stopped })
        // 달려서 멈춘 자리에서 5m를 넘게 벗어난 51초에 재개한다. 재개 시각은 멈춘 자리 가까이(2.5m)에 마지막으로 있던 49초다.
        // 흔드는 동안 채워진 걸음·속도 조건으로 재개 시각을 앞당기지 않는다.
        val resumed = results.indexOfFirst { it.transition is Transition.Resumed }
        assertEquals(51, resumed)
        assertEquals(Transition.Resumed(49_000), results[resumed].transition)
    }
}
