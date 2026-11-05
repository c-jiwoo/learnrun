package com.learnrun.core.domain.fatigue.input

import com.learnrun.core.domain.fatigue.CadenceReading
import com.learnrun.core.domain.fatigue.FrameState
import com.learnrun.core.domain.fatigue.HeartRateReading
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.tracking.AltitudeSource
import com.learnrun.core.domain.tracking.ExcludedReason
import com.learnrun.core.domain.tracking.LiveGap
import com.learnrun.core.domain.tracking.RunSample
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class LiveFrameAssemblerTest {
    private val start = Instant.parse("2026-10-20T06:00:00Z")

    @Test
    fun `화면에 유지한 심박은 측정 시각으로 한 번만 세고 다음 프레임에는 넣지 않는다`() {
        val assembler = LiveFrameAssembler()
        val frames =
            (1..10).mapNotNull { k ->
                assembler.add(sample(k, heartRate = 165).copy(heartRateAt = start.plusSeconds(1), heartRateTrusted = false))
            }
        assertEquals(listOf(HeartRateReading(start.plusSeconds(1), 165, false)), frames.first().heartRate)
        assertTrue(frames.last().heartRate.isEmpty())
    }

    // 1초에 3m(페이스 333초/km). k번째 샘플은 출발 k초 뒤다.
    private fun sample(
        k: Int,
        excludedReason: ExcludedReason? = null,
        gapPace: Double? = 300.0,
        cadence: Double? = 170.0,
        cadenceSource: CadenceSource? = CadenceSource.PHONE,
        heartRate: Int? = null,
    ) = RunSample(
        at = start.plusSeconds(k.toLong()),
        elapsedMs = k * 1_000L,
        movingMs = k * 1_000L,
        distanceMeters = k * 3.0,
        speedMps = 3.0,
        paceSecPerKm = 333.3,
        liveGap = gapPace?.let { LiveGap(it, 0.0, AltitudeSource.GNSS) },
        cadenceSpm = cadence,
        cadenceSource = cadenceSource,
        heartRateBpm = heartRate,
        altitudeMeters = 30.0,
        excluded = excludedReason != null,
        excludedReason = excludedReason,
        policyTag = null,
        paceState = null,
    )

    @Test
    fun `1Hz 샘플 5개를 5초 프레임 하나로 묶는다`() {
        val assembler = LiveFrameAssembler()
        (1..4).forEach { assertNull(assembler.add(sample(it))) }
        val frame = assembler.add(sample(5))
        assertNotNull(frame)
        frame!!

        assertEquals(start.plusSeconds(5), frame.at)
        assertEquals(5_000L, frame.movingMs)
        assertEquals(15.0, frame.distanceMeters)
        assertEquals(FrameState.RUNNING, frame.state)
        // 출발 직후 첫 샘플은 거리 0에서 시작한 것으로 센다.
        assertEquals(15.0, frame.routeDeltaMeters, 1e-9)
        assertEquals(5, frame.cadence.size)
        assertFalse(frame.dropped)
    }

    @Test
    fun `판정에서 빼는 샘플은 거리에 넣지 않는다`() {
        val assembler = LiveFrameAssembler()
        assembler.add(sample(0))
        listOf(1, 2, 3, 4).forEach { assembler.add(sample(it)) }
        val frame =
            listOf(
                sample(5),
                sample(6, ExcludedReason.PAUSED_MANUAL),
                sample(7, ExcludedReason.PAUSED_MANUAL),
                sample(8),
                sample(9),
            ).mapNotNull { assembler.add(it) }.single()

        assertEquals(9.0, frame.routeDeltaMeters, 1e-9)
        assertEquals(FrameState.PAUSED, frame.state)
    }

    @Test
    fun `샘플 제외 이유를 프레임 상태로 옮기고 여럿이면 더 많이 빼는 쪽을 따른다`() {
        fun stateOf(vararg reasons: ExcludedReason?): FrameState {
            val assembler = LiveFrameAssembler(samplesPerFrame = reasons.size)
            return reasons
                .mapIndexed { i, reason -> sample(i + 1, reason) }
                .mapNotNull { assembler.add(it) }
                .single()
                .state
        }

        assertEquals(FrameState.PAUSED, stateOf(null, ExcludedReason.PAUSED_MANUAL))
        assertEquals(FrameState.STOPPED_EXCLUDED, stateOf(ExcludedReason.STOPPED_EXCLUDED, null))
        assertEquals(FrameState.SIGNAL_LOST, stateOf(ExcludedReason.PAUSED_MANUAL, ExcludedReason.SIGNAL_LOST))
        assertEquals(FrameState.SIGNAL_LOST, stateOf(ExcludedReason.SIGNAL_LOST, ExcludedReason.STOPPED_EXCLUDED))
    }

    @Test
    fun `GAP 페이스를 1초 거리로 바꿔 더하고 GAP이 없는 샘플이 있으면 null이다`() {
        val withGap = LiveFrameAssembler()
        val frame = (1..5).mapNotNull { withGap.add(sample(it, gapPace = 300.0)) }.single()
        assertEquals(5 * 1_000.0 / 300.0, frame.gapDistanceMeters!!, 1e-9)

        val missing = LiveFrameAssembler()
        val partial = (1..5).mapNotNull { missing.add(sample(it, gapPace = if (it == 3) null else 300.0)) }.single()
        assertNull(partial.gapDistanceMeters)
    }

    @Test
    fun `SamplesDropped가 낀 프레임만 dropped다`() {
        val assembler = LiveFrameAssembler()
        assembler.add(sample(1))
        assembler.markDropped()
        val dropped = (2..5).mapNotNull { assembler.add(sample(it)) }.single()
        val next = (6..10).mapNotNull { assembler.add(sample(it)) }.single()

        assertTrue(dropped.dropped)
        assertFalse(next.dropped)
    }

    @Test
    fun `케이던스는 출발 때와 같은 출처만 쓰고 심박은 값이 있는 초만 쓴다`() {
        val assembler = LiveFrameAssembler()
        val frame =
            listOf(
                sample(1, cadence = 170.0, cadenceSource = CadenceSource.PHONE),
                sample(2, cadence = 168.0, cadenceSource = CadenceSource.WATCH, heartRate = 150),
                sample(3, cadence = null, cadenceSource = null),
                sample(4, cadence = 172.0, cadenceSource = CadenceSource.PHONE, heartRate = 152),
                sample(5, cadence = 171.0, cadenceSource = CadenceSource.PHONE),
            ).mapNotNull { assembler.add(it) }.single()

        assertEquals(
            listOf(170.0, 172.0, 171.0).mapIndexed { i, spm -> CadenceReading(start.plusSeconds(listOf(1L, 4L, 5L)[i]), spm) },
            frame.cadence,
        )
        assertEquals(listOf(HeartRateReading(start.plusSeconds(2), 150), HeartRateReading(start.plusSeconds(4), 152)), frame.heartRate)
    }

    @Test
    fun `남은 샘플은 flush로 프레임을 만든다`() {
        val assembler = LiveFrameAssembler()
        (1..3).forEach { assembler.add(sample(it)) }

        assertEquals(start.plusSeconds(3), assembler.flush()!!.at)
        assertNull(assembler.flush())
    }

    @Test
    fun `중간부터 받은 첫 샘플의 거리는 앞 몫이라 세지 않는다`() {
        val assembler = LiveFrameAssembler()
        val frame = (101..105).mapNotNull { assembler.add(sample(it)) }.single()

        assertEquals(12.0, frame.routeDeltaMeters, 1e-9)
    }
}
