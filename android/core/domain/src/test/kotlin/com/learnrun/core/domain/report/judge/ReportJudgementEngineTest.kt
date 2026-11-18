package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.port.JudgementEngine
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.JudgementSkippedReason
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.calorie.MetCalorieEstimator
import com.learnrun.core.domain.report.coaching.ImprovementSelector
import com.learnrun.core.fixtures.report.ReportGoldenSampleId
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.core.fixtures.report.ReportGoldenSamples.FAST
import com.learnrun.core.fixtures.report.ReportGoldenSamples.IN
import com.learnrun.core.fixtures.report.ReportGoldenSamples.RUN_START
import com.learnrun.core.fixtures.report.ReportGoldenSamples.SLOW
import com.learnrun.core.fixtures.report.ReportStarts
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

// T022: 판정 엔진(FR-003·005·006·007·034·035, data-model 1절, result-values.md).
class ReportJudgementEngineTest {
    private val clock = ReportGoldenSamples.clock()

    // 판정 순서·기록 도전처럼 비율 계산 밖을 보는 테스트는 1분 창을 그대로 센다(RAW).
    // 2026-11-04 판정 창 규칙(FR-001·FR-003)은 아래 "판정 창 규칙" 테스트가 기본 규칙으로 본다.
    private val rawRules = ReportRules(judgementWindow = JudgementWindowRules.RAW)
    private val engine = ReportJudgementEngine(clock, rawRules)
    private val defaultEngine = ReportJudgementEngine(clock)

    private fun minutes(vararg paces: Double) = paces.map { Leg(60, it) }

    private fun track(
        legs: List<Leg>,
        baseAltitude: Double? = 100.0,
    ): Tracking = ReportTracks.tracking(ReportTracks.route(RUN_START, legs, baseAltitude))

    private fun evaluate(
        kind: RunKind,
        tracking: Tracking,
        axis: Axis = Axis.DISTANCE,
        elevation: ElevationProfile? = null,
        engine: ReportJudgementEngine = this.engine,
    ) = engine.evaluate(ReportStarts.start(kind, axis), TrackingResult(tracking), fatigue = null, elevation = elevation)

    // 판정 창 규칙(FR-001·FR-003, 2026-11-04). 7:30 목표(범위 7:15~7:45)로 30분 달린 표본.

    private val pace730 =
        com.learnrun.core.domain.model
            .PaceRange(fastSecPerKm = 435.0, slowSecPerKm = 465.0)

    // 30초마다 [paceAt](분 → 초/km)으로 30분 달린 기록.
    // 목표 30분을 채운 기록이다. 009 통과는 목표 양 완료를 전제로 한다(FR-003, report-1.3.0).
    private fun thirtyMinutes(paceAt: (Double) -> Double): Tracking =
        track(List(60) { i -> Leg(30, paceAt(i * 0.5 + 0.25)) }).copy(completed = true)

    private fun evaluate730(tracking: Tracking) =
        defaultEngine.evaluate(
            ReportStarts.start(RunKind.CHALLENGE, Axis.DISTANCE, targetPace = pace730),
            TrackingResult(tracking),
            fatigue = null,
            elevation = null,
        )

    @Test
    fun `완만하게 처진 러닝은 끝이 경계를 살짝 넘어도 통과다`() {
        // 7:18에서 7:46까지 천천히 느려졌다. 1분 창으로 세면 마지막 창이 경계 밖이다.
        val result = evaluate730(thirtyMinutes { m -> 438.0 + 28.0 * m / 30 })

        assertEquals(1.0, result.inRangeTimeRatio!!, 1e-9)
        assertEquals(true, result.passed)
        // 출발 구간 3분을 뺀 27분을 판정한다.
        assertEquals(27 * 60_000L, result.judgedMs)
    }

    @Test
    fun `후반에 크게 꺾인 러닝은 비율이 기준을 넘어도 깊이 가드로 실패다`() {
        // 20분까지 7:25, 이후 8:40까지 느려졌다. 평균 페이스와 범위 안 비율은 기준을 넘는다.
        val result = evaluate730(thirtyMinutes { m -> if (m < 20) 445.0 else 445.0 + (m - 20) * 7.5 })

        assertTrue(result.inRangeTimeRatio!! >= 0.70)
        assertEquals(false, result.passed)
        assertEquals(ImprovementKind.SLOW, result.improvement.kind)
    }

    @Test
    fun `목표보다 빠르게 끝까지 달리면 통과다`() {
        val result = evaluate730(thirtyMinutes { 400.0 })

        assertEquals(1.0, result.inRangeTimeRatio!!, 1e-9)
        assertEquals(true, result.passed)
    }

    @Test
    fun `처음부터 경계보다 10초 느리게 달리면 실패다`() {
        val result = evaluate730(thirtyMinutes { 475.0 })

        assertEquals(0.0, result.inRangeTimeRatio!!, 1e-9)
        assertEquals(false, result.passed)
    }

    @Test
    fun `늘리기는 30분 안 실측 거리를 목표 거리와 비교한다`() {
        val start =
            ReportStarts.start(RunKind.CHALLENGE, Axis.DURATION).copy(
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND,
            )
        val tracking = track(listOf(Leg(1920, 1_800_000.0 / 4700)), baseAltitude = null).copy(completed = true)

        fun result(target: Double) =
            engine.evaluate(
                start,
                TrackingResult(tracking),
                null,
                null,
                goal =
                    com.learnrun.core.domain.model
                        .Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = target),
            )
        assertEquals(true, result(4600.0).passed)
        assertEquals(false, result(4800.0).passed)
        assertEquals(4700.0, result(4600.0).fixedTimeDistanceMeasurement!!.distanceMeters, 0.01)
        assertEquals("report-1.3.0", result(4600.0).ruleVersion)
        assertNull(result(4600.0).targetDistanceMeasurement)
    }

    @Test
    fun `늘리기 고정 시간 거리는 보간 오차가 있어도 저장된 총 거리를 넘지 않는다`() {
        val start =
            ReportStarts.start(RunKind.CHALLENGE, Axis.DURATION).copy(
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND,
            )
        val route = track(listOf(Leg(1800, 1_800_000.0 / 4700)), baseAltitude = null)
        val measured =
            FixedTimeDistanceMeasurer()
                .measure(RUN_START, route.routePoints, route.pauses, route.segments, 1_800_000)!!
                .distanceMeters
        // 고정 시간이 이동 시간 전체이면 두 값은 같아야 하지만, 구간별 보간 합이 총 거리보다 아주 조금 클 수 있다.
        val tracking = route.copy(distanceMeters = measured - 1e-9, completed = true)
        val result =
            engine.evaluate(
                start,
                TrackingResult(tracking),
                null,
                null,
                goal =
                    com.learnrun.core.domain.model
                        .Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 4600.0),
            )
        assertEquals(tracking.distanceMeters, result.fixedTimeDistanceMeasurement!!.distanceMeters)
        assertEquals(true, result.passed)
    }

    @Test
    fun `늘리기는 고정 시간에 못 닿으면 완료 플래그가 있어도 실패다`() {
        val start =
            ReportStarts.start(RunKind.CHALLENGE, Axis.DURATION).copy(
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND,
            )
        val result =
            engine.evaluate(
                start,
                TrackingResult(track(listOf(Leg(1700, IN))).copy(completed = true)),
                null,
                null,
                goal =
                    com.learnrun.core.domain.model
                        .Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 4600.0),
            )
        assertEquals(false, result.passed)
        assertNull(result.fixedTimeDistanceMeasurement)
    }

    @Test
    fun `늘리기는 목표 시각 직후 자동 종료돼 마지막 GPS 점이 고정 시간 전이어도 실측 거리로 판정한다`() {
        // S15P31E104-547 실기기 기록 모양: 10분 목표, 마지막 점 599초, 종료 600.314초, 006 이동 시간 600,007ms.
        val start =
            ReportStarts.start(RunKind.CHALLENGE, Axis.DURATION).copy(
                journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND,
            )
        val route = track(listOf(Leg(599, IN)), baseAltitude = null)
        val autoFinished =
            route.copy(
                endedAt = RUN_START.plusMillis(600_314),
                elapsedMs = 600_314,
                movingMs = 600_007,
                completed = true,
            )

        fun result(
            tracking: Tracking,
            target: Double,
        ) = engine.evaluate(
            start,
            TrackingResult(tracking),
            null,
            null,
            goal =
                com.learnrun.core.domain.model
                    .Goal(Axis.DURATION, durationMs = 600_000, distanceMeters = target),
        )
        // 599초까지 6:30/km로 달린 거리는 약 1,536m다.
        val passed = result(autoFinished, 1500.0)
        assertEquals(true, passed.passed)
        assertEquals(599 * 1000.0 / IN, passed.fixedTimeDistanceMeasurement!!.distanceMeters, 0.01)
        assertEquals(RUN_START.plusSeconds(600), passed.fixedTimeDistanceMeasurement!!.reachedAt)
        assertEquals(false, result(autoFinished, 1550.0).passed)
        assertNotNull(result(autoFinished, 1550.0).fixedTimeDistanceMeasurement)

        // 006이 고정 시간을 못 채웠다고 본 기록은 종료 시각까지 세지 않는다. 001 검증(고정 시간 ≤ 이동 시간)에 걸리기 때문이다.
        val short = autoFinished.copy(movingMs = 599_900, completed = false)
        assertNull(result(short, 1500.0).fixedTimeDistanceMeasurement)
    }

    @Test
    fun `거리 고정 줄이기와 거리 측정도 목표 거리 기록을 만든다`() {
        for (kind in listOf(RunKind.MAINTENANCE, RunKind.CHALLENGE, RunKind.ASSESSMENT)) {
            val start =
                ReportStarts.start(kind, Axis.DISTANCE, targetDistanceMeters = 1000.0).copy(
                    journeyKind = if (kind == RunKind.ASSESSMENT) null else com.learnrun.core.domain.model.stage.JourneyKind.REDUCE,
                )
            val result =
                engine.evaluate(
                    start,
                    TrackingResult(track(listOf(Leg(600, 390.0))).copy(completed = true)),
                    null,
                    null,
                    kind = kind,
                    goal =
                        com.learnrun.core.domain.model
                            .Goal(Axis.DISTANCE, distanceMeters = 1000.0, targetTimeMs = 400_000),
                )
            assertNotNull(result.targetDistanceMeasurement)
            assertNull(result.fixedTimeDistanceMeasurement)
            assertEquals(if (kind == RunKind.ASSESSMENT) null else true, result.passed)
        }
    }

    @Test
    fun `거리 고정이 아닌 DISTANCE 축 기록에는 목표 거리 기록을 만들지 않는다`() {
        // 버티기 여정과 1.6.0 전 거리 축 기록은 같은 DISTANCE 축이어도 FR-034 대상이 아니다.
        for (journeyKind in listOf(com.learnrun.core.domain.model.stage.JourneyKind.HOLD, null)) {
            val start =
                ReportStarts.start(RunKind.MAINTENANCE, Axis.DISTANCE, targetDistanceMeters = 1000.0).copy(
                    journeyKind = journeyKind,
                )
            val result =
                engine.evaluate(
                    start,
                    TrackingResult(track(listOf(Leg(600, 390.0))).copy(completed = true)),
                    null,
                    null,
                    kind = RunKind.MAINTENANCE,
                    goal =
                        com.learnrun.core.domain.model
                            .Goal(Axis.DISTANCE, distanceMeters = 1000.0),
                )
            assertNull(result.targetDistanceMeasurement, "journeyKind=$journeyKind")
        }
    }

    @Test
    fun `줄이기는 기록 유지와 도전 모두 challengeGoal 대신 해당 러닝 목표 기록을 쓴다`() {
        for (axis in listOf(Axis.DISTANCE, Axis.RECORD)) {
            for (kind in listOf(RunKind.MAINTENANCE, RunKind.CHALLENGE)) {
                val start =
                    ReportStarts.start(kind, axis, targetDistanceMeters = 1000.0).copy(
                        journeyKind = if (axis == Axis.RECORD) null else com.learnrun.core.domain.model.stage.JourneyKind.REDUCE,
                        challengeGoal =
                            com.learnrun.core.domain.model
                                .Goal(axis, distanceMeters = 1000.0, targetTimeMs = 100_000),
                    )
                val tracking = track(listOf(Leg(600, 390.0))).copy(completed = true)

                fun result(limit: Long) =
                    engine.evaluate(
                        start,
                        TrackingResult(tracking),
                        null,
                        null,
                        kind = kind,
                        goal =
                            com.learnrun.core.domain.model
                                .Goal(axis, distanceMeters = 1000.0, targetTimeMs = limit),
                    )
                assertEquals(true, result(400_000).passed)
                assertEquals(false, result(380_000).passed)
            }
        }
    }

    @Test
    fun `늘리기는 합계 30분이어도 최대 연속 15분이면 실패다`() {
        val route = ReportTracks.route(RUN_START, listOf(Leg(900, IN), Leg(180, null), Leg(900, IN)), null)
        val pauses =
            listOf(
                com.learnrun.core.domain.model.run.Pause(
                    RUN_START.plusSeconds(900),
                    RUN_START.plusSeconds(1080),
                    com.learnrun.core.domain.model.run.PauseKind.MANUAL,
                ),
            )
        val tracking =
            ReportTracks
                .tracking(
                    route,
                    pauses = pauses,
                ).copy(completed = false, durationGoalAchieved = true, maxContinuousMovingMs = 900_000)
        val start =
            ReportStarts
                .start(
                    RunKind.CHALLENGE,
                    Axis.DURATION,
                ).copy(journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.EXTEND)
        val result =
            engine.evaluate(
                start,
                TrackingResult(tracking),
                null,
                null,
                goal =
                    com.learnrun.core.domain.model
                        .Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 4600.0),
            )
        assertNotNull(result.fixedTimeDistanceMeasurement)
        assertEquals(false, result.passed)
        assertEquals(true, result.durationGoalAchieved)
    }

    // 일반 판정

    @Test
    fun `일반 달리기는 범위 안 시간 비율 70% 이상이면 통과다`() {
        val pass = evaluate(RunKind.MAINTENANCE, track(minutes(*DoubleArray(7) { IN }, SLOW, SLOW, SLOW)).copy(completed = true))
        val fail = evaluate(RunKind.MAINTENANCE, track(minutes(*DoubleArray(6) { IN }, SLOW, SLOW, SLOW, SLOW)).copy(completed = true))
        // 빠른 창은 범위 안으로 센다(FR-001, 2026-11-04). 고칠 점용 빠른 시간은 따로 남긴다.
        val fast = evaluate(RunKind.MAINTENANCE, track(minutes(*DoubleArray(6) { IN }, FAST, SLOW, SLOW, SLOW)).copy(completed = true))

        assertEquals(0.7, pass.inRangeTimeRatio!!, 1e-12)
        assertEquals(true, pass.passed)
        assertEquals(0.6, fail.inRangeTimeRatio!!, 1e-12)
        assertEquals(false, fail.passed)
        assertEquals(240_000L, fail.slowOutMs)
        assertEquals(0.7, fast.inRangeTimeRatio!!, 1e-12)
        assertEquals(true, fast.passed)
        assertEquals(60_000L, fast.fastOutMs)
        assertEquals(180_000L, fast.slowOutMs)
        assertNull(pass.judgementSkippedReason)
    }

    @Test
    fun `목표를 채운 뒤 계속 달린 기록은 goalCompletedAt까지만 판정한다`() {
        // 7분 범위 안에서 목표를 채우고 5분 더 느리게 달렸다. 전체로 보면 7/12라 미통과지만 목표까지는 모두 범위 안이다.
        val whole = track(minutes(*DoubleArray(7) { IN }, *DoubleArray(5) { SLOW }))
        val goalAt = RUN_START.plusSeconds(7 * 60)

        val judged = evaluate(RunKind.MAINTENANCE, whole.copy(completed = true, goalCompletedAt = goalAt))
        val unlimited = evaluate(RunKind.MAINTENANCE, whole)

        assertEquals(1.0, judged.inRangeTimeRatio!!, 1e-12)
        assertEquals(420_000L, judged.judgedMs)
        assertEquals(true, judged.passed)
        assertEquals(7.0 / 12, unlimited.inRangeTimeRatio!!, 1e-12)
        assertEquals(false, unlimited.passed)
    }

    @Test
    fun `통과 기준은 규칙 값으로 바꿀 수 있다`() {
        val strict = ReportJudgementEngine(clock, rawRules.copy(passRatio = 0.9))
        val sample = ReportGoldenSamples.of(ReportGoldenSampleId.G01_IN_RANGE_88)

        val result = strict.evaluate(sample.start(), TrackingResult(sample.tracking), fatigue = null, elevation = null)

        assertEquals(false, result.passed)
    }

    @Test
    fun `일반 기록 도전은 실측 기록 조건 없이 비율로만 정한다`() {
        val result = evaluate(RunKind.CHALLENGE, track(minutes(*DoubleArray(10) { IN })).copy(completed = true))

        assertEquals(true, result.passed)
        assertNull(result.targetDistanceMeasurement)
    }

    // T111: 기록 유지와 기록 도전은 같은 기준이다. 목표 양을 못 채우면 페이스가 좋아도 실패다(FR-003, 2026-11-05).
    @Test
    fun `목표 양을 채우지 못하면 페이스가 좋아도 기록 유지와 기록 도전 모두 실패다`() {
        val stopped = track(minutes(*DoubleArray(10) { IN })).copy(completed = false)
        val done = stopped.copy(completed = true)

        listOf(RunKind.MAINTENANCE, RunKind.CHALLENGE).forEach { kind ->
            assertEquals(1.0, evaluate(kind, stopped).inRangeTimeRatio!!, 1e-9)
            assertEquals(false, evaluate(kind, stopped).passed, kind.name)
            assertEquals(true, evaluate(kind, done).passed, kind.name)
        }
    }

    // RECORD 기록 도전(FR-034·FR-035)

    // T111: 기록 줄이기 축의 기록 유지도 그 러닝의 목표 기록을 본다(FR-035, 2026-11-05).
    @Test
    fun `RECORD 기록 유지도 실측 기록이 그 러닝의 목표 기록 이하여야 통과다`() {
        val fail = ReportGoldenSamples.of(ReportGoldenSampleId.G06_RECORD_FAIL)
        val pass = ReportGoldenSamples.of(ReportGoldenSampleId.G07_RECORD_PASS)
        val goal = fail.start().challengeGoal
        val start = ReportStarts.start(RunKind.MAINTENANCE, Axis.RECORD)

        val failed = engine.evaluate(start, TrackingResult(fail.tracking), null, null, kind = RunKind.MAINTENANCE, goal = goal)
        val passed = engine.evaluate(start, TrackingResult(pass.tracking), null, null, kind = RunKind.MAINTENANCE, goal = goal)

        assertTrue(failed.inRangeTimeRatio!! >= 0.70)
        assertEquals(false, failed.passed)
        assertEquals(true, passed.passed)
    }

    @Test
    fun `RECORD 기록 도전은 실측 기록이 목표 기록 이하여야 통과다`() {
        val fail = ReportGoldenSamples.of(ReportGoldenSampleId.G06_RECORD_FAIL)
        val pass = ReportGoldenSamples.of(ReportGoldenSampleId.G07_RECORD_PASS)

        val failed = engine.evaluate(fail.start(), TrackingResult(fail.tracking), null, null)
        val passed = engine.evaluate(pass.start(), TrackingResult(pass.tracking), null, null)

        assertTrue(failed.inRangeTimeRatio!! >= 0.70)
        assertEquals(false, failed.passed)
        assertEquals(1_880_000L, failed.targetDistanceMeasurement!!.movingMs)
        assertEquals(true, passed.passed)
        assertEquals(1_850_000L, passed.targetDistanceMeasurement!!.movingMs)
        assertEquals(ReportStarts.RUN_ID, passed.targetDistanceMeasurement!!.runId)
        assertEquals(5_000.0, passed.targetDistanceMeasurement!!.targetDistanceMeters)
        assertEquals(clock.now(), passed.targetDistanceMeasurement!!.calculatedAt)
        assertEquals(ReportRules.VERSION, passed.targetDistanceMeasurement!!.ruleVersion)
    }

    @Test
    fun `RECORD 기록 도전에서 목표 거리를 못 채우면 실측 기록이 없고 미통과다`() {
        // 390초/km로 20분 = 3,077m.
        val result = evaluate(RunKind.CHALLENGE, track(minutes(*DoubleArray(20) { IN })), axis = Axis.RECORD)

        assertEquals(1.0, result.inRangeTimeRatio)
        assertNull(result.targetDistanceMeasurement)
        assertEquals(false, result.passed)
    }

    @Test
    fun `저장된 거리가 목표에 못 미치면 경로 재생이 목표에 닿아도 실측 기록을 만들지 않는다`() {
        // 경로 재생으로는 5km를 1,850초에 채우지만 006이 저장한 거리는 4,999m다.
        val sample = ReportGoldenSamples.of(ReportGoldenSampleId.G07_RECORD_PASS)
        val stored = sample.tracking.copy(distanceMeters = 4_999.0)

        val result = engine.evaluate(sample.start(), TrackingResult(stored), null, null)

        assertNull(result.targetDistanceMeasurement)
        assertEquals(false, result.passed)
        assertEquals(0.75, result.inRangeTimeRatio!!, 1e-12)
    }

    @Test
    fun `RECORD 축 기록 유지 달리기도 실측 기록을 계산하지만 통과는 비율로만 정한다`() {
        val sample = ReportGoldenSamples.of(ReportGoldenSampleId.G06_RECORD_FAIL)

        val result = engine.evaluate(ReportStarts.start(RunKind.MAINTENANCE, Axis.RECORD), TrackingResult(sample.tracking), null, null)

        assertEquals(1_880_000L, result.targetDistanceMeasurement!!.movingMs)
        assertEquals(true, result.passed)
    }

    // 측정(FR-005)

    @Test
    fun `측정은 비율과 통과를 비우고 RECORD 축이면 실측 기록은 계산한다`() {
        val sample = ReportGoldenSamples.of(ReportGoldenSampleId.G06_RECORD_FAIL)

        val result = engine.evaluate(ReportStarts.start(RunKind.ASSESSMENT, Axis.RECORD), TrackingResult(sample.tracking), null, null)

        assertNull(result.inRangeTimeRatio)
        assertNull(result.passed)
        assertEquals(JudgementSkippedReason.NO_TARGET_PACE, result.judgementSkippedReason)
        assertNull(result.inRangeMs)
        assertNull(result.judgedMs)
        assertEquals(1_880_000L, result.targetDistanceMeasurement!!.movingMs)
    }

    @Test
    fun `목표 페이스가 없는 스테이지 달리기도 비율과 통과를 비운다`() {
        val start = ReportStarts.start(RunKind.MAINTENANCE, targetPace = null)

        val result = engine.evaluate(start, TrackingResult(track(minutes(IN, IN, IN, IN))), null, null)

        assertNull(result.inRangeTimeRatio)
        assertNull(result.passed)
        assertEquals(JudgementSkippedReason.NO_TARGET_PACE, result.judgementSkippedReason)
    }

    // 짧은 기록(FR-006)

    @Test
    fun `500m 미만이고 004 목표를 채우지 않았으면 판정하지 않는다`() {
        // 390초/km로 3분 = 461.5m.
        val result = evaluate(RunKind.MAINTENANCE, track(minutes(IN, IN, IN)))

        assertNull(result.inRangeTimeRatio)
        assertNull(result.passed)
        assertEquals(JudgementSkippedReason.TOO_SHORT, result.judgementSkippedReason)
    }

    @Test
    fun `이동 3분 미만이면 거리가 500m를 넘어도 짧은 기록이다`() {
        // 300초/km는 범위보다 빠르지만 판정하지 않으므로 상관없다. 2분 50초에 566.7m.
        val result = evaluate(RunKind.MAINTENANCE, track(listOf(Leg(170, 300.0))))

        assertEquals(JudgementSkippedReason.TOO_SHORT, result.judgementSkippedReason)
        assertNull(result.passed)
    }

    @Test
    fun `004 목표를 채운 짧은 기록은 정상 판정한다`() {
        val sample = ReportGoldenSamples.of(ReportGoldenSampleId.G10_SHORT_400M)
        val notCompleted = sample.tracking.copy(completed = false)

        val completed = engine.evaluate(sample.start(), TrackingResult(sample.tracking), null, null)
        val held = engine.evaluate(sample.start(), TrackingResult(notCompleted), null, null)

        assertNull(completed.judgementSkippedReason)
        assertEquals(true, completed.passed)
        assertEquals(JudgementSkippedReason.TOO_SHORT, held.judgementSkippedReason)
        assertNull(held.passed)
    }

    @Test
    fun `판정 창 시간이 0이면 비율과 통과를 비운다`() {
        // 004 목표는 채웠다고 두고(짧은 기록 예외) 5분 동안 제자리에 있었다.
        val tracking = track(listOf(Leg(300, null))).copy(completed = true)

        val result = evaluate(RunKind.MAINTENANCE, tracking)

        assertNull(result.inRangeTimeRatio)
        assertNull(result.passed)
        assertEquals(JudgementSkippedReason.NO_VALID_TIME, result.judgementSkippedReason)
        assertEquals(0L, result.judgedMs)
    }

    // 복사·부가 값

    @Test
    fun `DURATION 축 목표 달성 여부는 006 값을 복사하고 통과와 섞지 않는다`() {
        val tracking = track(minutes(*DoubleArray(10) { SLOW })).copy(durationGoalAchieved = true)

        val result = evaluate(RunKind.MAINTENANCE, tracking, axis = Axis.DURATION)

        assertEquals(true, result.durationGoalAchieved)
        assertEquals(false, result.passed)
    }

    @Test
    fun `칼로리는 시작 당시 체중과 평균 이동 페이스로 계산한다`() {
        val tracking = track(minutes(*DoubleArray(10) { IN }))
        val start = ReportStarts.start(RunKind.MAINTENANCE, weightKg = 65.0, weightSource = WeightSource.DEFAULT)

        val result = engine.evaluate(start, TrackingResult(tracking), null, null)

        val calories = result.calories!!
        assertEquals(65.0, calories.weightKg)
        assertEquals(WeightSource.DEFAULT, calories.weightSource)
        assertEquals(600_000L, calories.movingMs)
        assertEquals(390.0, calories.paceSecPerKm!!, 1e-6)
        assertEquals(MetCalorieEstimator.MET_VERSION, calories.metVersion)
        assertEquals(ReportStarts.RUN_ID, calories.runId)
    }

    @Test
    fun `DEM 고도가 있으면 gapSource는 DEM이고 고도 프로필을 담는다`() {
        val tracking = track(minutes(*DoubleArray(20) { IN }))
        val profile =
            ElevationProfile(
                dataset = "copernicus-glo30",
                points = (0..310).map { ElevationPoint(it * 10.0, 50.0) },
                fetchedAt = clock.now(),
            )

        val result = evaluate(RunKind.MAINTENANCE, tracking, elevation = profile)

        assertEquals(GapSource.DEM, result.gapSource)
        assertEquals(profile, result.elevationProfile)
        // 평지라 GAP 페이스가 원 페이스와 같다.
        assertEquals(1.0, result.inRangeTimeRatio)
    }

    @Test
    fun `고칠 점은 해당 없으면 report_fix_none 하나를 넣고 다른 선택기로 바꿀 수 있다`() {
        val tracking = track(minutes(*DoubleArray(10) { IN }))
        val custom =
            ReportJudgementEngine(clock, rawRules, improvementSelector = { input ->
                Improvement(ImprovementKind.SLOW, "report.fix.slow", mapOf("slowOutRatio" to input.inRange!!.slowOutMs.toDouble()))
            })

        val default = evaluate(RunKind.MAINTENANCE, tracking)
        val replaced = evaluate(RunKind.MAINTENANCE, tracking, engine = custom)

        assertEquals(Improvement(ImprovementKind.NONE, ImprovementSelector.NONE_PHRASE_KEY, emptyMap()), default.improvement)
        assertEquals(ImprovementKind.SLOW, replaced.improvement.kind)
    }

    @Test
    fun `결과에는 규칙 버전과 판정 시각과 첫 추천을 남긴다`() {
        val result = evaluate(RunKind.MAINTENANCE, track(minutes(*DoubleArray(10) { IN })))

        assertEquals("report-1.3.0", result.ruleVersion)
        assertEquals(clock.now(), result.finalizedAt)
        assertEquals(ReportStarts.RUN_ID, result.runId)
        assertEquals(Recommendation(RecommendationKind.MAINTENANCE, "NOT_CHALLENGE", null, null), result.recommendation)
    }

    @Test
    fun `같은 입력이면 같은 결과다`() {
        val sample = ReportGoldenSamples.of(ReportGoldenSampleId.G08_PAUSES)

        val first = engine.evaluate(sample.start(), TrackingResult(sample.tracking), null, null)
        val second =
            ReportJudgementEngine(
                ReportGoldenSamples.clock(),
                rawRules,
            ).evaluate(sample.start(), TrackingResult(sample.tracking), null, null)

        assertEquals(first, second)
    }

    // 001 port

    @Test
    fun `001 JudgementEngine port로 부르면 001 report 영역을 돌려준다`() {
        val port: JudgementEngine = engine
        val sample = ReportGoldenSamples.of(ReportGoldenSampleId.G03_UNEVEN_SPLITS)

        val report = port.evaluate(sample.start(), TrackingResult(sample.tracking), ReportRules.VERSION).report

        assertEquals(0.96, report.inRangeTimeRatio!!, 1e-12)
        assertEquals(true, report.passed)
        assertEquals(0.0817, report.splitPaceCv!!, 1e-4)
        @Suppress("DEPRECATION")
        assertNull(report.splitPaceVariationSecPerKm)
        assertEquals(GapSource.DEVICE, report.gapSource)
        assertNotNull(report.improvement)
        assertEquals("report-1.3.0", report.ruleVersion)
        assertTrue(report.validate() is com.learnrun.core.domain.common.DomainResult.Success)
    }

    @Test
    fun `port에 다른 규칙 버전을 주면 계산하지 않는다`() {
        val sample = ReportGoldenSamples.of(ReportGoldenSampleId.G01_IN_RANGE_88)

        assertThrows<IllegalArgumentException> {
            engine.evaluate(sample.start(), TrackingResult(sample.tracking), "report-0.9.0")
        }
        assertFalse(ReportRules.VERSION == "report-0.9.0")
    }
}
