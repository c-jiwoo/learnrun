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
}
