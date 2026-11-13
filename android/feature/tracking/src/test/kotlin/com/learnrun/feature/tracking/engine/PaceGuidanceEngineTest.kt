package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.SkipReason
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** request 반환 전에 결과가 오는 구현도 실제 발화·생략으로 정확히 연결하는지 확인한다. */
class PaceGuidanceEngineTest {
    private class ImmediateVoice : VoiceGuidance {
        lateinit var result: (GuidanceResult) -> Unit
        val requests = mutableListOf<GuidanceRequest>()
        override val results = MutableSharedFlow<GuidanceResult>()

        override fun request(req: GuidanceRequest): GuidanceTicket {
            requests += req
            val ticket = GuidanceTicket(requests.size.toLong())
            result(GuidanceResult.Skipped(ticket, SkipReason.VOICE_DISABLED))
            return ticket
        }
    }

    @Test
    fun `즉시 생략 결과를 잃지 않고 20초 간격으로 최초 빠름 안내를 재시도한다`() =
        runTest {
            val voice = ImmediateVoice()
            val start =
                TrackingStarts.stage(
                    Goal(Axis.DURATION, durationMs = 1_500_000),
                    RunKind.MAINTENANCE,
                    TrackReplaySource.DEFAULT_START,
                    TrackingStarts.RUN_ID,
                    PaceRange(600.0, 630.0),
                    RunMode.PHONE,
                    emptyList(),
                )
            val harness = EngineHarness(start, backgroundScope, guidance = voice)
            voice.result = harness.engine::onGuidanceResult
            harness.engine.begin()
            harness.replay(TrackReplaySource.load(ReplayStream.LONG_RUN_6H), toSecond = 80)
            val pace = voice.requests.filter { it.phraseKey.startsWith("pace.") }
            assertEquals(4, pace.size)
            assertEquals(setOf(TrackingPhrases.FIRST_KM), pace.map { it.phraseKey }.toSet())
        }
}
