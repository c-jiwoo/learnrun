package com.learnrun.feature.tracking.audio

import com.learnrun.core.domain.tracking.MetronomeOutcome
import com.learnrun.core.domain.tracking.MetronomeSetting
import com.learnrun.core.domain.tracking.MetronomeSource
import com.learnrun.core.domain.tracking.MetronomeTargetSource
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

// T067: 메트로놈 비트 간격·누적 드리프트·008 요청 결과·음성 중 gain(FR-027·FR-028, research 12절).
@OptIn(ExperimentalCoroutinesApi::class)
class MetronomePlayerTest {
    private val sampleRate = 48_000

    private class FakeSound(
        var fails: Boolean = false,
    ) : MetronomeSound {
        val events = mutableListOf<String>()
        val gains = mutableListOf<Float>()

        override fun start(spm: Int): Boolean {
            events += if (fails) "fail:$spm" else "start:$spm"
            return !fails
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
            val controller = controller(sound)
            controller.configure(MetronomeSetting(false, 172, MetronomeTargetSource.RECENT, false))
            val saved = mutableListOf<MetronomeSetting>()
            controller.onChange = { saved += it }

            assertEquals(MetronomeOutcome.TurnedOn(172), controller.requestOn(MetronomeSource.FATIGUE, null))
            assertEquals(MetronomeOutcome.AlreadyOn, controller.requestOn(MetronomeSource.FATIGUE, null))
            controller.setEnabled(false)
            assertEquals(MetronomeOutcome.SuggestedOnly, controller.requestOn(MetronomeSource.FATIGUE, null))

            assertEquals(true, controller.suggestion.value)
            assertEquals(listOf("start:172", "stop"), sound.events)
            assertEquals(MetronomeSetting(false, 172, MetronomeTargetSource.RECENT, userTurnedOff = true), saved.last())
        }

    @Test
    fun `음성 안내가 나오는 동안 gain을 0_3으로 낮췄다가 돌린다`() =
        runTest(UnconfinedTestDispatcher()) {
            val sound = FakeSound()
            val speaking = MutableStateFlow(false)
            controller(sound, speaking)

            speaking.value = true
            speaking.value = false

            assertEquals(listOf(1f, 0.3f, 1f), sound.gains)
        }

    @Test
    fun `켜기·끄기는 부른 쪽에서 소리를 다루지 않고 오디오 스레드가 마지막 상태만 따라간다`() =
        runTest {
            val sound = FakeSound()
            val audio = StandardTestDispatcher(testScheduler)
            val controller = MetronomeController(sound, MutableStateFlow(false), backgroundScope, audioDispatcher = audio)
            controller.configure(MetronomeSetting(false, 170, MetronomeTargetSource.DEFAULT, false))
            runCurrent()

            controller.setEnabled(true)
            controller.setEnabled(false)
            controller.setEnabled(true)
            // 화면·엔진이 부른 자리에서는 AudioTrack 생성·join을 하지 않는다.
            assertEquals(emptyList<String>(), sound.events)

            runCurrent()
            assertEquals(listOf("start:170"), sound.events)
            assertTrue(controller.state.value.enabled)
        }

    @Test
    fun `소리를 시작하지 못하면 켜짐을 되돌려 저장하고 사용자가 끈 것으로 남기지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val sound = FakeSound(fails = true)
            val controller = controller(sound)
            controller.configure(MetronomeSetting(false, 168, MetronomeTargetSource.RECENT, false))
            val saved = mutableListOf<MetronomeSetting>()
            controller.onChange = { saved += it }

            controller.setEnabled(true)

            assertEquals(listOf("fail:168"), sound.events)
            assertFalse(controller.state.value.enabled)
            assertEquals(MetronomeSetting(false, 168, MetronomeTargetSource.RECENT, userTurnedOff = false), saved.last())

            // 008 요청도 켜짐으로 남지 않고, 직접 끈 게 아니라 다음 요청은 다시 켜기를 시도한다.
            sound.fails = false
            assertEquals(MetronomeOutcome.TurnedOn(168), controller.requestOn(MetronomeSource.FATIGUE, null))
            assertEquals(listOf("fail:168", "start:168"), sound.events)
            assertTrue(controller.state.value.enabled)
        }

    @Test
    fun `오디오 출력을 만들지 못하거나 재생을 시작하지 못하면 MetronomePlayer는 false를 돌려준다`() {
        assertFalse(MetronomePlayer { _, _ -> throw UnsupportedOperationException("no audio") }.start(170))

        val broken = FakeOutput(failPlay = true)
        assertFalse(MetronomePlayer { _, _ -> broken }.start(170))
        assertTrue(broken.released)
    }

    @Test
    fun `재생을 시작하면 PCM을 쓰고 멈추면 출력을 정리한다`() {
        val output = FakeOutput()
        val player = MetronomePlayer { _, _ -> output }

        assertTrue(player.start(170))
        assertTrue(output.writes.await(1, java.util.concurrent.TimeUnit.SECONDS))
        player.setGain(0.3f)
        player.stop()

        assertEquals(listOf(1f, 0.3f), output.volumes)
        assertTrue(output.played)
        assertTrue(output.released)
    }

    private class FakeOutput(
        private val failPlay: Boolean = false,
    ) : PcmOutput {
        val volumes = java.util.concurrent.CopyOnWriteArrayList<Float>()
        val writes = java.util.concurrent.CountDownLatch(1)

        @Volatile var played = false

        @Volatile var released = false

        override fun setVolume(gain: Float) {
            volumes += gain
        }

        override fun play() {
            if (failPlay) throw IllegalStateException("play failed")
            played = true
        }

        override fun write(
            buffer: ShortArray,
            offset: Int,
            size: Int,
        ): Int {
            writes.countDown()
            Thread.sleep(1)
            return size
        }

        override fun stop() = Unit

        override fun release() {
            released = true
        }
    }

    private fun TestScope.controller(
        sound: MetronomeSound,
        speaking: MutableStateFlow<Boolean> = MutableStateFlow(false),
    ) = MetronomeController(sound, speaking, backgroundScope, audioDispatcher = UnconfinedTestDispatcher(testScheduler))
}
