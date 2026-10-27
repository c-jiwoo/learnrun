package com.learnrun.core.simulator.runner

import com.learnrun.core.simulator.scenario.EventPayload
import com.learnrun.core.simulator.scenario.FatigueCurve
import com.learnrun.core.simulator.scenario.Fitness
import com.learnrun.core.simulator.scenario.Movement
import com.learnrun.core.simulator.scenario.OverrideField
import com.learnrun.core.simulator.scenario.RunnerOverrides
import com.learnrun.core.simulator.scenario.VirtualRunner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T024: 체력 preset, 피로 곡선 선형 보간 뒤 유지, 항목별 지정 우선과 해제 시 현재 곡선 복귀, RUN/WALK/STOP별 이동·걸음·심박, 소수 걸음 누적.
class RunnerModelTest {
    private val curve =
        FatigueCurve(
            enabled = true,
            startAtMs = 600_000,
            durationMs = 600_000,
            endPaceSecPerKm = 420.0,
            endHeartRateBpm = 170.0,
            endCadenceSpm = 160.0,
        )

    private fun runner(
        movement: Movement = Movement.RUN,
        fatigueCurve: FatigueCurve = curve,
    ) = VirtualRunner(
        fitness = Fitness.NORMAL,
        basePaceSecPerKm = 360.0,
        baseHeartRateBpm = 150.0,
        maxHeartRateBpm = 190.0,
        baseCadenceSpm = 170.0,
        movement = movement,
        walkPaceSecPerKm = 720.0,
        walkCadenceSpm = 100.0,
        overrides = RunnerOverrides(),
        fatigueCurve = fatigueCurve,
    )

    @Test
    fun `체력 preset은 수준별 기본값이고 느린 수준일수록 페이스가 느리다`() {
        val beginner = RunnerModel.preset(Fitness.BEGINNER)
        val normal = RunnerModel.preset(Fitness.NORMAL)
        val trained = RunnerModel.preset(Fitness.TRAINED)

        assertTrue(beginner.paceSecPerKm > normal.paceSecPerKm && normal.paceSecPerKm > trained.paceSecPerKm)
        assertTrue(beginner.cadenceSpm < trained.cadenceSpm)
    }

    @Test
    fun `피로 곡선은 시작 전 기본값, 중간 선형 보간, 끝난 뒤 끝값을 유지한다`() {
        val model = RunnerModel(runner())

        assertEquals(RunnerValues(360.0, 150.0, 170.0), model.automaticAt(0))
        assertEquals(RunnerValues(360.0, 150.0, 170.0), model.automaticAt(600_000))
        assertEquals(RunnerValues(390.0, 160.0, 165.0), model.automaticAt(900_000))
        assertEquals(RunnerValues(420.0, 170.0, 160.0), model.automaticAt(1_200_000))
        assertEquals(RunnerValues(420.0, 170.0, 160.0), model.automaticAt(1_800_000))
    }

    @Test
    fun `끝 케이던스가 없으면 케이던스는 기본값을 유지하고 곡선을 끄면 기본값으로 돌아간다`() {
        val model = RunnerModel(runner(fatigueCurve = curve.copy(endCadenceSpm = null)))
        assertEquals(170.0, model.automaticAt(900_000).cadenceSpm)

        model.apply(EventPayload.FatigueCurveChange(curve.copy(enabled = false)))
        assertEquals(RunnerValues(360.0, 150.0, 170.0), model.automaticAt(900_000))
    }

    @Test
    fun `직접 지정은 항목별로 우선하고 해제하면 그 시각의 곡선 값으로 돌아간다`() {
        val model = RunnerModel(runner())
        model.apply(EventPayload.RunnerOverride(OverrideField.HEART_RATE, 180.0, fault = false))

        val during = model.valuesAt(900_000)
        assertEquals(180.0, during.heartRateBpm)
        // 지정하지 않은 페이스·케이던스는 곡선을 따른다.
        assertEquals(390.0, during.paceSecPerKm)
        assertEquals(165.0, during.cadenceSpm)

        model.apply(EventPayload.RunnerOverride(OverrideField.HEART_RATE, null, fault = false))
        // 지정하는 동안에도 곡선은 진행했으므로 해제 시각의 곡선 값이다.
        assertEquals(170.0, model.valuesAt(1_500_000).heartRateBpm)
    }

    @Test
    fun `RUN은 지정·자동 값, WALK는 걷기 설정, STOP은 이동·걸음 0이고 심박은 계속 공급한다`() {
        val model = RunnerModel(runner())
        model.apply(EventPayload.RunnerOverride(OverrideField.PACE, 300.0, fault = false))
        assertEquals(1_000.0 / 300.0, model.valuesAt(0).speedMps)

        model.apply(EventPayload.MovementChange(Movement.WALK, walkPaceSecPerKm = 800.0, walkCadenceSpm = null))
        val walk = model.valuesAt(900_000)
        assertEquals(800.0, walk.paceSecPerKm)
        assertEquals(100.0, walk.cadenceSpm)
        assertEquals(160.0, walk.heartRateBpm)

        model.apply(EventPayload.MovementChange(Movement.STOP, null, null))
        val stop = model.valuesAt(900_000)
        assertNull(stop.paceSecPerKm)
        assertEquals(0.0, stop.speedMps)
        assertEquals(0.0, stop.cadenceSpm)
        assertEquals(160.0, stop.heartRateBpm)
    }

    @Test
    fun `이동은 속도를 적분하고 STOP 동안은 늘지 않는다`() {
        val model = RunnerModel(runner(fatigueCurve = curve.copy(enabled = false)))
        repeat(60) { model.advance(it * 1_000L, (it + 1) * 1_000L) }
        assertEquals(60.0 * 1_000.0 / 360.0, model.trueDistanceMeters, 1e-9)

        model.apply(EventPayload.MovementChange(Movement.STOP, null, null))
        val before = model.trueDistanceMeters to model.totalSteps
        repeat(30) { model.advance(60_000L + it * 1_000L, 61_000L + it * 1_000L) }
        assertEquals(before, model.trueDistanceMeters to model.totalSteps)
    }

    @Test
    fun `소수 걸음은 버리지 않고 다음 구간으로 넘긴다`() {
        val model = RunnerModel(runner(fatigueCurve = curve.copy(enabled = false)))
        model.apply(EventPayload.RunnerOverride(OverrideField.CADENCE, 171.0, fault = false))

        // 171SPM = 초당 2.85걸음. 1초마다 정수로 버리면 20초에 40걸음이지만 누적하면 57걸음이다.
        repeat(20) { model.advance(it * 1_000L, (it + 1) * 1_000L) }

        assertEquals(57L, model.totalSteps)
    }

    @Test
    fun `러너와 무관한 이벤트는 반영하지 않고 stop은 이동만 멈춘다`() {
        val model = RunnerModel(runner())

        assertFalse(model.apply(EventPayload.GpsOutage("gps-1")))
        model.stop()
        assertEquals(Movement.STOP, model.movement)
        assertEquals(150.0, model.valuesAt(0).heartRateBpm)
    }
}
