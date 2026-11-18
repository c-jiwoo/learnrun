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
        val engine = FatigueEngine.replay(steady, contextOf(steady), emptyList())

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
                    gap(atMinutes = 9.0, seconds = 120, kind = FatigueGapKind.MANUAL_PAUSE)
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

    // 창 시작 이동 시간이 [from, to) 안일 때만 참인 조건.
    private fun between(
        kind: FatigueSignalKind,
        from: Long,
        to: Long,
    ) = object : FatigueDetector {
        override val kind = kind

        override fun evaluate(tick: EngineTick) =
            DetectorResult(condition = tick.window.startMovingMs in from until to, requiredMs = 120_000L)
    }

    @Test
    fun `조건이 60초 이상 풀리면 닫고 endedAt은 풀리기 시작한 시각이다`() {
        val engine = FatigueEngine.replay(steady, contextOf(steady), listOf(between(FatigueSignalKind.FATIGUE, 0, 12 * 60_000L)))
        val signal = engine.signals.single()

        assertEquals(steady.startedAt.plus(Duration.ofMinutes(8)), signal.startedAt)
        assertEquals(steady.startedAt.plus(Duration.ofMinutes(12)), signal.endedAt)
    }

    @Test
    fun `detector가 여럿이면 신호를 따로 열고 닫는다`() {
        val detectors =
            listOf(
                alwaysOn,
                between(FatigueSignalKind.OVERLOAD, 9 * 60_000L, 13 * 60_000L),
                between(FatigueSignalKind.DRIFT, 15 * 60_000L, 20 * 60_000L),
            )

        val signals = FatigueEngine.replay(steady, contextOf(steady), detectors).signals

        assertEquals(3, signals.size)
        val (first, overload, later) = signals
        assertEquals(FatigueSignalKind.FATIGUE, first.kind)
        assertEquals(steady.startedAt.plus(Duration.ofMinutes(8)), first.startedAt)
        assertNull(first.endedAt)
        assertEquals(FatigueSignalKind.OVERLOAD, overload.kind)
        assertEquals(steady.startedAt.plus(Duration.ofMinutes(9)), overload.startedAt)
        assertEquals(steady.startedAt.plus(Duration.ofMinutes(13)), overload.endedAt)
        assertEquals(FatigueSignalKind.DRIFT, later.kind)
        assertEquals(steady.startedAt.plus(Duration.ofMinutes(15)), later.startedAt)
        assertEquals(steady.startedAt.plus(Duration.ofMinutes(20)), later.endedAt)
        assertEquals(3, signals.map { it.id }.toSet().size)
    }

    @Test
    fun `dropped·신호 끊김 프레임은 판정하지 않고 지속 시간에도 넣지 않는다`() {
        val frames = RecordFrameSource.frames(steady)
        // 이동 8:30~9:30은 샘플 버림, 9:30~10:00은 신호 끊김. 판정한 시간은 그만큼 늦게 2분이 찬다.
        val broken =
            frames.map {
                when (it.movingMs) {
                    in 8 * 60_000L + 30_000L + 1..9 * 60_000L + 30_000L -> it.copy(dropped = true)
                    in 9 * 60_000L + 30_000L + 1..10 * 60_000L -> it.copy(state = FrameState.SIGNAL_LOST)
                    else -> it
                }
            }
        val engine = FatigueEngine(contextOf(steady), SeededIdGenerator(1), listOf(alwaysOn))

        val openedAt = broken.first { engine.step(it).opened.isNotEmpty() }

        // 8~10분 창은 버림·끊김이 있어 판정하지 않는다. 10분부터 판정한 2분이 차는 12분 창 끝에 열리고(급변 걸러내기로 30초 늦게),
        // 시작 시각은 판정을 다시 시작한 10분이다.
        assertEquals(12 * 60_000L + 30_000L, openedAt.movingMs)
        assertEquals(steady.startedAt.plus(Duration.ofMinutes(10)), engine.signals.single().startedAt)
    }

    @Test
    fun `같은 종류 신호가 열려 있으면 새로 열지 않고 원인을 더한 뒤 마지막 원인이 풀릴 때 닫는다`() {
        fun tagged(
            cause: String,
            from: Long,
            to: Long,
        ) = object : FatigueDetector {
            override val kind = FatigueSignalKind.FATIGUE

            override fun evaluate(tick: EngineTick) =
                DetectorResult(condition = tick.window.startMovingMs in from until to, requiredMs = 120_000L, causes = listOf(cause))
        }
        // A는 10~14분, B는 13~18분. B는 A가 열려 있을 때 참이 되어 A 신호에 붙는다.
        val detectors = listOf(tagged("PACE_UNSTABLE", 13 * 60_000L, 18 * 60_000L), tagged("CADENCE_DROP", 10 * 60_000L, 14 * 60_000L))

        val signal = FatigueEngine.replay(steady, contextOf(steady), detectors).signals.single()

        assertEquals(steady.startedAt.plus(Duration.ofMinutes(10)), signal.startedAt)
        assertEquals(steady.startedAt.plus(Duration.ofMinutes(18)), signal.endedAt)
        assertEquals(listOf("CADENCE_DROP", "PACE_UNSTABLE"), signal.causes)
    }
}
