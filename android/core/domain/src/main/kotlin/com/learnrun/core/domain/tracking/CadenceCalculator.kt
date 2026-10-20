package com.learnrun.core.domain.tracking

/**
 * 케이던스(SPM)와 케이던스 무효 판정(FR-012·FR-013, research 10절).
 *
 * - SPM: 5초마다 최근 10초 걸음 증가분으로 계산한다([spmAt]).
 * - 무효: 판정에 쓰는 이동 시간 중 SPM < 120 또는 > 220인 시간이 30% 이상이면 무효다.
 *   일시정지·멈춤·신호 불량·워치 끊김 구간은 [record]에서 excluded로 넘겨 계산에서 뺀다.
 * 범위 안 시간 비율·통과에는 쓰지 않는다(FR-013).
 */
class CadenceCalculator(
    private val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
) {
    private val readings = ArrayDeque<StepReading>()
    private var countedMs = 0L
    private var outOfRangeMs = 0L

    /** 걸음 카운터 누적값을 넣는다. 10초 창보다 오래된 값은 버린다. */
    fun add(reading: StepReading) {
        readings.addLast(reading)
        val windowNanos = config.cadenceWindowMs * NANOS_PER_MS
        while (readings.size > 2 && reading.elapsedRealtimeNanos - readings[1].elapsedRealtimeNanos >= windowNanos) readings.removeFirst()
    }

    fun reset() = readings.clear()

    /** [nowNanos] 기준 최근 10초 SPM. 걸음 값이 둘 미만이거나 창이 비면 null. */
    fun spmAt(nowNanos: Long): Double? {
        val inWindow = readings.filter { nowNanos - it.elapsedRealtimeNanos <= config.cadenceWindowMs * NANOS_PER_MS }
        if (inWindow.size < 2) return null
        val seconds = (inWindow.last().elapsedRealtimeNanos - inWindow.first().elapsedRealtimeNanos) / 1e9
        if (seconds <= 0) return null
        return (inWindow.last().totalSteps - inWindow.first().totalSteps) / seconds * 60
    }

    /** [durationMs] 동안 [spm]이었다고 쌓는다. 판정에서 뺄 구간이면 [excluded]=true. */
    fun record(
        spm: Double?,
        durationMs: Long,
        excluded: Boolean,
    ) {
        if (excluded || spm == null || durationMs <= 0) return
        countedMs += durationMs
        if (spm < config.cadenceMinSpm || spm > config.cadenceMaxSpm) outOfRangeMs += durationMs
    }

    /** 쌓인 값이 없으면 null(케이던스를 못 쟀다). */
    val valid: Boolean?
        get() = if (countedMs == 0L) null else outOfRangeMs.toDouble() / countedMs < config.cadenceInvalidRatio

    /** 이어 달리기 뒤 쌓인 값을 되돌린다. */
    fun restore(
        counted: Long,
        outOfRange: Long,
    ) {
        countedMs = counted
        outOfRangeMs = outOfRange
    }

    val countedMsSoFar: Long get() = countedMs
    val outOfRangeMsSoFar: Long get() = outOfRangeMs
}
