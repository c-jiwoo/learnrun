package com.learnrun.feature.fatigue

import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.fixtures.fatigue.FatigueScenario
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import kotlin.random.Random

/**
 * SC-002: 신호 판정 시각부터 006이 재생을 시작한 `Spoken.at`까지 10초 이내, 같은 문구의 `Spoken.at` 간격은 90초 이상.
 * fake 음성의 재생 지연은 요청마다 0~8초(seed 고정)다. 휴대폰 피로·워치 심박 과강도 표본을 함께 확인한다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FatigueSpeechLatencyTest {
    private val signalScenarios =
        listOf(
            FatigueScenarios.cadenceDrop15Min(),
            FatigueScenarios.paceUnstable(),
            FatigueScenarios.sensitiveCheckIn(),
            FatigueScenarios.noCadenceSlowdown(),
            FatigueScenarios.noElevation(slowMinutes = 5.0),
            FatigueScenarios.longInterval(slowLastRecovery = true),
            FatigueScenarios.highHeartRate(),
            FatigueScenarios.hrGap40s(),
        )

    private suspend fun SessionHarness.drive(delay: (Int) -> Long) {
        var n = 0
        voice.delayMs = { delay(n++) }
        start()
        run()
    }

    @Test
    fun `재생 지연 0~8초에서 신호마다 10초 안에 말하고 같은 문구는 90초 넘게 띄운다`() =
        runTest(UnconfinedTestDispatcher()) {
            signalScenarios.forEach { scenario: FatigueScenario ->
                val harness = SessionHarness(backgroundScope, scenario)
                val random = Random(FatigueScenarios.SEED)
                harness.drive { random.nextLong(0, 8_001) }

                val opened = harness.events.filter { it.second.endedAt == null }
                assertTrue(opened.isNotEmpty(), scenario.name)
                val spoken =
                    harness.voice.requests.zip(harness.voice.outcomes).mapNotNull { (request, result) ->
                        (result as? GuidanceResult.Spoken)?.let {
                            request.second to
                                it
                        }
                    }
                opened.forEach { (judgedAt, signal) ->
                    val first = spoken.first { it.first.triggerSignalId == signal.id }.second
                    val latency = Duration.between(judgedAt, first.at).toMillis()
                    assertTrue(latency in 0..10_000, "${scenario.name}: $latency ms")
                }
                spoken.groupBy { it.first.phraseKey }.forEach { (key, list) ->
                    list.map { it.second.at }.zipWithNext().forEach { (a, b) ->
                        assertTrue(Duration.between(a, b).toMillis() >= 90_000, "${scenario.name} $key")
                    }
                }
            }
        }

    @Test
    fun `재생 지연이 12초면 만료로 건너뛰고 발화로 세지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val harness = SessionHarness(backgroundScope, FatigueScenarios.cadenceDrop15Min())
            harness.drive { 12_000L }

            assertTrue(harness.voice.outcomes.isNotEmpty())
            assertEquals(0, harness.voice.outcomes.count { it is GuidanceResult.Spoken })
        }
}
