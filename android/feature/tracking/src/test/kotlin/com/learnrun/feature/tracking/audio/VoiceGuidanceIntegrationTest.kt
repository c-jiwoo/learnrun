package com.learnrun.feature.tracking.audio

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.InMemoryPhraseRegistry
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.GuidanceSource
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.fixtures.tracking.ReplayClock
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.ReplayTrack
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.tracking.engine.EngineHarness
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.UUID

// T059: 엔진과 음성 큐를 붙여 1km 구간·목표 달성·처음 1km 과강도 대체·같은 tick 우선순위를 본다(FR-016·019·025).
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceGuidanceIntegrationTest {
    private val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)

    // 둘레 1km 원을 7:00/km로 돈다. 2km를 넘기려고 900초를 쓴다.
    private val loop = TrackReplaySource.load(ReplayStream.LONG_RUN_6H)

    /** 문장마다 1.5초 말하는 출력. */
    private class TimedOutput : VoiceOutput {
        val spoken = mutableListOf<String>()

        override suspend fun speak(
            text: String,
            onStarted: () -> Unit,
        ): SpeakOutcome {
            onStarted()
            spoken += text
            delay(1_500)
            return SpeakOutcome.DONE
        }

        override fun stop() = Unit
    }

    private class Rig(
        test: TestScope,
        request: StartRequest,
    ) {
        val loop = CoroutineScope(StandardTestDispatcher(test.testScheduler))
        val output = TimedOutput()
        val registry =
            InMemoryPhraseRegistry().apply {
                TrackingPhrases.registerTo(this)
                register("interval.switch", "이제 빠르게 달려요", CoachChannel.VOICE)
                register(TrackingPhrases.FATIGUE_OVERLOAD, "속도를 조금 줄여요", CoachChannel.VOICE)
            }
        lateinit var harness: EngineHarness
        val queue =
            VoiceGuidanceQueue(
                phrases = registry,
                output = output,
                clock =
                    TrackReplaySource.DEFAULT_START.let {
                        com.learnrun.core.fixtures.tracking
                            .ReplayClock()
                    },
                elapsedMs = { test.testScheduler.currentTime },
                scope = loop,
                sessionActive = { true },
                voiceEnabled = { true },
                awaitVoiceEnabled = { true },
                ruleVersion = "tracking-1",
                firstKilometer = {
                    harness.holder.snapshot.value
                        ?.firstKilometer != false
                },
            )
        val results = mutableListOf<GuidanceResult>()

        init {
            queue.results.onEach { results += it }.launchIn(loop)
            queue.start()
            harness = EngineHarness(request, loop, guidance = queue, drainLogs = queue::drainVoiceLogs)
        }

        fun close() = loop.cancel()
    }

    private fun rig(
        request: StartRequest,
        block: suspend TestScope.(Rig) -> Unit,
    ) = runTest {
        val rig = Rig(this, request)
        try {
            block(rig)
        } finally {
            rig.close()
        }
    }

    /** 엔진 1초마다 큐도 1초 흘린다. */
    private suspend fun TestScope.replay(
        rig: Rig,
        toSecond: Long,
        stream: ReplayTrack = track,
    ) {
        rig.harness.engine.begin()
        rig.harness.replay(stream, toSecond = toSecond) { advanceTimeBy(1_000) }
        advanceTimeBy(5_000)
    }

    @Test
    fun `1km 경계마다 구간 안내를 한 문장으로 말한다`() =
        rig(TrackingStarts.maintenance25Min()) { rig ->
            replay(rig, 900, loop)

            val splits = rig.output.spoken.filter { it.contains("킬로") }
            assertEquals(listOf("1킬로 7분, 18분 남았어요", "2킬로 7분, 11분 남았어요"), splits)
        }

    @Test
    fun `목표를 채우면 목표를 채웠어요를 한 번만 말한다`() =
        rig(
            TrackingStarts.stage(
                Goal(Axis.DURATION, durationMs = 60_000),
                RunKind.MAINTENANCE,
                TrackReplaySource.DEFAULT_START,
                TrackingStarts.RUN_ID,
                true,
                TrackingStarts.TARGET_PACE,
                RunMode.PHONE,
                emptyList(),
            ),
        ) { rig ->
            replay(rig, 300)

            assertEquals(1, rig.output.spoken.count { it == TrackingPhrases.text(TrackingPhrases.GOAL_COMPLETED) })
            // 목표를 채운 뒤에는 1km 구간 안내를 하지 않는다(FR-025).
            assertTrue(rig.output.spoken.none { it.contains("킬로") })
        }

    @Test
    fun `처음 1km 안의 008 과강도 안내는 처음 1km 문구로 바뀌고 신호 id를 지킨다`() =
        rig(TrackingStarts.maintenance25Min()) { rig ->
            rig.harness.engine.begin()
            rig.harness.replay(track, toSecond = 10) { advanceTimeBy(1_000) }
            val signal = Id(UUID.fromString("eeeeeeee-eeee-4eee-8eee-000000000019"))
            val early =
                rig.queue.request(
                    GuidanceRequest(
                        TrackingPhrases.FATIGUE_OVERLOAD,
                        GuidanceSource.FATIGUE,
                        triggerSignalId = signal,
                        expiresAfterMs = 10_000,
                    ),
                )
            advanceTimeBy(3_000)
            rig.harness.replay(track, fromSecond = 11, toSecond = 500) { advanceTimeBy(1_000) }
            val late =
                rig.queue.request(
                    GuidanceRequest(
                        TrackingPhrases.FATIGUE_OVERLOAD,
                        GuidanceSource.FATIGUE,
                        triggerSignalId = signal,
                        expiresAfterMs = 10_000,
                    ),
                )
            advanceTimeBy(3_000)

            assertEquals(
                TrackingPhrases.text(TrackingPhrases.FIRST_KM_OVERLOAD),
                (
                    rig.results.single {
                        it.ticket == early
                    } as GuidanceResult.Spoken
                ).text,
            )
            assertEquals("속도를 조금 줄여요", (rig.results.single { it.ticket == late } as GuidanceResult.Spoken).text)
            val logs =
                rig.queue.drainVoiceLogs() +
                    rig.harness.store.checkpoints
                        .flatMap { it.second?.voiceLogs.orEmpty() }
            assertTrue(logs.any { it.phraseKey == TrackingPhrases.FIRST_KM_OVERLOAD && it.triggerSignalId == signal })
        }

    @Test
    fun `같은 tick의 007 전환·008 안내·006 페이스 안내는 전환, 008, 페이스 순서다`() =
        rig(TrackingStarts.maintenance25Min()) { rig ->
            rig.harness.engine.begin()
            runCurrent()
            rig.queue.request(GuidanceRequest(TrackingPhrases.FAST, GuidanceSource.TRACKING, expiresAfterMs = 7_000))
            rig.queue.request(GuidanceRequest(TrackingPhrases.FATIGUE_OVERLOAD, GuidanceSource.FATIGUE, expiresAfterMs = 10_000))
            rig.queue.request(GuidanceRequest("interval.switch", GuidanceSource.INTERVAL))
            advanceTimeBy(6_000)

            assertEquals(listOf("이제 빠르게 달려요", TrackingPhrases.text(TrackingPhrases.FIRST_KM_OVERLOAD), "조금 빨라요"), rig.output.spoken)
        }
}
