package com.learnrun.feature.interval.run

import com.learnrun.core.domain.interval.ActiveSegment
import com.learnrun.core.domain.interval.IntervalPolicy
import com.learnrun.core.domain.interval.SegmentKind
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.tracking.FakeRunEngine
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// T021: 008이 구독하는 지금 구간은 006 snapshot의 IntervalView가 구간을 바꿀 때만 갱신된다.
@OptIn(ExperimentalCoroutinesApi::class)
class IntervalSegmentsTrackerTest {
    private val plan = IntervalSamples.plan(IntervalSamples.USER_A)
    private val start =
        TrackingStarts.snapshot(
            TrackingStarts.RUN_ID,
            TrackReplaySource.DEFAULT_START,
            Axis.DURATION,
            null,
            TrackingStarts.LADDER_ID,
            IntervalSamples.STAGE_PACE,
            autoPause = false,
        )
    private val t0 = TrackReplaySource.DEFAULT_START

    @Test
    fun `구간이 바뀔 때만 값을 내고 쿨다운이 끝나면 null`() =
        runTest(UnconfinedTestDispatcher()) {
            val engine = FakeRunEngine(start, RunKind.INTERVAL, IntervalPolicy, plan)
            val tracker = IntervalSegmentsTracker(engine, backgroundScope)
            val seen = mutableListOf<ActiveSegment?>()
            backgroundScope.launch { tracker.current.toList(seen) }

            engine.begin()
            engine.advanceSeconds(400)
            assertEquals(
                listOf(
                    null,
                    ActiveSegment(0, SegmentKind.WARMUP, t0, null),
                    ActiveSegment(1, SegmentKind.FAST, t0.plusSeconds(300), IntervalSamples.FAST_PACE),
                    ActiveSegment(2, SegmentKind.RECOVERY, t0.plusSeconds(360), null),
                ),
                seen,
            )

            engine.advanceSeconds(26 * 60 - 400)
            assertNull(tracker.current.value)
            // 처음 null, 구간 14개, 쿨다운 뒤 null.
            assertEquals(16, seen.size)
            assertEquals(ActiveSegment(13, SegmentKind.COOLDOWN, t0.plusSeconds(1380), null), seen[seen.size - 2])
        }

    @Test
    fun `인터벌이 아닌 달리기는 null`() =
        runTest(UnconfinedTestDispatcher()) {
            val engine = FakeRunEngine(start, RunKind.MAINTENANCE)
            val tracker = IntervalSegmentsTracker(engine, backgroundScope)
            engine.begin()
            engine.advanceSeconds(10)
            assertNull(tracker.current.value)
        }
}
