package com.learnrun.core.simulator.control

import com.learnrun.core.simulator.control.RunnerControl.Status
import com.learnrun.core.simulator.input.InputChannel
import com.learnrun.core.simulator.input.InputGenerator
import com.learnrun.core.simulator.input.InputValue
import com.learnrun.core.simulator.scenario.BatteryTarget
import com.learnrun.core.simulator.scenario.EventPayload
import com.learnrun.core.simulator.scenario.Movement
import com.learnrun.core.simulator.scenario.OverrideField
import com.learnrun.core.simulator.scenario.RunAction
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioFixtures
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioParser
import com.learnrun.core.simulator.scenario.ScheduledEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T056: 실시간 조작은 다음 입력 경계에 반영되고, 정지 중 명령은 QUEUED로 받아 재개 직후 접수 순서대로 적용한다.
class RunnerControlTest {
    private val base: Scenario = (ScenarioParser.parse(ScenarioFixtures.valid().toString()) as ScenarioParseResult.Valid).scenario
    private val scenario =
        base.copy(
            endAtMs = 120_000,
            runner = base.runner.copy(fatigueCurve = base.runner.fatigueCurve.copy(enabled = false)),
            events = listOf(ScheduledEvent("finish", 120_000, 0, null, EventPayload.RunCommand(RunAction.FINISH))),
        )
    private val generator = InputGenerator(scenario, watchEnabled = true)
    private val control = RunnerControl(scenario, generator)

    private fun stepTo(atMs: Long) {
        while ((generator.nextTickMs() ?: Long.MAX_VALUE) <= atMs) generator.step()
    }

    private fun watchAt(atMs: Long): InputValue.Watch? {
        val ticks = generateSequence { generator.step() }.takeWhile { it.atMs <= atMs }.toList()
        return ticks
            .last()
            .envelopes
            .firstOrNull { it.channel == InputChannel.WATCH }
            ?.value as? InputValue.Watch
    }

    @Test
    fun `지정 명령은 다음 입력 경계에 반영된다`() {
        stepTo(10_000)

        val result = control.submit(ControlCommand.Override(OverrideField.HEART_RATE, 175.0))

        assertEquals(Status.APPLIED, result.status)
        assertEquals(11_000L, result.appliedAtMs)
        assertEquals(175.0, watchAt(11_000)?.heartRateBpm)
    }

    @Test
    fun `자동 복귀는 그 시각의 곡선 값으로 돌아간다`() {
        stepTo(5_000)
        control.submit(ControlCommand.Override(OverrideField.HEART_RATE, 175.0))
        stepTo(10_000)

        control.submit(ControlCommand.Override(OverrideField.HEART_RATE, null))

        assertEquals(scenario.runner.baseHeartRateBpm, watchAt(11_000)?.heartRateBpm)
    }

    @Test
    fun `피로 곡선과 이동 상태도 다음 경계부터 적용한다`() {
        stepTo(20_000)
        val curve = scenario.runner.fatigueCurve.copy(enabled = true, startAtMs = 30_000, durationMs = 30_000, endHeartRateBpm = 180.0)

        assertEquals(Status.APPLIED, control.submit(ControlCommand.Fatigue(curve)).status)
        assertEquals(
            Status.APPLIED,
            control.submit(ControlCommand.MovementChange(Movement.WALK, walkPaceSecPerKm = 800.0, walkCadenceSpm = null)).status,
        )

        // 같은 경계의 두 명령은 접수 순서대로 order가 붙는다.
        val applied = control.applied.map { it.event }
        assertEquals(listOf(21_000L, 21_000L), applied.map { it.atMs })
        assertEquals(listOf(0, 1), applied.map { it.order })
        assertEquals(165.0, watchAt(45_000)?.heartRateBpm)
        assertEquals(Movement.WALK, generator.runner.movement)
    }

    @Test
    fun `같은 시각에 이미 예약된 이벤트가 있으면 그 뒤 order를 쓴다`() {
        stepTo(119_000)

        // 다음 경계 120초에는 저장된 종료 명령(order 0)이 있어 그 뒤 order로 붙는다.
        val result = control.submit(ControlCommand.Override(OverrideField.PACE, 300.0))

        assertEquals(Status.APPLIED, result.status)
        assertEquals(120_000L to 1, result.appliedAtMs to result.appliedOrder)
    }

    @Test
    fun `정지 중 명령은 QUEUED로 받고 재개 직후 접수 순서대로 적용한다`() {
        stepTo(30_000)
        control.paused = true

        val first = control.submit(ControlCommand.Override(OverrideField.HEART_RATE, 170.0))
        val second = control.submit(ControlCommand.MovementChange(Movement.STOP, null, null))
        val third = control.submit(ControlCommand.Override(OverrideField.HEART_RATE, 172.0))

        assertEquals(listOf(Status.QUEUED, Status.QUEUED, Status.QUEUED), listOf(first, second, third).map { it.status })
        assertEquals(listOf(1L, 2L, 3L), listOf(first, second, third).map { it.receivedOrdinal })
        assertNull(first.appliedAtMs)
        assertTrue(control.applied.isEmpty())

        val resumed = control.resume()

        assertEquals(listOf(1L, 2L, 3L), resumed.map { it.receivedOrdinal })
        assertTrue(resumed.all { it.status == Status.APPLIED })
        assertEquals(listOf(31_000L to 0, 31_000L to 1, 31_000L to 2), resumed.map { it.appliedAtMs to it.appliedOrder })
        assertEquals(172.0, watchAt(31_000)?.heartRateBpm)
        assertEquals(Movement.STOP, generator.runner.movement)
    }

    @Test
    fun `잘못된 명령은 정지 중이어도 바로 항목별 이유로 거절한다`() {
        stepTo(10_000)
        control.paused = true

        val result = control.submit(ControlCommand.Override(OverrideField.HEART_RATE, 250.0))

        assertEquals(Status.REJECTED, result.status)
        assertEquals(listOf(ControlErrorCode.OUT_OF_RANGE), result.errors.map { it.code })
        assertEquals("$.payload.value", result.errors.single().path)
        assertTrue(control.resume().isEmpty())
    }

    @Test
    fun `장애 명령은 즉시 또는 미래로 예약하고 과거·끝 이후·모르는 끊김은 거절한다`() {
        stepTo(10_000)

        val now = control.submit(ControlCommand.Outage(OutageKind.GPS, "tunnel", atMs = null, durationMs = 5_000))
        val later = control.submit(ControlCommand.Battery(BatteryTarget.WATCH, 0, atMs = 60_000, durationMs = null))
        val past = control.submit(ControlCommand.Battery(BatteryTarget.PHONE, 10, atMs = 5_000, durationMs = null))
        val beyond = control.submit(ControlCommand.Outage(OutageKind.WATCH, "w", atMs = 110_000, durationMs = 20_000))
        val unknown = control.submit(ControlCommand.Restore("nope"))
        val badPercent = control.submit(ControlCommand.Battery(BatteryTarget.PHONE, 101, atMs = null, durationMs = null))

        assertEquals(Status.APPLIED, now.status)
        assertEquals(11_000L, now.appliedAtMs)
        assertEquals(60_000L, later.appliedAtMs)
        assertEquals(ControlErrorCode.PAST_TIME, past.errors.single().code)
        assertEquals(ControlErrorCode.OUT_OF_RANGE, beyond.errors.single().code)
        assertEquals(ControlErrorCode.UNKNOWN_OUTAGE, unknown.errors.single().code)
        assertEquals(ControlErrorCode.OUT_OF_RANGE, badPercent.errors.single().code)

        stepTo(11_000)
        assertTrue(
            generator.schedule.state.gpsOutages
                .contains("tunnel"),
        )
        val restore = control.submit(ControlCommand.Restore("tunnel"))
        assertEquals(Status.APPLIED, restore.status)
        stepTo(12_000)
        assertTrue(generator.schedule.state.gpsAvailable)
    }

    @Test
    fun `실행이 끝나면 새 명령과 남은 대기 명령을 EXECUTION_ENDED로 마감한다`() {
        stepTo(60_000)
        control.paused = true
        control.submit(ControlCommand.Override(OverrideField.PACE, 400.0))

        val closed = control.close()

        assertEquals(listOf(Status.REJECTED), closed.map { it.status })
        assertEquals(
            ControlErrorCode.EXECUTION_ENDED,
            closed
                .single()
                .errors
                .single()
                .code,
        )
        assertEquals(
            ControlErrorCode.EXECUTION_ENDED,
            control
                .submit(ControlCommand.Override(OverrideField.PACE, 400.0))
                .errors
                .single()
                .code,
        )
    }
}
