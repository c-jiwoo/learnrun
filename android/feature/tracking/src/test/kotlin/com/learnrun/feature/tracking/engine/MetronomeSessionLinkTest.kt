package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MetronomeOutcome
import com.learnrun.core.domain.tracking.MetronomeSetting
import com.learnrun.core.domain.tracking.MetronomeSource
import com.learnrun.core.domain.tracking.MetronomeState
import com.learnrun.core.domain.tracking.MetronomeTargetSource
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.tracking.audio.MetronomeController
import com.learnrun.feature.tracking.audio.MetronomeSound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

// 메트로놈과 달리기 연결(FR-027·FR-028, data-model 4절): 시작·복구 때 세션 설정 복원, 바뀐 설정 저장, 종료 때 정지.
@OptIn(ExperimentalCoroutinesApi::class)
class MetronomeSessionLinkTest {
    private class FakeSound : MetronomeSound {
        val events = mutableListOf<String>()

        override fun start(spm: Int): Boolean {
            events += "start:$spm"
            return true
        }

        override fun stop() {
            events += "stop"
        }

        override fun setGain(gain: Float) = Unit
    }

    private object NoLocations : LocationUpdates {
        override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> = emptyFlow()

        override fun availability(): Flow<LocationAvailability> = emptyFlow()
    }

    private class Fixture(
        scope: TestScope,
    ) {
        val sound = FakeSound()
        val dispatcher = UnconfinedTestDispatcher(scope.testScheduler)
        val metronome = MetronomeController(sound, MutableStateFlow(false), scope.backgroundScope, audioDispatcher = dispatcher)
        val link = MetronomeSessionLink(metronome)

        fun harness(
            scope: CoroutineScope,
            metronome: MetronomeSetting? = null,
        ): EngineHarness {
            val fresh = EngineHarness(TrackingStarts.maintenance25Min(), scope)
            if (metronome == null) return fresh
            val session = RunSessions.fresh(fresh.context, fresh.clock, fresh.clock, TrackingRuleConfig.DEFAULT).copy(metronome = metronome)
            return EngineHarness(TrackingStarts.maintenance25Min(), scope, session = session, clock = fresh.clock)
        }

        fun runner(h: EngineHarness) = RunEngineRunner(h.engine, NoLocations, emptyFlow(), h.clock, dispatcher)
    }

    @Test
    fun `새 달리기는 목표만 받고 꺼진 채 시작하며 켜기·끄기를 마지막 순서대로 세션에 저장한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val f = Fixture(this)
            val h = f.harness(backgroundScope, MetronomeSetting(false, 172, MetronomeTargetSource.RECENT, false))
            h.engine.begin()
            f.link.launch(f.runner(h), backgroundScope)

            assertEquals(MetronomeState(false, 172, MetronomeTargetSource.RECENT, false), f.metronome.state.value)

            f.metronome.setEnabled(true)
            f.metronome.setEnabled(false)
            assertEquals(MetronomeOutcome.SuggestedOnly, f.metronome.requestOn(MetronomeSource.FATIGUE, null))

            val expected = MetronomeSetting(false, 172, MetronomeTargetSource.RECENT, userTurnedOff = true)
            assertEquals(expected, h.engine.metronomeSetting)
            assertEquals(expected, h.store.row!!.metronome)
            assertEquals(listOf("start:172", "stop"), f.sound.events)
        }

    @Test
    fun `이어 달리면 저장된 켜짐과 직접 끔 기록을 되살려 소리를 다시 켠다`() =
        runTest(UnconfinedTestDispatcher()) {
            val f = Fixture(this)
            val saved = MetronomeSetting(true, 165, MetronomeTargetSource.RECENT, userTurnedOff = true)
            val h = f.harness(backgroundScope, saved)
            h.engine.begin()
            f.link.launch(f.runner(h), backgroundScope)

            assertEquals(MetronomeState(true, 165, MetronomeTargetSource.RECENT, true), f.metronome.state.value)
            assertEquals(listOf("start:165"), f.sound.events)

            f.metronome.setEnabled(false)
            // 이번 달리기에서 직접 껐던 기록이 남아 008 요청은 제안만 한다.
            assertEquals(MetronomeOutcome.SuggestedOnly, f.metronome.requestOn(MetronomeSource.FATIGUE, null))
            assertEquals(saved.copy(enabled = false), h.store.row!!.metronome)
        }

    @Test
    fun `달리기가 끝나면 소리를 끄고 다음 달리기는 직접 끔 기록 없이 시작한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val f = Fixture(this)
            val first = f.harness(backgroundScope)
            first.engine.begin()
            val firstRunner = f.runner(first)
            f.link.launch(firstRunner, backgroundScope)
            f.metronome.setEnabled(true)
            f.metronome.setEnabled(false)
            f.metronome.setEnabled(true)

            firstRunner.onEngine { finish(FinishReason.USER) }
            // runner는 다음 tick 대기에서 깨어나 종료를 보고 끝난다.
            advanceTimeBy(2_000)

            assertFalse(f.metronome.state.value.enabled)
            assertEquals("stop", f.sound.events.last())

            val second = f.harness(backgroundScope)
            second.engine.begin()
            f.link.launch(f.runner(second), backgroundScope)

            assertEquals(false, f.metronome.state.value.userTurnedOff)
            val defaultSpm = TrackingRuleConfig.DEFAULT.metronomeDefaultSpm
            assertEquals(MetronomeOutcome.TurnedOn(defaultSpm), f.metronome.requestOn(MetronomeSource.FATIGUE, null))
            assertEquals(MetronomeSetting(true, defaultSpm, MetronomeTargetSource.DEFAULT, false), second.store.row!!.metronome)
        }
}
