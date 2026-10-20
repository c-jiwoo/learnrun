package com.learnrun.feature.interval

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.interval.IntervalSamples
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * T027: 013 심박 보충 뒤 구간 심박 비율만 다시 계산한다(FR-021, research 13절, quickstart 4절).
 * 001에는 아직 심박 보충 경로가 없어 013 보충은 InMemoryRunRepository.restore로 흉내 낸다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IntervalHeartRateRecalculatorTest {
    // 보충 대상 구간(IntervalSamples.heartRatePartial).
    private val gapSegments = setOf(5, 6)

    // 표본의 심박 비율은 고정 값(0.8)이라, 종료 판정이 저장했을 값으로 먼저 맞춘 기록을 출발점으로 쓴다.
    private val base: RunRecord =
        IntervalSamples.heartRatePartial().let { record ->
            val judged = IntervalHeartRateRecalculator.recalculated(record.tracking) ?: requireNotNull(record.tracking.intervals)
            record.copy(tracking = record.tracking.copy(intervals = judged))
        }

    private val clock = FixedClock(IntervalSamples.STARTED_AT, IntervalSamples.ZONE)
    private val runs = InMemoryRunRepository(base.userId, clock, SeededIdGenerator(1))

    // tracking 갱신을 세고 저장소에도 반영한다.
    private val writes = mutableListOf<Pair<RunId, List<Interval>>>()
    private val writer =
        IntervalHeartRateWriter { runId, intervals ->
            writes += runId to intervals
            val run = runs.records().first { it.id == runId }
            runs.restore(run.copy(tracking = run.tracking.copy(intervals = intervals)))
        }
    private val recalculator = IntervalHeartRateRecalculator(runs, writer)

    // 013이 끊긴 구간 심박을 채운 기록. 시각 순으로 seq를 다시 붙인다.
    private fun supplemented(record: RunRecord): RunRecord {
        val live = requireNotNull(record.tracking.heartRateSamples)
        val merged =
            (live + IntervalSamples.heartRateSupplement(record, startSeq = live.size))
                .sortedBy { it.at }
                .mapIndexed { seq, sample -> sample.copy(seq = seq) }
        return record.copy(tracking = record.tracking.copy(heartRateSamples = merged))
    }

    private fun RunRecord.intervals(): List<Interval> = requireNotNull(tracking.intervals)

    private fun stored(): RunRecord = runs.records().single()

    @Test
    fun `보충 심박을 넣으면 끊긴 구간 심박 비율만 갱신하고 tracking 갱신은 1건이다`() =
        runTest {
            runs.restore(base)
            gapSegments.forEach { assertNull(base.intervals()[it].inHeartRateRangeRatio) }
            runs.restore(supplemented(base))

            val result = recalculator.recalculate(base.id)

            assertEquals(DomainResult.Success(true), result)
            assertEquals(1, writes.size)
            assertEquals(base.id, writes.single().first)
            val after = stored()
            after.intervals().zip(base.intervals()).forEach { (updated, before) ->
                if (updated.index in gapSegments) {
                    assertNotNull(updated.inHeartRateRangeRatio)
                    assertEquals(before.copy(inHeartRateRangeRatio = updated.inHeartRateRangeRatio), updated)
                } else {
                    assertEquals(before, updated)
                }
            }
        }

    @Test
    fun `페이스 비율과 평균, 완료, 통과는 바뀌지 않는다`() =
        runTest {
            runs.restore(supplemented(base))

            recalculator.recalculate(base.id)

            val after = stored()
            assertEquals(base.intervals().map { it.inRangeTimeRatio }, after.intervals().map { it.inRangeTimeRatio })
            assertEquals(base.intervals().map { it.excluded }, after.intervals().map { it.excluded })
            assertEquals(base.tracking.intervalSummary, after.tracking.intervalSummary)
            assertEquals(base.tracking.completed, after.tracking.completed)
        }

    @Test
    fun `heartRateSamples가 바뀌면 관찰만으로 다시 계산하고 자기 갱신에는 다시 쓰지 않는다`() =
        runTest {
            runs.restore(base)
            backgroundScope.launch { recalculator.watch(base.id) }
            runCurrent()
            // 이미 맞는 값이면 쓰지 않는다.
            assertTrue(writes.isEmpty())

            runs.restore(supplemented(base))
            runCurrent()

            assertEquals(1, writes.size)
            gapSegments.forEach { assertNotNull(stored().intervals()[it].inHeartRateRangeRatio) }
        }

    @Test
    fun `바뀐 구간이 없으면 쓰지 않는다`() =
        runTest {
            runs.restore(base)

            assertEquals(DomainResult.Success(false), recalculator.recalculate(base.id))
            assertTrue(writes.isEmpty())
        }

    @Test
    fun `휴대폰만 기록은 대상이 아니다`() =
        runTest {
            val phone = IntervalSamples.completed()
            runs.restore(phone)

            assertEquals(DomainResult.Success(false), recalculator.recalculate(phone.id))
            assertTrue(writes.isEmpty())
        }
}
