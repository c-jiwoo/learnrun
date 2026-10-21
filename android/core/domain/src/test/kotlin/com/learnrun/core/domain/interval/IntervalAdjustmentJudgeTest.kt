package com.learnrun.core.domain.interval

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.IntervalAdjustment
import com.learnrun.core.domain.model.run.IntervalAdjustmentReason
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.NoPolicyInput
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.tracking.FakeRunEngine
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T031: 조정된 빠른 구간은 조정된 목표로 판정하고(FR-027), 조정 내역과 종료 제안 시각을 intervalSummary에 남긴다.
class IntervalAdjustmentJudgeTest {
    private val plan = IntervalSamples.plan(IntervalSamples.USER_A)
    private val start: RunStartSnapshot =
        TrackingStarts.snapshot(
            TrackingStarts.RUN_ID,
            TrackReplaySource.DEFAULT_START,
            Axis.DURATION,
            null,
            TrackingStarts.LADDER_ID,
            IntervalSamples.STAGE_PACE,
            autoPause = false,
        )
    private val easierOnce = PaceRange(410.0, 440.0)
    private val easierTwice = PaceRange(430.0, 460.0)

    private fun engine() = FakeRunEngine(start, RunKind.INTERVAL, IntervalPolicy, plan).also { it.begin() }

    private fun FakeRunEngine.state(): IntervalRunState = decisions.last().state as IntervalRunState

    private fun FakeRunEngine.runTo(seconds: Long) {
        val now = (decisions.lastOrNull()?.state as? IntervalRunState)?.lastMovingMs ?: 0
        advanceSeconds((seconds - now / 1_000).toInt())
    }

    private fun startSec(index: Int): Long = IntervalSamples.segmentStartMs(index) / 1_000

    @Test
    fun `조정된 빠른 구간은 조정된 목표로 머문 시간 비율을 낸다`() {
        val engine = engine()
        engine.runTo(startSec(1) + 10)
        engine.signal(IntervalSamples.fatigue(engine.state().lastMovingMs))
        // 빠른 구간 2를 7분10초/km로 달린다. 원래 목표(6:30~7:00)에서는 벗어나고 조정 목표(6:50~7:20) 안이다.
        engine.runTo(startSec(3))
        engine.speedMps = 1_000.0 / 430
        engine.runTo(startSec(4))

        val fast2 = requireNotNull(engine.finish().tracking.intervals)[3]
        assertEquals(easierOnce, fast2.targetPace)
        assertEquals(IntervalSamples.FAST_PACE, fast2.originalTargetPace)
        assertTrue(fast2.adjusted)
        assertEquals(1.0, requireNotNull(fast2.inRangeTimeRatio), 0.02)
    }

    @Test
    fun `조정 내역에 시각·사유·신호 id·구간·전후 목표, 과강도는 페이스 null, 종료 제안 시각을 남긴다`() {
        val engine = engine()
        engine.runTo(startSec(1) + 10)
        val fatigue1 = IntervalSamples.fatigue(engine.state().lastMovingMs, seq = 1)
        val fatigueAt = engine.now()
        engine.signal(fatigue1)

        engine.runTo(startSec(3) + 20)
        val overload = IntervalSamples.overload(engine.state().lastMovingMs, seq = 1)
        val overloadAt = engine.now()
        engine.signal(overload)

        engine.runTo(startSec(4) + 30)
        val fatigue3 = IntervalSamples.fatigue(engine.state().lastMovingMs, seq = 3)
        val suggestedAt = engine.now()
        engine.signal(fatigue3)
        engine.advanceSeconds(10)

        val tracking = engine.finish().tracking
        val summary = requireNotNull(tracking.intervalSummary)
        assertEquals(2, summary.adjustmentCount)
        assertEquals(
            listOf(
                IntervalAdjustment(fatigueAt, IntervalAdjustmentReason.FATIGUE, fatigue1.id, 3, IntervalSamples.FAST_PACE, easierOnce),
                IntervalAdjustment(overloadAt, IntervalAdjustmentReason.OVERLOAD, overload.id, 3, null, null),
            ),
            summary.adjustments,
        )
        assertEquals(suggestedAt, summary.finishSuggestedAt)
        assertTrue(summary.validate() is com.learnrun.core.domain.common.DomainResult.Success)

        val intervals = requireNotNull(tracking.intervals)
        // 과강도로 끝낸 빠른 구간은 실제 길이로 남고 조정 구간으로 표시된다. 끝난 구간으로 센다.
        val cut = intervals[3]
        assertEquals(20_000L, cut.movingMs)
        assertTrue(cut.adjusted)
        assertEquals(easierOnce, cut.targetPace)
        assertEquals(IntervalSamples.FAST_PACE, cut.originalTargetPace)
        assertEquals(overloadAt, cut.endedAt)
        assertEquals(overloadAt, intervals[4].startedAt)
        assertEquals(3, summary.finishedWorkSegments)
    }

    @Test
    fun `조정이 없으면 내역은 비고 종료 제안 시각도 null`() {
        val engine = engine()
        engine.runTo(startSec(2))
        val summary = requireNotNull(engine.finish().tracking.intervalSummary)
        assertEquals(0, summary.adjustmentCount)
        assertEquals(emptyList<IntervalAdjustment>(), summary.adjustments)
        assertNull(summary.finishSuggestedAt)
    }

    @Test
    fun `조정·종료 제안 상태도 직렬화해 복구하면 같은 결과가 나온다`() {
        val engine = engine()
        engine.speedMps = 1_000.0 / 430
        engine.runTo(startSec(1) + 10)
        engine.signal(IntervalSamples.fatigue(engine.state().lastMovingMs, seq = 1))
        engine.runTo(startSec(3) + 10)
        engine.signal(IntervalSamples.fatigue(engine.state().lastMovingMs, seq = 2))
        engine.runTo(startSec(5) + 10)
        engine.signal(IntervalSamples.overload(engine.state().lastMovingMs, seq = 1))
        engine.advanceSeconds(5)

        val state = engine.decisions.last().state
        val text = requireNotNull(IntervalPolicy.encodeState(state))
        val restored = IntervalPolicy.decodeState(text, NoPolicyInput, start)
        assertEquals(state, restored)
        assertEquals(easierTwice, (restored as IntervalRunState).records[5]?.targetPace)

        // 복구한 상태도 같은 신호를 다시 반영하지 않는다.
        val again = IntervalPolicy.onExternalSignal(restored, IntervalSamples.fatigue(0, seq = 2))
        assertEquals(restored, again.state)

        val tracking = Tracking.empty().copy(endedAt = engine.now(), movingMs = restored.lastMovingMs, distanceMeters = 0.0)
        assertEquals(
            IntervalPolicy.finalize(state, tracking, FinishReason.APP_EXIT),
            IntervalPolicy.finalize(restored, tracking, FinishReason.APP_EXIT),
        )
    }
}
