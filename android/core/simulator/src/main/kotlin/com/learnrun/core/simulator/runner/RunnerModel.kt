package com.learnrun.core.simulator.runner

import com.learnrun.core.simulator.scenario.EventPayload
import com.learnrun.core.simulator.scenario.FatigueCurve
import com.learnrun.core.simulator.scenario.Fitness
import com.learnrun.core.simulator.scenario.Movement
import com.learnrun.core.simulator.scenario.OverrideField
import com.learnrun.core.simulator.scenario.RunnerOverrides
import com.learnrun.core.simulator.scenario.VirtualRunner
import kotlin.math.floor

/**
 * 가상 러너의 입력 값 모델(data-model 2절, research 4절). 생리학 예측이 아니라 008·006이 받는 입력을 재현한다.
 *
 * - 자동 값: 피로 곡선이 켜져 있으면 시작 시각의 기본값에서 끝값까지 선형으로 바뀐 뒤 유지한다. 꺼져 있으면 기본값이다.
 * - 직접 지정: 항목별로 자동 값보다 우선하고, 해제하면 그 시각의 자동 값으로 돌아간다. 자동 곡선은 지정과 무관하게 진행한다.
 * - RUN은 지정/자동 페이스·케이던스, WALK는 걷기 설정, STOP은 이동·걸음 0이다. 심박은 세 상태 모두 지정/자동 값이다.
 *
 * 이동 거리와 걸음은 [advance]로 구간 시작 시각의 값을 써서 적분한다. 소수 걸음은 다음 구간으로 넘긴다.
 */
class RunnerModel(
    runner: VirtualRunner,
) {
    private val basePace = runner.basePaceSecPerKm
    private val baseHeartRate = runner.baseHeartRateBpm
    private val baseCadence = runner.baseCadenceSpm

    var movement: Movement = runner.movement
        private set
    var walkPaceSecPerKm: Double = runner.walkPaceSecPerKm
        private set
    var walkCadenceSpm: Double = runner.walkCadenceSpm
        private set
    var overrides: RunnerOverrides = runner.overrides
        private set
    var fatigueCurve: FatigueCurve = runner.fatigueCurve
        private set

    /** 코스 위 실제 이동 거리(m). GPS 끊김과 무관하게 늘어난다. */
    var trueDistanceMeters: Double = 0.0
        private set

    /** 휴대폰 걸음 센서가 내는 누적 걸음(정수). */
    var totalSteps: Long = 0
        private set

    private var stepRemainder: Double = 0.0

    /** 러너 상태를 바꾸는 이벤트만 반영한다. 다른 이벤트는 false다. */
    fun apply(payload: EventPayload): Boolean {
        when (payload) {
            is EventPayload.RunnerOverride -> {
                overrides =
                    when (payload.field) {
                        OverrideField.PACE -> overrides.copy(paceSecPerKm = payload.value)
                        OverrideField.HEART_RATE -> overrides.copy(heartRateBpm = payload.value)
                        OverrideField.CADENCE -> overrides.copy(cadenceSpm = payload.value)
                    }
            }

            is EventPayload.FatigueCurveChange -> {
                fatigueCurve = payload.curve
            }

            is EventPayload.MovementChange -> {
                movement = payload.state
                payload.walkPaceSecPerKm?.let { walkPaceSecPerKm = it }
                payload.walkCadenceSpm?.let { walkCadenceSpm = it }
            }

            else -> {
                return false
            }
        }
        return true
    }

    /** 코스 끝에 닿으면 러너를 멈춘다. 달리기 종료는 저장된 종료 명령이 한다. */
    fun stop() {
        movement = Movement.STOP
    }

    /** [atMs] 시각의 자동 값(피로 곡선). 지정·이동 상태와 무관하다. */
    fun automaticAt(atMs: Long): RunnerValues {
        val curve = fatigueCurve
        if (!curve.enabled || atMs <= curve.startAtMs) return RunnerValues(basePace, baseHeartRate, baseCadence)
        val progress = ((atMs - curve.startAtMs).toDouble() / curve.durationMs).coerceAtMost(1.0)
        return RunnerValues(
            paceSecPerKm = lerp(basePace, curve.endPaceSecPerKm, progress),
            heartRateBpm = lerp(baseHeartRate, curve.endHeartRateBpm, progress),
            cadenceSpm = curve.endCadenceSpm?.let { lerp(baseCadence, it, progress) } ?: baseCadence,
        )
    }

    /** [atMs] 시각에 공급할 값. STOP의 페이스는 null(이동 없음)이다. */
    fun valuesAt(atMs: Long): RunnerOutput {
        val auto = automaticAt(atMs)
        val heartRate = overrides.heartRateBpm ?: auto.heartRateBpm
        return when (movement) {
            Movement.RUN -> {
                val pace = overrides.paceSecPerKm ?: auto.paceSecPerKm
                RunnerOutput(pace, speedOf(pace), heartRate, overrides.cadenceSpm ?: auto.cadenceSpm)
            }

            Movement.WALK -> {
                RunnerOutput(walkPaceSecPerKm, speedOf(walkPaceSecPerKm), heartRate, walkCadenceSpm)
            }

            Movement.STOP -> {
                RunnerOutput(null, 0.0, heartRate, 0.0)
            }
        }
    }

    /** [fromMs]의 값으로 [toMs]까지 이동·걸음을 적분한다. */
    fun advance(
        fromMs: Long,
        toMs: Long,
    ): RunnerOutput {
        require(toMs >= fromMs) { "시간은 되돌릴 수 없다" }
        val values = valuesAt(fromMs)
        val seconds = (toMs - fromMs) / 1_000.0
        trueDistanceMeters += values.speedMps * seconds
        val steps = stepRemainder + values.cadenceSpm.coerceAtLeast(0.0) / 60.0 * seconds
        // 2.85 같은 값을 계속 더하면 57이 56.999…가 될 수 있어 아주 작은 여유를 두고 자른다.
        val whole = floor(steps + STEP_EPSILON).toLong()
        totalSteps += whole
        stepRemainder = steps - whole
        return values
    }

    private fun speedOf(paceSecPerKm: Double): Double = if (paceSecPerKm > 0.0) 1_000.0 / paceSecPerKm else 0.0

    private fun lerp(
        from: Double,
        to: Double,
        progress: Double,
    ) = from + (to - from) * progress

    companion object {
        private const val STEP_EPSILON = 1e-9

        /** 체력 수준별 편집 가능한 기본값. 001 프로필과 별개다. */
        fun preset(fitness: Fitness): RunnerValues =
            when (fitness) {
                Fitness.BEGINNER -> RunnerValues(paceSecPerKm = 450.0, heartRateBpm = 155.0, cadenceSpm = 160.0)
                Fitness.NORMAL -> RunnerValues(paceSecPerKm = 360.0, heartRateBpm = 150.0, cadenceSpm = 170.0)
                Fitness.TRAINED -> RunnerValues(paceSecPerKm = 300.0, heartRateBpm = 145.0, cadenceSpm = 180.0)
            }
    }
}

data class RunnerValues(
    val paceSecPerKm: Double,
    val heartRateBpm: Double,
    val cadenceSpm: Double,
)

data class RunnerOutput(
    /** STOP이면 null이다. */
    val paceSecPerKm: Double?,
    val speedMps: Double,
    val heartRateBpm: Double,
    val cadenceSpm: Double,
)
