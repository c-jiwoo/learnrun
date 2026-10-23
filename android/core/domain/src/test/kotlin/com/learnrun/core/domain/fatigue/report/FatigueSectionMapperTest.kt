package com.learnrun.core.domain.fatigue.report

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.FatigueEngine
import com.learnrun.core.domain.fatigue.finalize.FatigueFinalCalculator
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueNotEvaluatedReason
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.fixtures.fatigue.FatigueGapKind
import com.learnrun.core.fixtures.fatigue.FatigueScenario
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal fun finalized(scenario: FatigueScenario): RunRecord {
    val result =
        FatigueFinalCalculator.calculate(
            scenario.run,
            FatigueEngine.replay(scenario.run, scenario.context()).signals,
            scenario.context(),
            FatigueScenarios.CLOCK_AT,
        )
    return scenario.run.copy(tracking = scenario.run.tracking.copy(fatigueSignals = result.signals, fatigueEvaluation = result.evaluation))
}

class FatigueSectionMapperTest {
    @Test
    fun `15분 피로의 시작과 같은 근거를 섹션과 고칠 점에 보여준다`() {
        val run = finalized(FatigueScenarios.cadenceDrop15Min())
        val model = FatigueSectionMapper.map(run, run.tracking.fatigueEvaluation)
        assertEquals(FatigueSectionState.HAS_SIGNAL, model.state)
        assertEquals("15분부터 케이던스가 떨어졌어요(초반 172 → 후반 160 SPM)", model.firstSignal!!.text)
        assertEquals("15분부터 케이던스가 떨어졌어요", model.improvementHint!!.text)
        assertEquals(FatigueSignalKind.FATIGUE, model.improvementHint.kind)
        assertEquals(model.firstSignal.numbers, model.improvementHint.numbers)
        assertEquals(
            run.tracking.fatigueSignals
                .first { it.kind == FatigueSignalKind.FATIGUE }
                .evidence,
            model.firstSignal.numbers,
        )
        assertNull(model.heartRate)
        assertEquals(run.tracking.fatigueEvaluation!!.ruleVersion, model.ruleVersion)
    }

    @Test
    fun `과강도가 먼저 있어도 첫 피로를 고르고 목록 순서에 의존하지 않는다`() {
        val run = finalized(FatigueScenarios.cadenceDrop15Min())
        val fatigue = run.tracking.fatigueSignals.first { it.kind == FatigueSignalKind.FATIGUE }
        val overload =
            fatigue.copy(
                kind = FatigueSignalKind.OVERLOAD,
                startedAt = run.startedAt.plusSeconds(600),
                causes = listOf("HR_OVER_LIMIT"),
            )
        val model =
            FatigueSectionMapper.map(
                run.copy(tracking = run.tracking.copy(fatigueSignals = listOf(overload, fatigue))),
                run.tracking.fatigueEvaluation,
            )
        assertEquals(15, model.firstSignal!!.startedMinute)
        assertNotNull(model.improvementHint)
    }

    @Test
    fun `피로가 없으면 첫 과강도를 쓰고 고칠 점은 만들지 않는다`() {
        val run = finalized(FatigueScenarios.highHeartRate())
        val model = FatigueSectionMapper.map(run, run.tracking.fatigueEvaluation)
        assertEquals(FatigueSectionState.HAS_SIGNAL, model.state)
        assertTrue(model.firstSignal!!.text.endsWith("심박이 올라갔어요"))
        assertNull(model.improvementHint)
    }

    @Test
    fun `심박 요약의 디커플링과 과강도 3분을 그대로 보여준다`() {
        val run = finalized(FatigueScenarios.hrDrift())
        val evaluation = run.tracking.fatigueEvaluation!!.copy(overloadTotalMs = 180_000)
        val model = FatigueSectionMapper.map(run, evaluation)
        assertEquals(evaluation.decouplingPct, model.heartRate!!.decouplingPct)
        assertEquals(180_000L, model.heartRate.overloadTotalMs)
        assertEquals("심박이 올라갔어요", model.heartRate.text)
    }

    @Test
    fun `신호 없는 기록은 없음 문구를 보여준다`() {
        val run = finalized(FatigueScenarios.steady())
        val model = FatigueSectionMapper.map(run, run.tracking.fatigueEvaluation)
        assertEquals(FatigueSectionState.NO_SIGNAL, model.state)
        assertEquals("이번엔 피로 신호가 없었어요", model.noSignalText)
        assertNull(model.firstSignal)
        assertNull(model.improvementHint)
    }

    @Test
    fun `미판정은 저장된 신호가 있어도 목록과 고칠 점을 숨긴다`() {
        val short = finalized(FatigueScenarios.short9Min())
        val signal = finalized(FatigueScenarios.cadenceDrop15Min()).tracking.fatigueSignals.first()
        val model =
            FatigueSectionMapper.map(
                short.copy(tracking = short.tracking.copy(fatigueSignals = listOf(signal))),
                short.tracking.fatigueEvaluation,
            )
        assertEquals(FatigueSectionState.NOT_EVALUATED, model.state)
        assertEquals("판정할 만큼 길지 않았어요", model.notEvaluatedText)
        assertNull(model.firstSignal)
        assertNull(model.improvementHint)
        assertNull(model.heartRate)
    }

    @Test
    fun `페이스 정보 없는 미판정은 길이 부족과 구분한다`() {
        val run = finalized(FatigueScenarios.steady())
        val model =
            FatigueSectionMapper.map(
                run,
                run.tracking.fatigueEvaluation!!.copy(
                    evaluated = false,
                    notEvaluatedReason = FatigueNotEvaluatedReason.NO_PACE_DATA,
                ),
            )
        assertEquals(FatigueSectionState.NOT_EVALUATED, model.state)
        assertEquals("페이스 정보가 부족해 판정하지 못했어요", model.notEvaluatedText)
    }

    @Test
    fun `아직 종료 판정이 없는 워치 기록은 대기 상태다`() {
        val run = FatigueScenarios.watchOnly().run.copy(mode = RunMode.WATCH)
        assertEquals(FatigueSectionState.PENDING, FatigueSectionMapper.map(run, null).state)
    }

    @Test
    fun `심박 없는 모든 휴대폰 표본은 심박 요약이 없다`() {
        listOf(
            FatigueScenarios.steady(),
            FatigueScenarios.cadenceDrop15Min(),
            FatigueScenarios.paceUnstable(),
            FatigueScenarios.autoPause30s(),
            FatigueScenarios.stopped40s(),
            FatigueScenarios.earlySpike(),
            FatigueScenarios.gpsSpike10s(),
            FatigueScenarios.sensitiveCheckIn(),
            FatigueScenarios.noCadenceSlowdown(),
            FatigueScenarios.noElevation(),
            FatigueScenarios.short9Min(),
            FatigueScenarios.longInterval(),
            FatigueScenarios.shortRepInterval(),
        ).forEach { scenario ->
            val run = finalized(scenario)
            assertNull(FatigueSectionMapper.map(run, run.tracking.fatigueEvaluation).heartRate, scenario.name)
        }
    }

    @Test
    fun `심박을 비교할 수 없으면 안정적이었다고 단정하지 않는다`() {
        val run = finalized(FatigueScenarios.hrDrift())
        val model =
            FatigueSectionMapper.map(
                run,
                run.tracking.fatigueEvaluation!!.copy(driftDetected = null, decouplingPct = null, overloadTotalMs = 0),
            )
        assertEquals("심박을 충분히 비교하지 못했어요", model.heartRate!!.text)
    }

    @Test
    fun `과강도와 드리프트가 없으면 안정 문구다`() {
        val run = finalized(FatigueScenarios.hrDrift())
        val model = FatigueSectionMapper.map(run, run.tracking.fatigueEvaluation!!.copy(driftDetected = false, overloadTotalMs = 0))
        assertEquals("심박이 안정적이었어요", model.heartRate!!.text)
    }

    @Test
    fun `매핑은 저장된 숫자를 쓰고 원시 표본을 다시 판정하지 않는다`() {
        val run = finalized(FatigueScenarios.cadenceDrop15Min())
        val changed = run.copy(tracking = run.tracking.copy(cadenceSamples = emptyList(), routePoints = emptyList()))
        assertEquals(
            FatigueSectionMapper.map(run, run.tracking.fatigueEvaluation),
            FatigueSectionMapper.map(changed, run.tracking.fatigueEvaluation),
        )
    }

    @Test
    fun `겹친 정지와 일시정지는 합쳐 빼고 이동 분을 내린다`() {
        val run = finalized(FatigueScenarios.cadenceDrop15Min())
        val start = run.startedAt
        val signal =
            run.tracking.fatigueSignals
                .first()
                .copy(startedAt = start.plusSeconds(945))
        val tracking =
            run.tracking.copy(
                fatigueSignals = listOf(signal),
                pauses =
                    listOf(
                        com.learnrun.core.domain.model.run.Pause(
                            start.plusSeconds(300),
                            start.plusSeconds(360),
                            com.learnrun.core.domain.model.run.PauseKind.MANUAL,
                        ),
                    ),
                segments =
                    listOf(
                        com.learnrun.core.domain.model.run.TrackSegment(
                            0,
                            com.learnrun.core.domain.model.run.TrackSegmentKind.STOPPED_EXCLUDED,
                            start.plusSeconds(330),
                            start.plusSeconds(390),
                            null,
                            null,
                            false,
                        ),
                    ),
            )
        val model = FatigueSectionMapper.map(run.copy(tracking = tracking), tracking.fatigueEvaluation)
        assertEquals(14, model.firstSignal!!.startedMinute)
        assertEquals(model.improvementHint, FatigueSectionMapper.improvementHint(tracking, tracking.fatigueEvaluation, run.startedAt))
    }

    @Test
    fun `원인 우선순위와 페이스 분초 반올림을 따른다`() {
        val run = finalized(FatigueScenarios.cadenceDrop15Min())
        val signal =
            run.tracking.fatigueSignals.first().copy(
                causes = listOf("PACE_UNSTABLE", "PACE_SLOWDOWN"),
                evidence = mapOf("baselineGapPaceSecPerKm" to 359.6, "laterGapPaceSecPerKm" to 402.6),
            )
        val model =
            FatigueSectionMapper.map(
                run.copy(tracking = run.tracking.copy(fatigueSignals = listOf(signal))),
                run.tracking.fatigueEvaluation,
            )
        assertEquals("15분부터 페이스가 느려졌어요(초반 6:00 → 후반 6:43 /km)", model.firstSignal!!.text)
        assertEquals("PACE_SLOWDOWN", model.improvementHint!!.primaryCause)
    }

    @Test
    fun `후반 근거가 없으면 임의의 숫자를 만들지 않는다`() {
        val run = finalized(FatigueScenarios.cadenceDrop15Min())
        val signal =
            run.tracking.fatigueSignals
                .first()
                .copy(evidence = emptyMap())
        val model =
            FatigueSectionMapper.map(
                run.copy(tracking = run.tracking.copy(fatigueSignals = listOf(signal))),
                run.tracking.fatigueEvaluation,
            )
        assertEquals("15분부터 케이던스가 떨어졌어요", model.firstSignal!!.text)
        assertTrue(model.firstSignal.numbers.isEmpty())
    }

    @Test
    fun `같은 종류 신호는 저장 순서와 관계없이 가장 이른 것을 쓴다`() {
        val run = finalized(FatigueScenarios.cadenceDrop15Min())
        val first = run.tracking.fatigueSignals.first()
        val later = first.copy(startedAt = first.startedAt.plusSeconds(120))
        val model =
            FatigueSectionMapper.map(
                run.copy(tracking = run.tracking.copy(fatigueSignals = listOf(later, first))),
                run.tracking.fatigueEvaluation,
            )
        assertEquals(15, model.firstSignal!!.startedMinute)
    }

    @Test
    fun `일시정지 기록의 경과 시간이 달라도 섹션과 고칠 점은 실제 시작 시각을 쓴다`() {
        val scenario =
            FatigueScenarios.build("CLOCK_OFFSET_WITH_PAUSE") {
                phase(15.0, 360.0, 172.0)
                phase(3.0, 403.2, 160.0)
                phase(12.0, 360.0, 172.0)
                gap(5.0, 60, FatigueGapKind.MANUAL_PAUSE)
            }
        val original = finalized(scenario)
        for (delta in listOf(-60_000L, 0L, 60_000L)) {
            val run = original.copy(tracking = original.tracking.copy(elapsedMs = original.tracking.elapsedMs + delta))
            assertTrue(run.validate() is DomainResult.Success)
            assertEquals(1, run.tracking.pauses.size)
            val model = FatigueSectionMapper.map(run, run.tracking.fatigueEvaluation)
            val hint = FatigueSectionMapper.improvementHint(run.tracking, run.tracking.fatigueEvaluation, run.startedAt)!!
            assertEquals(15, model.firstSignal!!.startedMinute)
            assertEquals(15, hint.startedMinute, "elapsedMs 차이=$delta")
            assertEquals(model.improvementHint, hint)
        }
    }
}
