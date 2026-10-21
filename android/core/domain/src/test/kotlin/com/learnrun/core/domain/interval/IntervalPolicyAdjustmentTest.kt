package com.learnrun.core.domain.interval

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.tracking.GuidanceSource
import com.learnrun.core.domain.tracking.PolicyDecision
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.tracking.FakeRunEngine
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T030: 008 신호로 다음 빠른 구간을 늦추고(FR-024), 과강도면 바로 회복으로 바꾸며(FR-025),
// 조정 2회 뒤에는 종료만 제안한다(FR-026). 구간 번호는 plan.segments 순번이다(1·3·5…가 빠른 구간 1·2·3).
class IntervalPolicyAdjustmentTest {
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

    // 빠른 구간 목표 6:30~7:00에 20초/km를 한 번 더한 6:50~7:20.
    private val easierOnce = PaceRange(410.0, 440.0)
    private val easierTwice = PaceRange(430.0, 460.0)

    private fun engine() = FakeRunEngine(start, RunKind.INTERVAL, IntervalPolicy, plan).also { it.begin() }

    private fun FakeRunEngine.last(): PolicyDecision = decisions.last()

    private fun FakeRunEngine.view(): IntervalView = last().view as IntervalView

    private fun FakeRunEngine.keys(): List<String> = voiceRequests.map { it.phraseKey }

    private fun FakeRunEngine.state(): IntervalRunState = last().state as IntervalRunState

    // 지금 이동 시간(초). Fake는 자동 일시정지를 끄면 경과와 이동이 같다.
    private fun FakeRunEngine.runTo(seconds: Long) {
        val now = ((decisions.lastOrNull()?.state as? IntervalRunState)?.lastMovingMs ?: 0) / 1_000
        advanceSeconds((seconds - now).toInt())
    }

    private fun startSec(index: Int): Long = IntervalSamples.segmentStartMs(index) / 1_000

    @Test
    fun `빠른 구간 2 중 피로면 구간 2는 그대로, 구간 3부터 6분50초~7분20초`() {
        val engine = engine()
        engine.runTo(startSec(3) + 10)
        engine.signal(IntervalSamples.fatigue(engine.state().lastMovingMs))

        assertEquals(IntervalPhrases.ADJUST_EASIER, engine.keys().last())
        assertEquals(GuidanceSource.INTERVAL, engine.voiceRequests.last().source)
        assertEquals(IntervalSamples.FAST_PACE, engine.last().targetPace)
        assertFalse(engine.view().adjusted)
        assertEquals(20, engine.state().progress.paceOffsetSecPerKm)
        assertEquals(1, engine.state().progress.adjustmentCount)

        engine.runTo(startSec(5))
        assertEquals(SegmentKind.FAST, engine.view().kind)
        assertEquals(easierOnce, engine.last().targetPace)
        assertTrue(engine.view().adjusted)
        // 조정은 이후 빠른 구간에도 이어진다.
        engine.runTo(startSec(7))
        assertEquals(easierOnce, engine.last().targetPace)

        val intervals = requireNotNull(engine.finish().tracking.intervals)
        assertEquals(IntervalSamples.FAST_PACE, intervals[3].targetPace)
        assertFalse(intervals[3].adjusted)
        assertNull(intervals[3].originalTargetPace)
        listOf(5, 7).forEach { i ->
            assertEquals(easierOnce, intervals[i].targetPace)
            assertTrue(intervals[i].adjusted)
            assertEquals(IntervalSamples.FAST_PACE, intervals[i].originalTargetPace)
        }
        // 아직 시작하지 않은 구간은 계획 값 그대로다.
        assertFalse(intervals[9].adjusted)
    }

    @Test
    fun `빠른 구간 중 과강도면 그 자리에서 CUT하고 계획 길이 회복 구간을 시작한다`() {
        val engine = engine()
        engine.runTo(startSec(1) + 20)
        engine.signal(IntervalSamples.overload(engine.state().lastMovingMs))

        // 신호를 받은 결정에서 바로 바뀐다(다음 tick을 기다리지 않음).
        val view = engine.view()
        assertEquals(SegmentKind.RECOVERY, view.kind)
        assertEquals(plan.segments[2].plannedMs, view.remainingMs)
        assertEquals(2, view.segmentIndex)
        assertNull(engine.last().targetPace)
        val switch = engine.voiceRequests.last()
        assertEquals(IntervalPhrases.SWITCH_RECOVERY, switch.phraseKey)
        assertTrue(switch.interruptLower)
        assertEquals(SegmentStatus.CUT, engine.state().progress.segmentStatus[1])
        assertEquals(1, engine.state().progress.adjustmentCount)
        // 새 회복 구간 끝 10초 전에 예고하도록 바로 다시 예약한다.
        val cutAt = (startSec(1) + 20) * 1_000
        assertEquals(cutAt + plan.segments[2].plannedMs - IntervalRuleConfig.DEFAULT.preAnnounceMs, engine.last().wakeAtMovingMs)

        // 남은 반복은 그대로 이어 간다. 다음 빠른 구간은 회복 2분 뒤에 온다.
        engine.runTo(cutAt / 1_000 + 120)
        assertEquals(SegmentKind.FAST, engine.view().kind)
        assertEquals(3, engine.view().segmentIndex)
        assertEquals(IntervalSamples.FAST_PACE, engine.last().targetPace)
    }

    @Test
    fun `회복·워밍업·쿨다운 중 과강도는 구간을 바꾸지 않고 조정으로 세지 않는다`() {
        val engine = engine()
        engine.runTo(60)
        engine.signal(IntervalSamples.overload(60_000, seq = 1))
        engine.runTo(startSec(2) + 30)
        engine.signal(IntervalSamples.overload(engine.state().lastMovingMs, seq = 2))
        engine.runTo(startSec(13) + 30)
        engine.signal(IntervalSamples.overload(engine.state().lastMovingMs, seq = 3))

        assertEquals(SegmentKind.COOLDOWN, engine.view().kind)
        assertEquals(0, engine.state().progress.adjustmentCount)
        assertTrue(engine.keys().none { it == IntervalPhrases.SWITCH_RECOVERY })
        assertTrue(
            engine
                .state()
                .progress.segmentStatus
                .none { it == SegmentStatus.CUT },
        )
    }

    @Test
    fun `조정 2회 뒤 세 번째 피로는 목표를 바꾸지 않고 종료만 제안한다, 계속하면 기록이 이어진다`() {
        val engine = engine()
        engine.runTo(startSec(1) + 10)
        engine.signal(IntervalSamples.fatigue(engine.state().lastMovingMs, seq = 1))
        engine.runTo(startSec(3) + 10)
        engine.signal(IntervalSamples.fatigue(engine.state().lastMovingMs, seq = 2))
        assertEquals(2, engine.state().progress.adjustmentCount)
        assertEquals(40, engine.state().progress.paceOffsetSecPerKm)
        assertFalse(engine.last().suggestFinish)

        engine.runTo(startSec(5) + 10)
        assertEquals(easierTwice, engine.last().targetPace)
        engine.signal(IntervalSamples.fatigue(engine.state().lastMovingMs, seq = 3))

        assertEquals(IntervalPhrases.SUGGEST_FINISH, engine.keys().last())
        assertTrue(engine.keys().count { it == IntervalPhrases.ADJUST_EASIER } == 2)
        assertTrue(engine.last().suggestFinish)
        assertTrue(engine.view().finishSuggested)
        // 화면이 같은 제안인지 가리는 키. 정책 상태의 제안 시각과 같다.
        assertEquals(engine.state().finishSuggestedAt, engine.view().finishSuggestedAt)
        assertNotNull(engine.view().finishSuggestedAt)
        assertEquals(2, engine.state().progress.adjustmentCount)
        assertEquals(40, engine.state().progress.paceOffsetSecPerKm)

        // 이미 제안했으면 다시 말하지 않는다.
        val spoken = engine.voiceRequests.size
        engine.signal(IntervalSamples.fatigue(engine.state().lastMovingMs, seq = 4))
        assertEquals(spoken, engine.voiceRequests.size)

        // 종료하지 않고 계속하면 구간이 그대로 이어진다.
        engine.runTo(startSec(7))
        assertEquals(SegmentKind.FAST, engine.view().kind)
        assertEquals(easierTwice, engine.last().targetPace)
        assertTrue(engine.last().suggestFinish)
    }

    @Test
    fun `조정 2회 뒤 과강도는 횟수와 관계없이 회복으로 바꾸고 종료도 제안한다`() {
        val engine = engine()
        engine.runTo(startSec(1) + 10)
        engine.signal(IntervalSamples.fatigue(engine.state().lastMovingMs, seq = 1))
        engine.runTo(startSec(3) + 10)
        engine.signal(IntervalSamples.overload(engine.state().lastMovingMs, seq = 1))
        assertEquals(2, engine.state().progress.adjustmentCount)
        assertFalse(engine.last().suggestFinish)

        // 앞 과강도로 회복이 40초 당겨졌으니 빠른 구간 3은 회복 2분 뒤에 시작한다.
        engine.runTo(startSec(3) + 10 + 120 + 10)
        assertEquals(5, engine.view().segmentIndex)
        engine.signal(IntervalSamples.overload(engine.state().lastMovingMs, seq = 2))

        assertEquals(SegmentKind.RECOVERY, engine.view().kind)
        assertEquals(SegmentStatus.CUT, engine.state().progress.segmentStatus[5])
        assertEquals(listOf(IntervalPhrases.SWITCH_RECOVERY, IntervalPhrases.SUGGEST_FINISH), engine.keys().takeLast(2))
        assertTrue(engine.last().suggestFinish)
        assertEquals(3, engine.state().progress.adjustmentCount)
    }

    @Test
    fun `같은 신호 id가 두 번 와도 한 번만 반영한다`() {
        val engine = engine()
        engine.runTo(startSec(1) + 10)
        val signal = IntervalSamples.fatigue(engine.state().lastMovingMs)
        engine.signal(signal)
        engine.advanceSeconds(1)
        engine.signal(signal)

        assertEquals(1, engine.state().progress.adjustmentCount)
        assertEquals(20, engine.state().progress.paceOffsetSecPerKm)
        assertEquals(1, engine.keys().count { it == IntervalPhrases.ADJUST_EASIER })
        assertEquals(setOf(signal.id), engine.state().progress.handledSignalIds)
    }

    @Test
    fun `DRIFT는 무시한다`() {
        val engine = engine()
        engine.runTo(startSec(1) + 10)
        val before = engine.state()
        val spoken = engine.voiceRequests.size
        engine.signal(IntervalSamples.drift(engine.state().lastMovingMs))

        assertEquals(before, engine.state())
        assertEquals(spoken, engine.voiceRequests.size)
    }

    @Test
    fun `남은 빠른 구간이 없을 때 피로는 늦출 구간이 없어 조정으로 세지 않는다`() {
        val engine = engine()
        engine.runTo(startSec(11) + 10)
        engine.signal(IntervalSamples.fatigue(engine.state().lastMovingMs))

        assertEquals(0, engine.state().progress.adjustmentCount)
        assertEquals(0, engine.state().progress.paceOffsetSecPerKm)
        assertTrue(engine.keys().none { it == IntervalPhrases.ADJUST_EASIER })
    }
}
