package com.learnrun.feature.tracking.audio

import com.learnrun.core.domain.tracking.MetronomeOutcome
import com.learnrun.core.domain.tracking.MetronomeSetting
import com.learnrun.core.domain.tracking.MetronomeSource
import com.learnrun.core.domain.tracking.MetronomeTargetSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

// T067: 메트로놈 비트 간격·누적 드리프트·008 요청 결과·음성 중 gain(FR-027·FR-028, research 12절).
@OptIn(ExperimentalCoroutinesApi::class)
class MetronomePlayerTest {
    private val sampleRate = 48_000

    private class FakeSound : MetronomeSound {
        val events = mutableListOf<String>()
        val gains = mutableListOf<Float>()

        override fun start(spm: Int) {
            events += "start:$spm"
        }

        override fun stop() {
            events += "stop"
        }

        override fun setGain(gain: Float) {
            gains += gain
        }
    }

    @Test
    fun `170SPM 비트 간격은 352_9ms이고 1시간 돌려도 누적 드리프트가 없다`() {
        val clock = BeatClock(sampleRate, 170, BeatClock.click(sampleRate))

        assertEquals(352.94, clock.framesPerBeat * 1_000 / sampleRate, 0.01)
        val beatsPerHour = 170L * 60
        val ideal = beatsPerHour * clock.framesPerBeat
        // 정수 프레임에 놓아도 어느 비트든 이상 위치와 반 프레임(약 0.01ms) 넘게 어긋나지 않는다.
        assertTrue(abs(clock.beatFrame(beatsPerHour) - ideal) <= 0.5)
        assertTrue((0..beatsPerHour).all { k -> abs(clock.beatFrame(k) - k * clock.framesPerBeat) <= 0.5 })
    }

    @Test
    fun `버퍼를 이어 채워도 클릭은 비트 프레임에서 시작한다`() {
        val click = ShortArray(10) { 1_000 }
        val clock = BeatClock(sampleRate, 170, click)
        val chunk = 960
        val stream = ShortArray(chunk * 60)
        (0 until 60).forEach { i ->
            val buffer = ShortArray(chunk)
            clock.fill(buffer, i.toLong() * chunk)
            buffer.copyInto(stream, i * chunk)
        }

        val onsets = stream.indices.filter { it > 0 && stream[it] != 0.toShort() && stream[it - 1] == 0.toShort() } + listOf(0)
        assertEquals(listOf(0L, clock.beatFrame(1), clock.beatFrame(2), clock.beatFrame(3)), onsets.sorted().take(4).map { it.toLong() })
    }

    @Test
    fun `008 요청은 켜거나, 이미 켜졌다고 하거나, 사용자가 껐으면 제안만 한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val sound = FakeSound()
            val controller = MetronomeController(sound, MutableStateFlow(false), backgroundScope)
            controller.configure(MetronomeSetting(false, 172, MetronomeTargetSource.RECENT, false))
            val saved = mutableListOf<MetronomeSetting>()
            controller.onChange = { saved += it }

            assertEquals(MetronomeOutcome.TurnedOn(172), controller.requestOn(MetronomeSource.FATIGUE, null))
            assertEquals(MetronomeOutcome.AlreadyOn, controller.requestOn(MetronomeSource.FATIGUE, null))
            controller.setEnabled(false)
            assertEquals(MetronomeOutcome.SuggestedOnly, controller.requestOn(MetronomeSource.FATIGUE, null))

            assertEquals(true, controller.suggestion.value)
            assertEquals(listOf("stop", "start:172", "stop"), sound.events)
            assertEquals(MetronomeSetting(false, 172, MetronomeTargetSource.RECENT, userTurnedOff = true), saved.last())
        }

    @Test
    fun `음성 안내가 나오는 동안 gain을 0_3으로 낮췄다가 돌린다`() =
        runTest(UnconfinedTestDispatcher()) {
            val sound = FakeSound()
            val speaking = MutableStateFlow(false)
            MetronomeController(sound, speaking, backgroundScope)

            speaking.value = true
            speaking.value = false

            assertEquals(listOf(1f, 0.3f, 1f), sound.gains)
        }
}
