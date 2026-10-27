package com.learnrun.feature.interval

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.interval.IntervalSamples
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.util.UUID

/**
 * T037: 013 심박 보충 알림을 받으면 구간 심박 비율을 다시 계산해 001 심박 보충 묶음으로 저장한다(FR-021).
 * 저장은 실제 저장소 규칙(InMemoryRunRepository.supplementTracking)을 거친다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IntervalHeartRateBackfillListenerTest {
    // 보충 대상 구간(IntervalSamples.heartRatePartial).
    private val gapSegments = setOf(5, 6)

    private val base: RunRecord =
        IntervalSamples.heartRatePartial().let { record ->
            val judged = IntervalHeartRateRecalculator.recalculated(record.tracking) ?: requireNotNull(record.tracking.intervals)
            record.copy(tracking = record.tracking.copy(intervals = judged))
        }

    private val clock = FixedClock(IntervalSamples.STARTED_AT, IntervalSamples.ZONE)
    private val runs = InMemoryRunRepository(base.userId, clock, SeededIdGenerator(1))
    private val notifications = FakeNotifications()

    private fun RunRecord.intervals(): List<Interval> = requireNotNull(tracking.intervals)

    private fun stored(): RunRecord = runs.records().single()

    // 013이 끊긴 구간 심박을 채운 전체 목록. 시각 순으로 seq를 다시 붙인다.
    private fun filledSamples(record: RunRecord) =
        requireNotNull(record.tracking.heartRateSamples).let { live ->
            (live + IntervalSamples.heartRateSupplement(record, startSeq = live.size))
                .sortedBy { it.at }
                .mapIndexed { seq, sample -> sample.copy(seq = seq) }
        }

    @Test
    fun `013 보충 알림을 받으면 구간 심박 비율만 심박 보충 묶음으로 저장한다`() =
        runTest {
            runs.restore(base)
            val recalculator = IntervalHeartRateRecalculator(runs, RepositoryIntervalHeartRateWriter(runs), retryDelayMs = 0)
            IntervalHeartRateBackfillListener(notifications, recalculator, backgroundScope).install()
            runCurrent()

            val samples = filledSamples(base)
            assertEquals(DomainResult.Success(Unit), runs.supplementTracking(base.id, TrackingSupplement.HeartRate(samples)))
            gapSegments.forEach { assertNull(stored().intervals()[it].inHeartRateRangeRatio) }
            notifications.events.emit(base.id)
            runCurrent()

            val after = stored()
            assertEquals(samples, after.tracking.heartRateSamples)
            assertEquals(setOf(TrackingSupplementGroup.HEART_RATE), after.supplementedGroups)
            after.intervals().zip(base.intervals()).forEach { (updated, before) ->
                if (updated.index in gapSegments) {
                    assertNotNull(updated.inHeartRateRangeRatio)
                    assertEquals(before.copy(inHeartRateRangeRatio = updated.inHeartRateRangeRatio), updated)
                } else {
                    assertEquals(before, updated)
                }
            }
            assertEquals(base.tracking.intervalSummary, after.tracking.intervalSummary)
        }

    @Test
    fun `쓰기에 실패하면 잠시 뒤 다시 시도하고 다음 알림도 계속 받는다`() =
        runTest {
            runs.restore(base)
            var failuresLeft = 1
            val repositoryWriter = RepositoryIntervalHeartRateWriter(runs)
            val writer =
                IntervalHeartRateWriter { runId, intervals ->
                    if (failuresLeft-- > 0) DomainResult.Failure(DomainError.Offline) else repositoryWriter.write(runId, intervals)
                }
            val recalculator = IntervalHeartRateRecalculator(runs, writer, retryDelayMs = 1_000)
            IntervalHeartRateBackfillListener(notifications, recalculator, backgroundScope).install()
            runCurrent()

            runs.supplementTracking(base.id, TrackingSupplement.HeartRate(filledSamples(base)))
            notifications.events.emit(base.id)
            runCurrent()
            gapSegments.forEach { assertNull(stored().intervals()[it].inHeartRateRangeRatio) }
            advanceTimeBy(1_001)

            gapSegments.forEach { assertNotNull(stored().intervals()[it].inHeartRateRangeRatio) }
            // 이미 맞는 값이면 다시 알림이 와도 저장소를 건드리지 않는다.
            val settled = stored()
            notifications.events.emit(base.id)
            runCurrent()
            assertEquals(settled, stored())
        }

    @Test
    fun `인터벌이 아닌 기록이나 없는 기록 알림은 무시하고 계속 듣는다`() =
        runTest {
            runs.restore(base)
            val recalculator = IntervalHeartRateRecalculator(runs, RepositoryIntervalHeartRateWriter(runs), retryDelayMs = 0)
            IntervalHeartRateBackfillListener(notifications, recalculator, backgroundScope).install()
            runCurrent()

            notifications.events.emit(Id(UUID(9, 9)))
            runCurrent()
            runs.supplementTracking(base.id, TrackingSupplement.HeartRate(filledSamples(base)))
            notifications.events.emit(base.id)
            runCurrent()

            gapSegments.forEach { assertNotNull(stored().intervals()[it].inHeartRateRangeRatio) }
        }

    private class FakeNotifications : HeartRateBackfillNotifications {
        override val events = MutableSharedFlow<RunId>(extraBufferCapacity = 8)

        override suspend fun notifyStored(runId: RunId) {
            events.emit(runId)
        }
    }
}
