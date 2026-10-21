package com.learnrun.core.domain.interval

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalAdjustment
import com.learnrun.core.domain.model.run.IntervalAdjustmentReason
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

// T018: 완료·평균·판정 가능·통과(FR-012·015·016·018, research 7절)
class IntervalSummaryCalculatorTest {
    private val startedAt = Instant.parse("2026-10-19T22:00:00Z")
    private val stage = PaceRange(420.0, 450.0)
    private val fastPace = PaceRange(390.0, 420.0)

    private val plan =
        IntervalPlan(
            variant = IntervalVariant.DEFAULT,
            source = IntervalSource.USER_SELECTED,
            stageTargetPace = stage,
            heartRateBasis = null,
            segments =
                buildList {
                    add(IntervalSegmentPlan(0, SegmentKind.WARMUP, 300_000, null, null, null))
                    repeat(6) {
                        add(IntervalSegmentPlan(size, SegmentKind.FAST, 60_000, fastPace, null, null))
                        add(IntervalSegmentPlan(size, SegmentKind.RECOVERY, 120_000, null, null, null))
                    }
                    add(IntervalSegmentPlan(size, SegmentKind.COOLDOWN, 180_000, null, null, null))
                },
            ruleVersion = IntervalRuleConfig.RULE_VERSION,
        )

    // 구간 시작 초. 일시정지가 없어 이동 시간과 벽시계가 같다.
    private val starts = plan.segments.runningFold(0L) { acc, s -> acc + s.plannedMs / 1_000 }

    // [endIndex] 구간 진행 중 종료. null이면 모두 DONE.
    private fun statuses(
        endIndex: Int?,
        cut: Set<Int> = emptySet(),
    ) = plan.segments.map { segment ->
        when {
            endIndex == null || segment.index < endIndex -> if (segment.index in cut) SegmentStatus.CUT else SegmentStatus.DONE
            segment.index == endIndex -> SegmentStatus.UNFINISHED
            else -> SegmentStatus.PLANNED
        }
    }

    private fun repetitionOf(index: Int) = (index - 1) / 2

    /** 구간 비율을 직접 넣은 결과. [excluded] 구간은 SIGNAL_LOST로 뺀다. */
    private fun direct(
        fast: List<Double>,
        recovery: List<Double> = List(6) { 1.0 },
        endIndex: Int? = null,
        excluded: Set<Int> = emptySet(),
        cut: Set<Int> = emptySet(),
    ): IntervalSummary {
        val statuses = statuses(endIndex, cut)
        val intervals =
            plan.segments.zip(statuses).map { (segment, status) ->
                val base = segment.toPlannedInterval()
                when {
                    status == SegmentStatus.PLANNED -> {
                        base
                    }

                    status == SegmentStatus.UNFINISHED -> {
                        base.copy(excluded = true, excludedReason = ExcludedReason.UNFINISHED)
                    }

                    segment.index in excluded -> {
                        base.copy(excluded = true, excludedReason = ExcludedReason.SIGNAL_LOST)
                    }

                    segment.kind == SegmentKind.FAST -> {
                        base.copy(inRangeTimeRatio = fast[repetitionOf(segment.index)])
                    }

                    segment.kind == SegmentKind.RECOVERY -> {
                        base.copy(inRangeTimeRatio = recovery[repetitionOf(segment.index)])
                    }

                    else -> {
                        base
                    }
                }
            }
        return IntervalSummaryCalculator.summarize(plan, intervals, statuses)
    }

    private fun at(second: Long) = startedAt.plusSeconds(second)

    /** 매초 페이스·추적 구간을 만들어 [SegmentJudge]로 판정한 결과. 빠른 구간은 앞 48초만 범위 안(0.8), 회복은 모두 달성. */
    private fun judged(
        endIndex: Int? = null,
        signalLostSec: Map<Int, Long> = emptyMap(),
        cadenceValid: Boolean? = null,
    ): Pair<List<Interval>, List<SegmentStatus>> {
        val statuses = statuses(endIndex)
        val planned =
            plan.segments.zip(statuses).map { (segment, status) ->
                if (status == SegmentStatus.PLANNED) return@map segment.toPlannedInterval()
                val from = starts[segment.index]
                val to = if (status == SegmentStatus.UNFINISHED) from + 30 else starts[segment.index + 1]
                segment.toPlannedInterval().copy(startedAt = at(from), endedAt = at(to), movingMs = (to - from) * 1_000)
            }
        val paceSeconds =
            planned.filter { it.startedAt != null }.flatMap { interval ->
                val from = starts[interval.index]
                val seconds = requireNotNull(interval.movingMs) / 1_000
                (0 until seconds).map { s ->
                    val pace = if (interval.kind == SegmentKind.FAST && s >= 48) 480.0 else 405.0
                    PaceSecond(at(from + s), if (interval.kind == SegmentKind.RECOVERY) 540.0 else pace)
                }
            }
        val tracking =
            Tracking.empty().copy(
                segments =
                    signalLostSec.entries.mapIndexed { seq, (index, duration) ->
                        TrackSegment(
                            seq,
                            TrackSegmentKind.SIGNAL_LOST,
                            at(starts[index] + 5),
                            at(starts[index] + 5 + duration),
                            null,
                            null,
                            false,
                        )
                    },
                cadenceSamples = (0 until 60).map { CadenceSample(it, at(it * 10L), 120.0, CadenceSource.PHONE) },
                cadenceValid = cadenceValid,
            )
        val intervals =
            planned.zip(statuses).map { (interval, status) ->
                SegmentJudge.judge(interval, status, stage, paceSeconds, tracking).applyTo(interval)
            }
        return intervals to statuses
    }

    private fun summarize(result: Pair<List<Interval>, List<SegmentStatus>>) =
        IntervalSummaryCalculator.summarize(plan, result.first, result.second)

    @Test
    fun `완료 분모는 계획된 빠른·회복 구간 전체 수다`() {
        // 회복 3번째(index 6) 중 종료 → 끝난 구간 5/12.
        val five = direct(fast = List(6) { 0.9 }, endIndex = 6)
        // 빠른 4번째(index 7) 중 종료 → 끝난 구간 6/12. 과강도로 CUT된 빠른 구간도 끝난 구간이다.
        val six = direct(fast = List(6) { 0.9 }, endIndex = 7, cut = setOf(5))

        assertEquals(12, five.plannedWorkSegments)
        assertEquals(5, five.finishedWorkSegments)
        assertEquals(false, five.completed)
        assertNull(five.passed)
        assertEquals(6, six.finishedWorkSegments)
        assertEquals(true, six.completed)
        assertEquals(true, six.passed)
    }

    @Test
    fun `빠른 평균 0_70이면 통과하고 0_69면 실패한다`() {
        val pass = direct(fast = listOf(0.8, 0.6, 0.7, 0.7, 0.75, 0.65))
        val fail = direct(fast = List(6) { 0.69 })

        assertEquals(0.70, pass.fastAverageRatio!!, 1e-9)
        assertEquals(true, pass.passed)
        assertEquals(0.69, fail.fastAverageRatio!!, 1e-9)
        assertEquals(false, fail.passed)
        assertEquals(true, fail.judgeable)
    }

    @Test
    fun `회복 평균은 참고값이라 0_0이어도 빠른 평균 0_8이면 통과한다`() {
        val summary = direct(fast = List(6) { 0.8 }, recovery = List(6) { 0.0 })

        assertEquals(0.0, summary.recoveryAverageRatio)
        assertEquals(0.8, summary.fastAverageRatio!!, 1e-9)
        assertEquals(true, summary.passed)
    }

    @Test
    fun `끝난 빠른 4개 중 2개가 판정 초 50% 미만으로 제외되면 판정 불가다`() {
        // 빠른 구간 1·2(index 1·3)에 SIGNAL_LOST 40초. 빠른 5번째(index 9) 중 종료, 끝난 구간 8/12.
        val (intervals, statuses) = judged(endIndex = 9, signalLostSec = mapOf(1 to 40L, 3 to 40L))
        val summary = IntervalSummaryCalculator.summarize(plan, intervals, statuses)

        assertTrue(intervals[1].excluded)
        assertEquals(ExcludedReason.SIGNAL_LOST, intervals[3].excludedReason)
        assertEquals(false, summary.judgeable)
        assertNull(summary.passed)
        assertEquals(true, summary.completed)
        assertEquals(8, summary.finishedWorkSegments)
    }

    @Test
    fun `SIGNAL_LOST가 일부만 걸쳐 판정 초 50% 이상이면 제외로 세지 않는다`() {
        val (intervals, statuses) = judged(endIndex = 9, signalLostSec = mapOf(1 to 20L, 3 to 20L))
        val summary = IntervalSummaryCalculator.summarize(plan, intervals, statuses)

        assertFalse(intervals[1].excluded)
        assertFalse(intervals[3].excluded)
        assertEquals(true, summary.judgeable)
        assertNotNull(summary.passed)
    }

    @Test
    fun `제외 판단은 끝난 구간만 보고 PLANNED·UNFINISHED 구간은 세지 않는다`() {
        // 끝난 빠른 구간 1·2·3(index 1·3·5) 중 1개 제외. UNFINISHED(index 7)와 PLANNED 빠른 구간 2개는 세지 않는다.
        val summary = direct(fast = listOf(0.5, 0.7, 0.9, 0.0, 0.0, 0.0), endIndex = 7, excluded = setOf(1))

        assertEquals(true, summary.judgeable)
        assertEquals(0.8, summary.fastAverageRatio!!, 1e-9)
        assertEquals(6, summary.finishedWorkSegments)
    }

    @Test
    fun `미완료면 판정 가능해도 통과는 null이다`() {
        val summary = direct(fast = List(6) { 1.0 }, endIndex = 4)

        assertEquals(false, summary.completed)
        assertEquals(true, summary.judgeable)
        assertNull(summary.passed)
    }

    @Test
    fun `케이던스 무효 기록도 결과가 같다`() {
        val valid = judged(cadenceValid = true)
        val invalid = judged(cadenceValid = false)

        assertEquals(valid.first, invalid.first)
        assertEquals(summarize(valid), summarize(invalid))
    }

    @Test
    fun `완료 샘플은 모든 빠른·회복 구간에 판정이 채워지고 평균·통과가 나온다`() {
        // SC-003
        val (intervals, statuses) = judged()
        val summary = IntervalSummaryCalculator.summarize(plan, intervals, statuses)

        intervals.forEach { interval ->
            assertTrue(interval.validate() is DomainResult.Success, "${interval.index}")
            assertFalse(interval.excluded, "${interval.index}")
            if (interval.kind == SegmentKind.FAST || interval.kind == SegmentKind.RECOVERY) {
                assertNotNull(interval.inRangeTimeRatio, "${interval.index}")
            } else {
                assertNull(interval.inRangeTimeRatio, "${interval.index}")
            }
        }
        assertTrue(summary.validate() is DomainResult.Success)
        assertEquals(12, summary.finishedWorkSegments)
        assertEquals(true, summary.completed)
        assertEquals(0.8, summary.fastAverageRatio!!, 1e-9)
        assertEquals(1.0, summary.recoveryAverageRatio)
        assertEquals(true, summary.judgeable)
        assertEquals(true, summary.passed)
    }

    @Test
    fun `구성 값과 조정 내역을 그대로 옮긴다`() {
        val watchPlan = plan.copy(source = IntervalSource.PLACEMENT, heartRateBasis = HeartRateBasis(190, estimated = true))
        val signal = Id(UUID.fromString("00000000-0007-4000-8000-000000000001"))
        val later = IntervalAdjustment(at(600), IntervalAdjustmentReason.OVERLOAD, signal, 5, null, null)
        val earlier = IntervalAdjustment(at(400), IntervalAdjustmentReason.FATIGUE, signal, 3, fastPace, PaceRange(410.0, 440.0))
        val (intervals, statuses) = judged()

        val summary =
            IntervalSummaryCalculator.summarize(
                watchPlan,
                intervals,
                statuses,
                listOf(later, earlier),
                finishSuggestedAt = at(700),
            )

        assertEquals(IntervalSource.PLACEMENT, summary.source)
        assertEquals(stage, summary.stageTargetPace)
        assertEquals(190, summary.maxHeartRate)
        assertEquals(true, summary.maxHeartRateEstimated)
        assertEquals(2, summary.adjustmentCount)
        assertEquals(listOf(earlier, later), summary.adjustments)
        assertEquals(at(700), summary.finishSuggestedAt)
        assertEquals(IntervalRuleConfig.RULE_VERSION, summary.ruleVersion)
    }
}
