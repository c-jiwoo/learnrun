package com.learnrun.feature.report

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.FixedTimeDistanceMeasurement
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.ReportRecordMapper
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.core.fixtures.report.ReportStarts
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.core.fixtures.report.ReportTracks.Leg
import com.learnrun.feature.report.ResultFixtures.STARTED_AT
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T146: 판정 카드는 목표 거리·목표 시간·후반 페이스 줄을 보이고, 통과하지 못하면 처음 걸린 조건 하나를 실패 이유로 표시한다(2026-11-16).
// 실패 이유 순서는 완주 → 목표 페이스 유지 → 후반 페이스 → 목표 기준이다.
class StageGoalRowsTest {
    private fun ready(record: RunRecord): ResultUiState.Ready = ResultFixtures.ready(record = record) as ResultUiState.Ready

    private fun header(record: RunRecord): ResultHeader = ready(record).header

    private fun ResultHeader.kinds(): List<JudgeCheckKind> = checks.map { it.kind }

    private fun ResultHeader.check(kind: JudgeCheckKind): JudgeCheck = checks.first { it.kind == kind }

    private fun ResultHeader.failReasons(): List<JudgeCheckKind> = checks.filter { it.failReason }.map { it.kind }

    /** 줄이기 3km · 23:00 이내. [movingMs]가 있으면 3km에 닿은 이동 시간을 잰 기록이다. */
    private fun reduce(
        movingMs: Long? = 1_350_000,
        completed: Boolean = true,
        ratio: Double = 0.9,
        passed: Boolean? = true,
        reported: Boolean = true,
    ): RunRecord {
        val base =
            ResultFixtures.record(
                axis = Axis.RECORD,
                tracking = ResultFixtures.tracking(distanceMeters = if (completed) 3_000.0 else 2_400.0, completed = completed),
            )
        val measurement = movingMs?.let { TargetDistanceMeasurement(base.id, 3_000.0, it, STARTED_AT, STARTED_AT, "report-1.3.0") }
        return base.copy(
            start = base.start.copy(journeyKind = JourneyKind.REDUCE, targetDistanceMeters = 3_000.0),
            goalSnapshot = base.goalSnapshot.copy(goal = Goal(Axis.RECORD, distanceMeters = 3_000.0, targetTimeMs = 1_380_000)),
            report = if (reported) ResultFixtures.report(ratio = ratio, passed = passed, measurement = measurement) else null,
        )
    }

    /** 늘리기 30분 · 4km 이상. [meters]가 있으면 30분 안에 달린 거리를 잰 기록이다. */
    private fun extend(
        meters: Double? = 4_100.0,
        completed: Boolean = true,
        ratio: Double = 0.9,
        passed: Boolean? = true,
        reported: Boolean = true,
    ): RunRecord {
        val base =
            ResultFixtures.record(
                axis = Axis.DURATION,
                tracking =
                    ResultFixtures.tracking(
                        distanceMeters = meters ?: 3_000.0,
                        movingMs = if (completed) 1_800_000 else 1_450_000,
                        completed = completed,
                    ),
            )
        val measurement = meters?.let { FixedTimeDistanceMeasurement(base.id, 1_800_000, it, STARTED_AT, STARTED_AT, "report-1.3.0") }
        return base.copy(
            start = base.start.copy(journeyKind = JourneyKind.EXTEND),
            goalSnapshot = base.goalSnapshot.copy(goal = Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 4_000.0)),
            report =
                if (reported) {
                    ResultFixtures.report(ratio = ratio, passed = passed).copy(fixedTimeDistanceMeasurement = measurement)
                } else {
                    null
                },
        )
    }

    @Test
    fun `줄이기는 목표 거리 완주와 목표 시간 이내를 거리·시간 순서로 보인다`() {
        val header = header(reduce())

        assertEquals(Verdict.PASSED, header.verdict)
        assertEquals(listOf(JudgeCheckKind.GOAL_DISTANCE, JudgeCheckKind.GOAL_TIME), header.kinds())
        assertEquals(JudgeCheckValue.Completed(distanceMeters = 3_000.0), header.check(JudgeCheckKind.GOAL_DISTANCE).value)
        val time = header.check(JudgeCheckKind.GOAL_TIME).value as JudgeCheckValue.TimeWithin
        assertEquals(1_350_000L, time.movingMs)
        assertEquals(1_380_000L, time.targetMs)
        assertTrue(time.good)
        assertEquals(0L, time.overSeconds)
        assertTrue(header.failReasons().isEmpty())
        assertFalse(header.ratioFailReason)
    }

    @Test
    fun `줄이기는 목표 기록보다 늦으면 목표 시간이 실패 이유이고 늦은 초를 보인다`() {
        val state = ready(reduce(movingMs = 1_420_000, passed = false))
        val time = state.header.check(JudgeCheckKind.GOAL_TIME)

        assertEquals(Verdict.FAILED, state.header.verdict)
        assertEquals(40L, (time.value as JudgeCheckValue.TimeWithin).overSeconds)
        assertEquals(false, time.good)
        assertEquals(listOf(JudgeCheckKind.GOAL_TIME), state.header.failReasons())
        assertFalse(state.header.ratioFailReason)
    }

    @Test
    fun `줄이기를 끝까지 못 달리면 목표 거리가 실패 이유이고 목표 시간은 잴 수 없다`() {
        // 비율도 기준 미만이지만 완주가 먼저다.
        val header = header(reduce(movingMs = null, completed = false, ratio = 0.5, passed = false))

        assertEquals(JudgeCheckValue.DistanceShort(2_400.0, 3_000.0), header.check(JudgeCheckKind.GOAL_DISTANCE).value)
        assertEquals(JudgeCheckValue.Unmeasured(fixedMeters = 3_000.0), header.check(JudgeCheckKind.GOAL_TIME).value)
        assertEquals(listOf(JudgeCheckKind.GOAL_DISTANCE), header.failReasons())
        assertFalse(header.ratioFailReason)
    }

    @Test
    fun `늘리기는 30분 완주와 4km 이상을 거리·시간 순서로 보인다`() {
        val header = header(extend())

        assertEquals(listOf(JudgeCheckKind.GOAL_DISTANCE, JudgeCheckKind.GOAL_TIME), header.kinds())
        assertEquals(JudgeCheckValue.DistanceAtLeast(4_100.0, 4_000.0), header.check(JudgeCheckKind.GOAL_DISTANCE).value)
        assertEquals(JudgeCheckValue.Completed(durationMs = 1_800_000), header.check(JudgeCheckKind.GOAL_TIME).value)
        assertTrue(header.checks.all { it.good == true })
    }

    @Test
    fun `늘리기 목표 거리는 여유 없이 실제 거리가 목표 이상이어야 한다`() {
        assertEquals(true, header(extend(meters = 4_000.0)).check(JudgeCheckKind.GOAL_DISTANCE).good)

        val short = header(extend(meters = 3_990.0, passed = false))
        val distance = short.check(JudgeCheckKind.GOAL_DISTANCE)
        assertEquals(false, distance.good)
        assertEquals(10, (distance.value as JudgeCheckValue.DistanceAtLeast).lackMeters)
        assertEquals(listOf(JudgeCheckKind.GOAL_DISTANCE), short.failReasons())
    }

    @Test
    fun `늘리기를 30분 못 채우면 목표 시간이 실패 이유이고 목표 거리는 잴 수 없다`() {
        val header = header(extend(meters = null, completed = false, passed = false))

        assertEquals(JudgeCheckValue.DurationShort(1_450_000, 1_800_000), header.check(JudgeCheckKind.GOAL_TIME).value)
        assertEquals(JudgeCheckValue.Unmeasured(fixedDurationMs = 1_800_000), header.check(JudgeCheckKind.GOAL_DISTANCE).value)
        assertEquals(listOf(JudgeCheckKind.GOAL_TIME), header.failReasons())
    }

    @Test
    fun `목표 페이스 유지가 기준 미만이면 목표 기준보다 먼저 실패 이유다`() {
        val reduce = header(reduce(movingMs = 1_420_000, ratio = 0.6, passed = false))
        val extend = header(extend(meters = 3_900.0, ratio = 0.6, passed = false))

        assertTrue(reduce.ratioFailReason)
        assertTrue(reduce.failReasons().isEmpty())
        assertTrue(extend.ratioFailReason)
        assertTrue(extend.failReasons().isEmpty())
    }

    @Test
    fun `종료 처리 전이면 기준 줄은 계산 중이고 통과를 매기지 않는다`() {
        val reduce = header(reduce(reported = false))
        val extend = header(extend(reported = false))

        assertEquals(Verdict.PENDING, reduce.verdict)
        assertEquals(JudgeCheckValue.Calculating, reduce.check(JudgeCheckKind.GOAL_TIME).value)
        assertNull(reduce.check(JudgeCheckKind.GOAL_TIME).good)
        assertEquals(Verdict.PENDING, extend.verdict)
        assertEquals(JudgeCheckValue.Calculating, extend.check(JudgeCheckKind.GOAL_DISTANCE).value)
        assertTrue(reduce.failReasons().isEmpty() && extend.failReasons().isEmpty())
    }

    @Test
    fun `거리 축 기록 유지는 목표 거리 줄 하나만 두고 못 채우면 실패 이유다`() {
        val done = header(ResultFixtures.record(axis = Axis.DISTANCE, tracking = ResultFixtures.tracking(completed = true)))
        val stopped =
            header(
                ResultFixtures.record(
                    axis = Axis.DISTANCE,
                    tracking = ResultFixtures.tracking(distanceMeters = 3_200.0, completed = false),
                    report = ResultFixtures.report(ratio = 0.9, passed = false),
                ),
            )

        assertEquals(listOf(JudgeCheckKind.GOAL_DISTANCE), done.kinds())
        assertEquals(JudgeCheckValue.Completed(distanceMeters = 5_000.0), done.check(JudgeCheckKind.GOAL_DISTANCE).value)
        assertEquals(Verdict.FAILED, stopped.verdict)
        assertEquals(listOf(JudgeCheckKind.GOAL_DISTANCE), stopped.failReasons())
    }

    @Test
    fun `짧은 기록과 측정은 판정 줄이 없다`() {
        val short =
            ResultFixtures.record(
                tracking = ResultFixtures.tracking(distanceMeters = 300.0, movingMs = 120_000, completed = false),
                report = ResultFixtures.report(ratio = null, cv = null, passed = null),
            )

        assertTrue(header(short).checks.isEmpty())
        assertTrue(ResultFixtures.ready(record = ResultFixtures.record(kind = RunKind.ASSESSMENT)) is ResultUiState.Assessment)
    }

    // 7:30 목표(범위 7:15~7:45)로 30분 달린 기록을 실제 판정 엔진으로 판정한다. 20분부터 크게 느려진다.
    private val pace730 = PaceRange(fastSecPerKm = 435.0, slowSecPerKm = 465.0)

    private fun judged(paceAt: (Double) -> Double): RunRecord {
        val route = ReportTracks.route(STARTED_AT, List(60) { i -> Leg(30, paceAt(i * 0.5 + 0.25)) })
        val tracking = ReportTracks.tracking(route).copy(completed = true)
        val start = ReportStarts.start(RunKind.MAINTENANCE, targetPace = pace730)
        val result =
            ReportJudgementEngine(ReportGoldenSamples.clock())
                .evaluate(start, TrackingResult(tracking), fatigue = null, elevation = null, kind = RunKind.MAINTENANCE)
        return ResultFixtures.record(tracking = tracking, report = ReportRecordMapper.toReport(result)).copy(start = start)
    }

    private val collapsed = { m: Double -> if (m < 20) 445.0 else 445.0 + (m - 20) * 7.5 }

    @Test
    fun `후반에 크게 느려지면 후반 페이스 줄이 실패 이유이고 페이스 흐름도 그렇게 말한다`() {
        val state = ready(judged(collapsed))
        val late = state.header.check(JudgeCheckKind.LATE_PACE)
        val value = late.value as JudgeCheckValue.LatePace

        assertEquals(Verdict.FAILED, state.header.verdict)
        assertEquals(JudgeCheckKind.LATE_PACE, state.header.kinds().last())
        assertNotNull(value.slowedAtMinute)
        assertEquals(495.0, value.limitSecPerKm)
        assertFalse(state.header.ratioFailReason)
        assertEquals(listOf(JudgeCheckKind.LATE_PACE), state.header.failReasons())
        assertEquals(PaceFlowLine(PaceFlowLine.Kind.LATE_SLOWED), state.paceFlowLine)
    }

    @Test
    fun `후반 페이스는 목표 기준보다 먼저 실패 이유다`() {
        val run = judged(collapsed)
        val measurement = TargetDistanceMeasurement(run.id, 3_000.0, 1_500_000, STARTED_AT, STARTED_AT, "report-1.3.0")
        val reduce =
            run.copy(
                start = run.start.copy(journeyKind = JourneyKind.REDUCE),
                goalSnapshot = run.goalSnapshot.copy(goal = Goal(Axis.RECORD, distanceMeters = 3_000.0, targetTimeMs = 1_380_000)),
                report = run.report!!.copy(targetDistanceMeasurement = measurement),
            )
        val header = header(reduce)

        assertEquals(false, header.check(JudgeCheckKind.GOAL_TIME).good)
        assertEquals(listOf(JudgeCheckKind.LATE_PACE), header.failReasons())
    }

    @Test
    fun `고르게 달리면 후반 페이스 줄은 지킨 것으로 보이고 페이스 흐름은 유지 비율을 말한다`() {
        val state = ready(judged { 447.0 })
        val late = state.header.check(JudgeCheckKind.LATE_PACE)

        assertEquals(Verdict.PASSED, state.header.verdict)
        assertNull((late.value as JudgeCheckValue.LatePace).slowedAtMinute)
        assertEquals(true, late.good)
        assertEquals(PaceFlowLine(PaceFlowLine.Kind.KEPT, state.header.ratioPercent), state.paceFlowLine)
    }

    @Test
    fun `판정 창 규칙 전 기록은 후반 페이스 줄이 없다`() {
        val run = judged(collapsed)
        val old = run.copy(report = run.report!!.copy(ruleVersion = "report-1.0.0"))

        assertTrue(header(old).checks.none { it.kind == JudgeCheckKind.LATE_PACE })
    }

    @Test
    fun `목표 기준만 걸린 실패는 페이스 흐름에 페이스는 지켰다고 말한다`() {
        val run = judged { 447.0 }
        val measurement = TargetDistanceMeasurement(run.id, 3_000.0, 1_420_000, STARTED_AT, STARTED_AT, "report-1.3.0")
        val reduce =
            run.copy(
                start = run.start.copy(journeyKind = JourneyKind.REDUCE),
                goalSnapshot = run.goalSnapshot.copy(goal = Goal(Axis.RECORD, distanceMeters = 3_000.0, targetTimeMs = 1_380_000)),
                report = run.report!!.copy(passed = false, targetDistanceMeasurement = measurement),
            )

        val state = ready(reduce)
        assertEquals(listOf(JudgeCheckKind.GOAL_TIME), state.header.failReasons())
        assertEquals(PaceFlowLine(PaceFlowLine.Kind.TIME_OVER), state.paceFlowLine)
    }
}
