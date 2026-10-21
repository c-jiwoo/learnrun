package com.learnrun.core.domain.interval

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.tracking.EngineTick
import com.learnrun.core.domain.tracking.PolicyDecision
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

// 앱이 늦게 깨어나 한 tick에 이동 시간이 구간 경계를 여러 개 넘는 경우. 경계 시각 역산과 마지막 전환 안내 1건을 본다.
class IntervalPolicyMultiBoundaryTest {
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
    private val t0 = TrackReplaySource.DEFAULT_START

    // 구간 시작 이동 시간(ms). 마지막 값은 계획 전체 길이.
    private val starts = plan.segments.runningFold(0L) { acc, s -> acc + s.plannedMs }

    private fun tick(movingMs: Long): EngineTick =
        EngineTick(
            at = t0.plusMillis(movingMs),
            elapsedMs = movingMs,
            movingMs = movingMs,
            distanceMeters = movingMs / 1_000.0 * 2.5,
            paused = false,
            stoppedForMs = 0,
            stoppedSince = null,
            currentContinuousMs = movingMs,
            signalLost = false,
            appGapMs = 0,
            sample = null,
        )

    // 첫 tick(1초)으로 워밍업을 시작하고 워밍업 안내를 보낸 뒤의 결정.
    private fun firstDecision(): PolicyDecision = IntervalPolicy.onTick(IntervalPolicy.initialState(plan, start), tick(1_000))

    private fun PolicyDecision.run(): IntervalRunState = state as IntervalRunState

    @Test
    fun `워밍업에서 회복 구간 중간으로 건너뛰면 두 경계를 닫고 회복 전환 안내만 1건 보낸다`() {
        assertEquals(SegmentKind.WARMUP, plan.segments[0].kind)
        assertEquals(SegmentKind.FAST, plan.segments[1].kind)
        assertEquals(SegmentKind.RECOVERY, plan.segments[2].kind)
        val jumpMs = starts[2] + 30_000

        val decision = IntervalPolicy.onTick(firstDecision().state, tick(jumpMs))
        val run = decision.run()

        assertEquals(listOf(IntervalPhrases.RECOVERY), decision.voice.map { it.phraseKey })
        assertEquals(true, decision.voice.single().interruptLower)
        assertEquals(2, run.progress.currentIndex)
        assertEquals(
            listOf(SegmentStatus.DONE, SegmentStatus.DONE, SegmentStatus.ACTIVE) + List(plan.segments.size - 3) { SegmentStatus.PLANNED },
            run.progress.segmentStatus,
        )

        val warmup = run.records[0]!!
        assertEquals(t0, warmup.startedAt)
        assertEquals(at(starts[1]), warmup.endedAt)
        assertEquals(starts[1], warmup.endMovingMs)

        val fast = run.records[1]!!
        assertEquals(at(starts[1]), fast.startedAt)
        assertEquals(starts[1], fast.startMovingMs)
        assertEquals(IntervalSamples.FAST_PACE, fast.targetPace)
        assertEquals(at(starts[2]), fast.endedAt)
        assertEquals(starts[2], fast.endMovingMs)

        val recovery = run.records[2]!!
        assertEquals(at(starts[2]), recovery.startedAt)
        assertEquals(starts[2], recovery.startMovingMs)
        assertNull(recovery.endedAt)
        assertEquals(List(plan.segments.size - 3) { null }, run.records.drop(3))

        val view = decision.view as IntervalView
        assertEquals(SegmentKind.RECOVERY, view.kind)
        assertEquals(plan.segments[2].plannedMs - 30_000, view.remainingMs)
        assertEquals(at(starts[2]), view.segmentStartedAt)
        // 전환한 tick에는 예고하지 않고, 다음 예약은 이 구간의 예고 시점이다.
        assertEquals(false, run.progress.preAnnounced)
        assertEquals(starts[3] - IntervalRuleConfig.DEFAULT.preAnnounceMs, decision.wakeAtMovingMs)
        assertEquals("RECOVERY:1", decision.policyTag)
    }

    @Test
    fun `쿨다운 끝을 넘어 건너뛰면 남은 구간을 모두 닫고 인터벌 완료 안내만 1건 보낸다`() {
        val total = starts.last()
        val decision = IntervalPolicy.onTick(firstDecision().state, tick(total + 5_000))
        val run = decision.run()

        assertEquals(listOf(IntervalPhrases.DONE), decision.voice.map { it.phraseKey })
        assertEquals(true, run.progress.finished)
        assertEquals(List(plan.segments.size) { SegmentStatus.DONE }, run.progress.segmentStatus)
        plan.segments.indices.forEach { i ->
            val record = run.records[i]!!
            assertEquals(at(starts[i]), record.startedAt)
            assertEquals(at(starts[i + 1]), record.endedAt)
            assertEquals(starts[i + 1], record.endMovingMs)
        }
        assertEquals("AFTER", decision.policyTag)
        assertNull(decision.view)
    }

    private fun at(movingMs: Long): Instant = t0.plusMillis(movingMs)
}
