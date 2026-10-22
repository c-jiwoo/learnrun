package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.fatigue.input.RecordFrameSource
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.fatigue.FatigueGapKind
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class FatigueEngineTest {
    private val steady = FatigueScenarios.steady().run

    private fun contextOf(run: RunRecord) =
        FatigueContext(
            runId = run.id,
            runKind = run.kind,
            mode = run.mode,
            startedAt = run.startedAt,
            experience = Experience.CURRENT,
            birthYear = null,
            checkIn = null,
            previousPerceivedExertion = null,
            previousStagePassed = null,
        )

    // 기준이 잡힌 뒤로 늘 참인 조건. 엔진 연결만 본다.
    private val alwaysOn =
        object : FatigueDetector {
            override val kind = FatigueSignalKind.FATIGUE

            override fun evaluate(tick: EngineTick) = DetectorResult(condition = true, requiredMs = 120_000L, causes = listOf("TEST"))
        }

    @Test
    fun `빈 detector로 재생하면 신호가 없고 기준은 8분에 잡힌다`() {
        val engine = FatigueEngine.replay(steady, contextOf(steady))

        assertTrue(engine.signals.isEmpty())
        assertNotNull(engine.baseline)
        assertEquals(360.0, engine.baseline!!.paceSecPerKm, 0.5)
        assertEquals(170.0, engine.baseline!!.cadenceSpm!!, 1e-9)
    }

    @Test
    fun `기준이 잡히기 전과 시작 3분 안에는 판정하지 않는다`() {
        val engine = FatigueEngine.replay(steady, contextOf(steady), listOf(alwaysOn))
        val signal = engine.signals.single()

        // 기준은 이동 8분에 잡히고, 그때부터 참이 2분 이어진 10분에 연다. 시작 시각은 참이 시작된 8분이다.
        assertEquals(steady.startedAt.plus(Duration.ofMinutes(8)), signal.startedAt)
        assertNull(signal.endedAt)
        assertEquals(listOf("TEST"), signal.causes)
        assertFalse(signal.sensitive)
        assertEquals(FatigueRuleSet.DEFAULT.version, signal.ruleVersion)
    }

    @Test
    fun `같은 기록을 두 번 재생하면 id·시각·근거가 같다`() {
        val first = FatigueEngine.replay(steady, contextOf(steady), listOf(alwaysOn)).signals
        val second = FatigueEngine.replay(steady, contextOf(steady), listOf(alwaysOn)).signals

        assertEquals(first, second)
        assertEquals(FatigueEngine.replayId(steady.id, FatigueSignalKind.FATIGUE, first.single().startedAt), first.single().id)
    }

    @Test
    fun `일시정지·멈춤 동안은 판정하지 않고 지속 시간도 늘지 않는다`() {
        val run =
            FatigueScenarios
                .build("PAUSED_MID") {
                    phase(minutes = 15.0, paceSecPerKm = 360.0, cadenceSpm = 170.0)
                    gap(atMinutes = 9.0, seconds = 120, kind = FatigueGapKind.AUTO_PAUSE)
                }.run
        val pauseStart =
            run.tracking.pauses
                .single()
                .startedAt
        val pauseEnd =
            run.tracking.pauses
                .single()
                .endedAt!!

        val signal = FatigueEngine.replay(run, contextOf(run), listOf(alwaysOn)).signals.single()
        val openedAt =
            RecordFrameSource
                .frames(run)
                .first { it.state == FrameState.RUNNING && it.movingMs >= 10 * 60_000L }
                .at

        // 참은 8분부터. 9분에 2분 쉬어도 이동 시간 10분(실제 시각 12분)에 열린다. 시작 시각은 쉬는 구간 밖이다.
        assertTrue(signal.startedAt.isBefore(pauseStart) || signal.startedAt.isAfter(pauseEnd))
        assertTrue(openedAt.isAfter(pauseEnd))
    }

    @Test
    fun `달리는 중 판정은 IdGenerator로 id를 만들고 종료 때 열린 신호를 닫는다`() {
        val ids = SeededIdGenerator(FatigueScenarios.SEED)
        val expected = SeededIdGenerator(FatigueScenarios.SEED).newId()
        val engine = FatigueEngine(contextOf(steady), ids, listOf(alwaysOn))
        val opened = RecordFrameSource.frames(steady).flatMap { engine.step(it).opened }

        assertEquals(expected, opened.single().id)
        val closed = engine.finish(steady.endedAt!!)
        assertEquals(steady.endedAt, closed.single().endedAt)
        assertEquals(steady.endedAt, engine.signals.single().endedAt)
    }
}
