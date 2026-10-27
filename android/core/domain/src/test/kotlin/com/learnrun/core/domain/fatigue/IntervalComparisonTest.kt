package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.fatigue.detect.FatigueCauses
import com.learnrun.core.domain.fatigue.input.RecordFrameSource
import com.learnrun.core.domain.interval.ActiveSegment
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// 인터벌 비교(FR-011, research 8절). FAST끼리·RECOVERY끼리만 비교하고 전환 앞뒤 15초·WARMUP·COOLDOWN은 판정하지 않는다.
class IntervalComparisonTest {
    private fun contextOf(run: RunRecord) =
        FatigueContext(run.id, run.kind, run.mode, run.startedAt, Experience.CURRENT, null, null, null, null)

    /**
     * 달리는 중처럼 007 `IntervalSegmentsReader.current` 값을 순서대로 넣는다. 구간이 바뀐 뒤 처음 오는 프레임 전에 [ActiveSegment]를 받는다.
     * 쿨다운이 끝나면 current는 null이다.
     */
    private fun live(run: RunRecord): FatigueEngine {
        val current =
            run.tracking.intervals!!.sortedBy { it.startedAt }.map {
                ActiveSegment(index = it.index, kind = it.kind, startedAt = it.startedAt!!, targetPace = it.targetPace)
            }
        val end = run.tracking.intervals!!.maxOf { it.endedAt!! }
        val pending = current.toMutableList()
        var finished = false
        val engine = FatigueEngine(contextOf(run), SeededIdGenerator(FatigueScenarios.SEED))
        RecordFrameSource.frames(run).forEach { frame ->
            while (pending.isNotEmpty() && !pending.first().startedAt.isAfter(frame.at)) {
                val segment = pending.removeAt(0)
                engine.onSegment(segment.kind, segment.startedAt)
            }
            if (!finished && !end.isAfter(frame.at)) {
                engine.onSegment(null, end)
                finished = true
            }
            engine.step(frame)
        }
        return engine
    }

    @Test
    fun `001 INTERVAL 기록은 의도한 페이스 변화라 신호가 없다`() {
        val run =
            SampleRunGenerator
                .generate(SampleScenario.INTERVAL, FatigueScenarios.SEED, FatigueScenarios.clock(), FatigueScenarios.OWNER)
                .runs
                .first { it.tracking.intervals != null && !it.inProgress }

        assertTrue(FatigueEngine.replay(run, contextOf(run)).signals.isEmpty())
        assertTrue(live(run).signals.isEmpty())
    }

    @Test
    fun `FAST와 RECOVERY 페이스가 크게 달라도 같은 종류끼리만 비교해 신호가 없다`() {
        val run = FatigueScenarios.longInterval().run

        val engine = FatigueEngine.replay(run, contextOf(run))

        assertTrue(engine.signals.isEmpty())
        assertEquals(300.0, engine.laneBaseline(IntervalKind.FAST)!!.paceSecPerKm, 1.0)
        assertEquals(420.0, engine.laneBaseline(IntervalKind.RECOVERY)!!.paceSecPerKm, 1.0)
        assertNull(engine.laneBaseline(IntervalKind.WARMUP))
        assertNull(engine.laneBaseline(IntervalKind.COOLDOWN))
    }

    @Test
    fun `마지막 회복 구간이 앞 회복 구간보다 지치면 신호가 열리고 실시간 입력과 결과가 같다`() {
        val run = FatigueScenarios.longInterval(slowLastRecovery = true).run
        val lastRecovery = run.tracking.intervals!!.last { it.kind == IntervalKind.RECOVERY }

        val replayed = FatigueEngine.replay(run, contextOf(run)).signals
        val signal = replayed.single()

        assertEquals(listOf(FatigueCauses.CADENCE_DROP, FatigueCauses.PACE_SLOWDOWN), signal.causes)
        // 전환 뒤 15초를 빼야 하므로 구간 시작 다음 1분 창부터 본다.
        assertEquals(lastRecovery.startedAt!!.plusSeconds(60), signal.startedAt)
        assertNotNull(signal.evidence["paceRatio"])
        // 구간 하나 안에서만 이어 보므로 그 회복 구간의 마지막 판정 창 끝(구간 끝 1분 전)에 닫힌다.
        assertEquals(lastRecovery.startedAt!!.plusSeconds(180), signal.endedAt)
        val liveSignal = live(run).signals.single()
        assertEquals(signal.copy(id = liveSignal.id), liveSignal)
    }

    @Test
    fun `떨어진 같은 종류 구간을 이어 붙이지 않는다`() {
        val run = FatigueScenarios.shortRepInterval().run

        // 뒤 두 FAST가 각각 1분씩 지쳤지만, 구간마다 끊어서 보므로 2분이 차지 않는다.
        assertTrue(FatigueEngine.replay(run, contextOf(run)).signals.isEmpty())
        assertTrue(live(run).signals.isEmpty())
    }
}
