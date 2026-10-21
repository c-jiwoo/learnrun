package com.learnrun.core.domain.tracking

import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// T050: 케이던스 SPM과 무효 판정(FR-012·FR-013, research 10절).
class CadenceCalculatorTest {
    private val second = 1_000_000_000L

    /** 재생 스트림 걸음을 넣고 5초마다 SPM을 계산해 쌓는다. [excluded]인 초는 무효 계산에서 뺀다. */
    private fun replay(
        stream: ReplayStream,
        excluded: (Long) -> Boolean = { false },
    ): Pair<CadenceCalculator, List<Double?>> {
        val calculator = CadenceCalculator()
        val spms = mutableListOf<Double?>()
        TrackReplaySource.load(stream).steps.forEach { reading ->
            calculator.add(reading)
            val sec = reading.elapsedRealtimeNanos / second
            if (sec > 0 && sec % 5 == 0L) {
                val spm = calculator.spmAt(reading.elapsedRealtimeNanos)
                spms += spm
                calculator.record(spm, 5_000, excluded(sec))
            }
        }
        return calculator to spms
    }

    @Test
    fun `최근 10초 걸음 증가분으로 5초마다 SPM을 낸다`() {
        val (calculator, spms) = replay(ReplayStream.TRACK_400M_5LAPS)

        assertEquals(170.0, spms.drop(2).first()!!, 0.5)
        assertEquals(true, calculator.valid)
    }

    @Test
    fun `120 미만 시간이 40%면 케이던스 무효다`() {
        val (calculator, spms) = replay(ReplayStream.CADENCE_LOW_40PCT)

        assertEquals(100.0, spms.last()!!, 0.5)
        assertEquals(false, calculator.valid)
    }

    @Test
    fun `일시정지·멈춤·신호 불량·워치 끊김 구간은 무효 계산에서 뺀다`() {
        // 100SPM으로 달린 360~600초를 모두 판정 제외로 넘기면 남은 시간은 전부 범위 안이다.
        val (calculator, _) = replay(ReplayStream.CADENCE_LOW_40PCT) { it > 362 }

        assertEquals(true, calculator.valid)
    }

    @Test
    fun `걸음 센서가 없으면 SPM도 유효성도 없다`() {
        val calculator = CadenceCalculator()

        assertNull(calculator.spmAt(10 * second))
        assertNull(calculator.valid)
    }

    @Test
    fun `범위 밖 시간이 정확히 30%면 무효이고 30% 미만이면 유효다`() {
        val atRatio = CadenceCalculator()
        atRatio.record(150.0, 7_000, excluded = false)
        atRatio.record(100.0, 3_000, excluded = false)
        val belowRatio = CadenceCalculator()
        belowRatio.record(150.0, 7_005, excluded = false)
        belowRatio.record(100.0, 2_995, excluded = false)

        assertEquals(false, atRatio.valid)
        assertEquals(true, belowRatio.valid)
    }

    @Test
    fun `220 초과는 범위 밖이고 120·220 정확히는 범위 안이다`() {
        val over = CadenceCalculator()
        over.record(150.0, 6_000, excluded = false)
        over.record(220.5, 4_000, excluded = false)
        val edges = CadenceCalculator()
        edges.record(120.0, 5_000, excluded = false)
        edges.record(220.0, 5_000, excluded = false)

        assertEquals(false, over.valid)
        assertEquals(0L, edges.outOfRangeMsSoFar)
        assertEquals(true, edges.valid)
    }

    @Test
    fun `restore한 누적에 이어서 쌓고 판정 제외 구간은 계속 빠진다`() {
        val calculator = CadenceCalculator()
        calculator.restore(counted = 7_000, outOfRange = 0)
        calculator.record(100.0, 60_000, excluded = true)
        assertEquals(true, calculator.valid)

        calculator.record(100.0, 3_000, excluded = false)
        assertEquals(10_000L, calculator.countedMsSoFar)
        assertEquals(false, calculator.valid)
    }
}
