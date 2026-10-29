package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.IntervalVariant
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
    private val engine = ReportJudgementEngine(clock)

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

    // 일반 판정

    @Test
    fun `일반 달리기는 범위 안 시간 비율 70% 이상이면 통과다`() {
        val pass = evaluate(RunKind.MAINTENANCE, track(minutes(*DoubleArray(7) { IN }, SLOW, SLOW, SLOW)))
        val fail = evaluate(RunKind.MAINTENANCE, track(minutes(*DoubleArray(6) { IN }, FAST, SLOW, SLOW, SLOW)))

        assertEquals(0.7, pass.inRangeTimeRatio!!, 1e-12)
        assertEquals(true, pass.passed)
        assertEquals(0.6, fail.inRangeTimeRatio!!, 1e-12)
        assertEquals(false, fail.passed)
        assertEquals(60_000L, fail.fastOutMs)
        assertEquals(180_000L, fail.slowOutMs)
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
        val strict = ReportJudgementEngine(clock, ReportRules(passRatio = 0.9))
        val sample = ReportGoldenSamples.of(ReportGoldenSampleId.G01_IN_RANGE_88)

        val result = strict.evaluate(sample.start(), TrackingResult(sample.tracking), fatigue = null, elevation = null)

        assertEquals(false, result.passed)
    }

    @Test
    fun `일반 기록 도전은 실측 기록 조건 없이 비율로만 정한다`() {
        val result = evaluate(RunKind.CHALLENGE, track(minutes(*DoubleArray(10) { IN })))

        assertEquals(true, result.passed)
        assertNull(result.targetDistanceMeasurement)
    }

    // RECORD 기록 도전(FR-034·FR-035)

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

    // 인터벌

    private fun intervalSummary(
        fastAverageRatio: Double?,
        passed: Boolean?,
    ) = IntervalSummary(
        variant = IntervalVariant.DEFAULT,
        source = IntervalSource.PLACEMENT,
        stageTargetPace = ReportGoldenSamples.DEFAULT_TARGET_PACE,
        maxHeartRate = null,
        maxHeartRateEstimated = null,
        plannedWorkSegments = 6,
        finishedWorkSegments = 6,
        completed = true,
        fastAverageRatio = fastAverageRatio,
        recoveryAverageRatio = 0.9,
        judgeable = passed != null,
        passed = passed,
        adjustmentCount = 0,
        adjustments = emptyList(),
        finishSuggestedAt = null,
        ruleVersion = "interval-1.0.0",
    )

    @Test
    fun `인터벌 통과는 007 빠른 구간 평균 달성률 판정을 그대로 쓰고 전체 비율은 비운다`() {
        val base = track(minutes(*DoubleArray(10) { FAST })).copy(completed = true)

        val passed = evaluate(RunKind.INTERVAL, base.copy(intervalSummary = intervalSummary(0.82, true)))
        val failed = evaluate(RunKind.INTERVAL, base.copy(intervalSummary = intervalSummary(0.55, false)))
        val notJudged = evaluate(RunKind.INTERVAL, base.copy(intervalSummary = intervalSummary(null, null)))

        assertNull(passed.inRangeTimeRatio)
        assertEquals(true, passed.passed)
        assertEquals(JudgementSkippedReason.INTERVAL, passed.judgementSkippedReason)
        assertEquals(false, failed.passed)
        assertNull(notJudged.passed)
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
            ReportJudgementEngine(clock, improvementSelector = { input ->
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

        assertEquals("report-1.0.0", result.ruleVersion)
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
        assertEquals("report-1.0.0", report.ruleVersion)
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
