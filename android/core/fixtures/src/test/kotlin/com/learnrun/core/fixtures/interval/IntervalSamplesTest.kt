package com.learnrun.core.fixtures.interval

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.interval.ExcludedReason
import com.learnrun.core.domain.interval.IntervalPlanner
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.RunRecord
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T004: 인터벌 표본이 001 검증을 통과하고 quickstart 기대값과 맞는다.
class IntervalSamplesTest {
    private val records: List<RunRecord> =
        listOf(
            IntervalSamples.completed(),
            IntervalSamples.completed(IntervalSamples.USER_B),
            IntervalSamples.unfinished(),
            IntervalSamples.withExcluded(),
            IntervalSamples.heartRatePartial(),
        )

    @Test
    fun `표본 구성은 검증을 통과하고 quickstart 1절 값과 같다`() {
        IntervalSamples.USERS.forEach { assertTrue(IntervalSamples.plan(it).validate() is DomainResult.Success, it.name) }

        val a = IntervalSamples.plan(IntervalSamples.USER_A)
        assertEquals(IntervalVariant.DEFAULT, a.variant)
        assertEquals(14, a.segments.size)
        assertEquals(PaceRange(390.0, 420.0), a.segments[1].targetPace)
        assertNull(a.segments[2].targetPace)

        val b = IntervalSamples.plan(IntervalSamples.USER_B)
        assertEquals(IntervalVariant.WALK_RUN, b.variant)
        assertEquals(IntervalSamples.STAGE_PACE, b.segments[1].targetPace)

        val c = IntervalSamples.plan(IntervalSamples.USER_C).segments
        assertEquals(152, c[1].targetHeartRateMin)
        assertEquals(171, c[1].targetHeartRateMax)
        assertEquals(114, c[2].targetHeartRateMin)
        assertEquals(133, c[2].targetHeartRateMax)
        assertNull(c[0].targetHeartRateMin)
    }

    @Test
    fun `표본 기대 구성은 IntervalPlanner 결과와 같다`() {
        IntervalSamples.USERS.forEach {
            assertEquals(DomainResult.Success(IntervalSamples.plan(it)), IntervalPlanner.build(IntervalSamples.input(it)), it.name)
        }
    }

    @Test
    fun `표본 기록은 001 RunRecord 검증을 통과한다`() {
        records.forEach { assertTrue(it.validate() is DomainResult.Success, it.validate().toString()) }
    }

    @Test
    fun `같은 seed면 같은 기록이다`() {
        assertEquals(IntervalSamples.completed(), IntervalSamples.completed())
        assertNotEquals(IntervalSamples.completed().id, IntervalSamples.completed(seed = 1).id)
    }

    @Test
    fun `완료 기록은 모든 구간 결과와 통과가 채워져 있다`() {
        val tracking = IntervalSamples.completed().tracking
        val summary = tracking.intervalSummary!!

        assertEquals(26L * 60_000, tracking.movingMs)
        assertTrue(tracking.intervals!!.all { it.startedAt != null && !it.excluded })
        assertTrue(tracking.intervals!!.filter { it.kind == SegmentKind.FAST }.all { it.inRangeTimeRatio != null })
        assertEquals(12, summary.finishedWorkSegments)
        assertEquals(true, summary.completed)
        assertEquals(0.775, summary.fastAverageRatio!!, 1e-9)
        assertEquals(true, summary.passed)
    }

    @Test
    fun `미완료 기록은 끝난 구간 5개, 진행 중 UNFINISHED, 뒤는 비어 있다`() {
        val tracking = IntervalSamples.unfinished().tracking
        val intervals = tracking.intervals!!
        val summary = tracking.intervalSummary!!

        assertEquals(5, summary.finishedWorkSegments)
        assertEquals(false, summary.completed)
        assertNull(summary.passed)
        assertEquals(ExcludedReason.UNFINISHED, intervals[6].excludedReason)
        assertEquals(60_000L, intervals[6].movingMs)
        assertTrue(intervals.drop(7).all { it.startedAt == null && it.inRangeTimeRatio == null })
    }

    @Test
    fun `제외 포함 기록은 제외 구간을 평균에서 빼고 판정 가능하다`() {
        val tracking = IntervalSamples.withExcluded().tracking
        val intervals = tracking.intervals!!
        val summary = tracking.intervalSummary!!

        assertEquals(ExcludedReason.SIGNAL_LOST, intervals[3].excludedReason)
        assertNull(intervals[3].inRangeTimeRatio)
        assertFalse(intervals[7].excluded)
        assertEquals(2, tracking.segments.size)
        assertEquals(true, summary.judgeable)
        assertEquals(0.76, summary.fastAverageRatio!!, 1e-9)
        assertEquals(true, summary.passed)
    }

    @Test
    fun `심박 일부 null 기록은 끊긴 구간만 심박 비율이 비어 있고 보충 심박을 만들 수 있다`() {
        val record = IntervalSamples.heartRatePartial()
        val intervals = record.tracking.intervals!!
        val samples = record.tracking.heartRateSamples!!

        assertNull(intervals[5].inHeartRateRangeRatio)
        assertNull(intervals[6].inHeartRateRangeRatio)
        assertTrue(intervals.filter { it.kind == SegmentKind.FAST && it.index != 5 }.all { it.inHeartRateRangeRatio != null })
        assertEquals(190, record.tracking.intervalSummary!!.maxHeartRate)

        val gapFrom = intervals[5].startedAt!!
        val gapTo = intervals[6].endedAt!!
        assertTrue(samples.none { !it.at.isBefore(gapFrom) && it.at.isBefore(gapTo) })
        val supplement = IntervalSamples.heartRateSupplement(record, startSeq = samples.size)
        assertEquals(36, supplement.size)
        assertTrue(supplement.all { !it.at.isBefore(gapFrom) && it.at.isBefore(gapTo) })
    }

    @Test
    fun `008 신호 도우미는 kind와 seq가 같으면 같은 id다`() {
        val first = IntervalSamples.fatigue(atMovingMs = 7 * 60_000L)
        val again = IntervalSamples.fatigue(atMovingMs = 7 * 60_000L)

        assertEquals(first.id, again.id)
        assertNotEquals(first.id, IntervalSamples.fatigue(atMovingMs = 7 * 60_000L, seq = 1).id)
        assertNotEquals(first.id, IntervalSamples.overload(atMovingMs = 7 * 60_000L).id)
        assertEquals(FatigueSignalKind.DRIFT, IntervalSamples.drift(0).kind)
        assertEquals(IntervalSamples.STARTED_AT.plusSeconds(420), first.startedAt)
        assertTrue(first.validate() is DomainResult.Success)
        assertEquals(5L * 60_000, IntervalSamples.segmentStartMs(1))
    }
}
