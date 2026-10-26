package com.learnrun.app.fatigue

import com.learnrun.core.domain.fatigue.FatiguePhrases
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.tracking.TrackingPhrases
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TrackingIntegrationTest {
    @Test
    fun `같은 시각의 실제 큐가 전환 피로 페이스 순서로 재생한다`() =
        runTest {
            val h = FatigueIntegrationHarness(this)
            try {
                h.start()
                h.seconds(1)
                val before = h.spoken.size
                h.queue.request(
                    com.learnrun.core.domain.tracking.GuidanceRequest(
                        TrackingPhrases.FAST,
                        com.learnrun.core.domain.tracking.GuidanceSource.TRACKING,
                    ),
                )
                h.queue.request(
                    com.learnrun.core.domain.tracking.GuidanceRequest(
                        FatiguePhrases.UNSTABLE,
                        com.learnrun.core.domain.tracking.GuidanceSource.FATIGUE,
                    ),
                )
                h.queue.request(
                    com.learnrun.core.domain.tracking.GuidanceRequest(
                        com.learnrun.core.domain.interval.IntervalPhrases.SWITCH_RECOVERY,
                        com.learnrun.core.domain.tracking.GuidanceSource.INTERVAL,
                    ),
                )
                advanceTimeBy(1_000)
                runCurrent()
                assertEquals(
                    listOf(
                        com.learnrun.core.domain.interval.IntervalPhrases
                            .text(com.learnrun.core.domain.interval.IntervalPhrases.SWITCH_RECOVERY),
                        FatiguePhrases.VOICE.getValue(FatiguePhrases.UNSTABLE),
                        TrackingPhrases.text(TrackingPhrases.FAST),
                    ),
                    h.spoken.drop(before),
                )
            } finally {
                h.close()
            }
        }

    @Test
    fun `실제 1Hz 입력이 008 피로 신호와 메트로놈 요청과 음성 로그로 이어진다`() =
        runTest {
            val h = FatigueIntegrationHarness(this)
            try {
                h.start()
                h.seconds(15 * 60)
                h.seconds(5 * 60, pace = 480.0, cadence = 155.0)
                val run = h.finish()
                assertEquals(1200, h.samples.size)
                val signal = h.signalsBeforeFinish.first { it.kind == FatigueSignalKind.FATIGUE }
                assertTrue(run.tracking.fatigueSignals.any { it.id == signal.id }, "006 종료 저장이 008 피로 신호를 지웠다")
                assertTrue(h.external.any { it.id == signal.id }, "실제 runner가 onExternalSignal로 전달해야 한다")
                assertTrue(h.emitted.any { it.id == signal.id })
                assertTrue(h.metronomeStarts.isNotEmpty())
                assertTrue(
                    h.requests.any { it.phraseKey == FatiguePhrases.CADENCE && it.metronomeRequested && it.triggerSignalId == signal.id },
                )
                assertTrue(run.tracking.voiceLogs.any { it.phraseKey == FatiguePhrases.CADENCE && it.triggerSignalId == signal.id })
                assertTrue(signal.spoken)
            } finally {
                h.close()
            }
        }

    @Test
    fun `실제 과강도 신호가 첫 1km 문구로 재생되고 원래 신호 id를 저장한다`() =
        runTest {
            val h = FatigueIntegrationHarness(this, mode = com.learnrun.core.domain.model.RunMode.PHONE_WATCH)
            try {
                h.start()
                h.seconds(6 * 60, pace = 600.0, heartRate = 190)
                val run = h.finish()
                val signal = h.signalsBeforeFinish.first { it.kind == FatigueSignalKind.OVERLOAD }
                assertTrue(run.tracking.fatigueSignals.any { it.id == signal.id }, "006 종료 저장이 008 과강도 신호를 지웠다")
                assertTrue(run.tracking.distanceMeters < 1000)
                assertTrue(h.requests.any { it.phraseKey == FatiguePhrases.OVERLOAD && it.triggerSignalId == signal.id })
                assertTrue(
                    run.tracking.voiceLogs.any { it.phraseKey == TrackingPhrases.FIRST_KM_OVERLOAD && it.triggerSignalId == signal.id },
                )
            } finally {
                h.close()
            }
        }
}
