package com.learnrun.core.domain.interval

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.tracking.GuidanceSource
import com.learnrun.core.domain.tracking.PaceCue
import com.learnrun.core.domain.tracking.PolicyDecision
import com.learnrun.core.domain.tracking.TrackingCue
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.tracking.FakeRunEngine
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T015: FakeRunEngine으로 26분 인터벌을 재생해 구간 타이머·예고·전환 안내·화면 값·페이스 안내 범위를 본다(FR-008~010·029).
class IntervalPolicyRunTest {
    private val plan = IntervalSamples.plan(IntervalSamples.USER_A)
    private val walkRunPlan = IntervalSamples.plan(IntervalSamples.USER_B)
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

    // 구간 시작 이동 시간(ms). 마지막 값은 계획 전체 길이(26분).
    private val starts = plan.segments.runningFold(0L) { acc, s -> acc + s.plannedMs }

    private fun engine(target: IntervalPlan = plan) = FakeRunEngine(start, RunKind.INTERVAL, IntervalPolicy, target).also { it.begin() }

    private fun FakeRunEngine.last(): PolicyDecision = decisions.last()

    private fun FakeRunEngine.keys(): List<String> = voiceRequests.map { it.phraseKey }

    // 빠른 구간은 목표 범위 안(400초/km), 나머지는 스테이지 범위보다 느리게(480초/km) 달린다.
    private fun FakeRunEngine.runPlanned(seconds: Int) {
        repeat(seconds) {
            val kind = plan.segments[segmentAt(movingSecond())].kind
            speedMps = if (kind == SegmentKind.FAST) FAST_SPEED else EASY_SPEED
            advanceSeconds(1)
        }
    }

    private fun FakeRunEngine.movingSecond(): Long = emittedSamples.lastOrNull()?.movingMs ?: 0

    private fun segmentAt(movingMs: Long): Int = (starts.indexOfLast { it <= movingMs }).coerceAtMost(plan.segments.lastIndex)

    @Test
    fun `워밍업 4분 50초에 빠른 구간 예고, 5분에 전환 안내와 화면 1-6`() {
        val engine = engine()
        engine.advanceSeconds(289)
        assertFalse(IntervalPhrases.PRE_FAST in engine.keys())

        engine.advanceSeconds(1)
        assertEquals(IntervalPhrases.PRE_FAST, engine.keys().last())
        assertEquals(300_000L, engine.last().wakeAtMovingMs)

        engine.advanceSeconds(9)
        assertFalse(IntervalPhrases.FAST in engine.keys())
        engine.advanceSeconds(1)
        assertEquals(IntervalPhrases.FAST, engine.keys().last())

        val view = engine.last().view as IntervalView
        assertEquals(SegmentKind.FAST, view.kind)
        assertEquals("빠르게", view.label)
        assertEquals(60_000L, view.remainingMs)
        assertEquals(1, view.index)
        assertEquals(6, view.total)
        assertEquals(IntervalSamples.FAST_PACE, view.targetPace)
        assertNull(view.targetHeartRate)
        assertEquals(21 * 60_000L, view.totalRemainingMs)
        assertEquals(1, view.segmentIndex)
        assertEquals(t0.plusSeconds(300), view.segmentStartedAt)
        assertEquals(view, engine.snapshot.value?.policyView)
        // 다음 예고는 빠른 구간 끝 10초 전.
        assertEquals(350_000L, engine.last().wakeAtMovingMs)

        engine.advanceSeconds(60)
        assertEquals(listOf(IntervalPhrases.PRE_RECOVERY, IntervalPhrases.RECOVERY), engine.keys().takeLast(2))
        assertEquals(SegmentKind.RECOVERY, (engine.last().view as IntervalView).kind)
        assertEquals(1, (engine.last().view as IntervalView).index)
    }

    @Test
    fun `시작하면 워밍업 안내 1회와 첫 예약은 예고 시점`() {
        val engine = engine()
        engine.advanceSeconds(1)
        assertEquals(listOf(IntervalPhrases.WARMUP), engine.keys())
        assertEquals(290_000L, engine.last().wakeAtMovingMs)
        val view = engine.last().view as IntervalView
        assertEquals(SegmentKind.WARMUP, view.kind)
        assertEquals(299_000L, view.remainingMs)
        assertEquals(0, view.index)
        assertEquals(t0, view.segmentStartedAt)
        engine.advanceSeconds(10)
        assertEquals(1, engine.keys().count { it == IntervalPhrases.WARMUP })
    }

    @Test
    fun `모든 요청은 INTERVAL 출처이고 전환 안내만 낮은 우선순위 발화를 끊는다`() {
        val engine = engine()
        engine.advanceSeconds(26 * 60)
        assertTrue(engine.voiceRequests.all { it.source == GuidanceSource.INTERVAL })
        val transitions = setOf(IntervalPhrases.FAST, IntervalPhrases.RECOVERY, IntervalPhrases.COOLDOWN)
        val switched = engine.voiceRequests.filter { it.phraseKey in transitions }
        // 빠른 6, 회복 6, 쿨다운 1.
        assertEquals(13, switched.size)
        assertTrue(switched.all { it.interruptLower })
        val notices = engine.voiceRequests.filter { it.phraseKey.startsWith("interval.pre_") }
        assertEquals(13, notices.size)
        assertTrue(notices.none { it.interruptLower })
        // 예고는 전환 뒤에 나오지 않게 예고 시간 안에 만료된다.
        assertTrue(notices.all { it.expiresAfterMs == IntervalRuleConfig.DEFAULT.preAnnounceMs })
    }

    @Test
    fun `빠른 구간만 FAST·IN_RANGE 안내를 켜고 나머지는 끈다, 기본 완료 안내는 항상 끈다`() {
        val engine = engine()
        engine.advanceSeconds(30)
        assertEquals(emptySet<PaceCue>(), engine.last().paceCues)
        assertNull(engine.last().targetPace)

        engine.advanceSeconds(300)
        assertEquals(setOf(PaceCue.FAST, PaceCue.IN_RANGE), engine.last().paceCues)
        assertEquals(IntervalSamples.FAST_PACE, engine.last().targetPace)

        engine.advanceSeconds(60)
        assertEquals(emptySet<PaceCue>(), engine.last().paceCues)
        assertNull(engine.last().targetPace)

        engine.advanceSeconds(26 * 60 - 390 - 30)
        assertEquals(SegmentKind.COOLDOWN, (engine.last().view as IntervalView).kind)
        assertEquals(emptySet<PaceCue>(), engine.last().paceCues)

        assertTrue(engine.decisions.all { TrackingCue.GOAL_COMPLETED in it.disableCues })
    }

    @Test
    fun `걷기달리기는 달리기·걷기 키로 안내한다`() {
        val engine = engine(walkRunPlan)
        engine.advanceSeconds(300)
        assertEquals("달리기", (engine.last().view as IntervalView).label)
        engine.advanceSeconds(60)
        assertEquals(
            listOf(
                IntervalPhrases.WARMUP,
                IntervalPhrases.PRE_RUN,
                IntervalPhrases.RUN,
                IntervalPhrases.PRE_WALK,
                IntervalPhrases.WALK,
            ),
            engine.keys(),
        )
        assertEquals("걷기", (engine.last().view as IntervalView).label)
    }

    @Test
    fun `샘플마다 구간 표시를 붙이고 쿨다운이 끝나면 AFTER`() {
        val engine = engine()
        engine.advanceSeconds(10)
        assertEquals("WARMUP:0", engine.emittedSamples.last().policyTag)
        engine.advanceSeconds(300)
        assertEquals("FAST:1", engine.emittedSamples.last().policyTag)
        engine.advanceSeconds(60)
        assertEquals("RECOVERY:1", engine.emittedSamples.last().policyTag)
        engine.advanceSeconds(120)
        assertEquals("FAST:2", engine.emittedSamples.last().policyTag)
        engine.advanceSeconds(60)
        assertEquals("RECOVERY:2", engine.emittedSamples.last().policyTag)
        engine.advanceSeconds(26 * 60 - 550 - 5)
        assertEquals("COOLDOWN:0", engine.emittedSamples.last().policyTag)
        engine.advanceSeconds(5)
        assertEquals("AFTER", engine.emittedSamples.last().policyTag)
    }

    @Test
    fun `쿨다운이 끝나면 마쳤어요 1회, 자동 종료 없이 기록이 이어지고 그 시간은 쿨다운에 넣지 않는다`() {
        val engine = engine()
        engine.runPlanned(26 * 60)
        assertEquals(IntervalPhrases.DONE, engine.keys().last())
        assertNull(engine.last().view)
        assertNull(engine.last().wakeAtMovingMs)
        assertEquals(emptySet<PaceCue>(), engine.last().paceCues)

        engine.advanceSeconds(5 * 60)
        assertEquals(1, engine.keys().count { it == IntervalPhrases.DONE })
        assertTrue(engine.decisions.none { it.finish != null })
        assertEquals("AFTER", engine.emittedSamples.last().policyTag)

        val tracking = engine.finish().tracking
        val intervals = requireNotNull(tracking.intervals)
        assertEquals(14, intervals.size)
        val cooldown = intervals.last()
        assertEquals(180_000L, cooldown.movingMs)
        assertEquals(t0.plusSeconds(26 * 60L), cooldown.endedAt)
        assertEquals(31 * 60_000L, tracking.movingMs)
    }

    @Test
    fun `끝까지 달리면 구간 실제 값과 요약을 채우고 tracking completed에 같은 값`() {
        val engine = engine()
        engine.runPlanned(26 * 60)
        val tracking = engine.finish().tracking
        val intervals = requireNotNull(tracking.intervals)
        intervals.forEachIndexed { i, interval ->
            assertEquals(plan.segments[i].kind, interval.kind)
            assertEquals(t0.plusMillis(starts[i]), interval.startedAt, "구간 $i 시작")
            assertEquals(t0.plusMillis(starts[i + 1]), interval.endedAt, "구간 $i 끝")
            assertEquals(plan.segments[i].plannedMs, interval.movingMs)
            assertFalse(interval.excluded)
        }
        val fast = intervals.filter { it.kind == SegmentKind.FAST }
        val recovery = intervals.filter { it.kind == SegmentKind.RECOVERY }
        assertTrue(fast.all { it.inRangeTimeRatio == 1.0 }, fast.map { it.inRangeTimeRatio }.toString())
        assertTrue(recovery.all { it.inRangeTimeRatio == 1.0 })
        assertEquals(400.0, fast.first().averagePaceSecPerKm!!, 1e-6)
        assertNull(intervals.first().inRangeTimeRatio)

        val summary = requireNotNull(tracking.intervalSummary)
        assertEquals(12, summary.finishedWorkSegments)
        assertEquals(true, summary.completed)
        assertEquals(true, summary.passed)
        assertEquals(1.0, summary.fastAverageRatio)
        assertEquals(plan.ruleVersion, summary.ruleVersion)
        assertEquals(summary.completed, tracking.completed)
    }

    @Test
    fun `빠른 구간 도중 끝내면 그 구간은 UNFINISHED, 남은 구간은 계획 그대로`() {
        val engine = engine()
        engine.runPlanned(330)
        val tracking = engine.finish().tracking
        val intervals = requireNotNull(tracking.intervals)
        assertEquals(plan.segments[0].plannedMs, intervals[0].movingMs)
        val fast = intervals[1]
        assertEquals(30_000L, fast.movingMs)
        assertEquals(t0.plusSeconds(330), fast.endedAt)
        assertTrue(fast.excluded)
        assertEquals(ExcludedReason.UNFINISHED, fast.excludedReason)
        assertNull(fast.inRangeTimeRatio)
        intervals.drop(2).forEachIndexed { i, interval ->
            assertEquals(plan.segments[i + 2].toPlannedInterval(), interval)
        }
        val summary = tracking.intervalSummary!!
        assertEquals(0, summary.finishedWorkSegments)
        assertEquals(false, summary.completed)
        assertNull(summary.passed)
        assertEquals(false, tracking.completed)
    }

    private companion object {
        const val FAST_SPEED = 1_000.0 / 400
        const val EASY_SPEED = 1_000.0 / 480
    }
}
