package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.TrackingPhrases
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T190: 러닝 화면의 코칭 음소거가 엔진까지 이어져 페이스 안내만 끄는지 본다(006 FR-041).
@OptIn(ExperimentalCoroutinesApi::class)
class RunEngineCoachingMuteTest {
    private val track = TrackReplaySource.load(ReplayStream.SPRINT_THEN_EASY)
    private val pacePhrases =
        setOf(
            TrackingPhrases.FIRST_KM,
            TrackingPhrases.FAST,
            TrackingPhrases.IN_RANGE,
            TrackingPhrases.SWAY,
            TrackingPhrases.SLOW_EXIT,
            TrackingPhrases.BACK_IN_RANGE,
        )

    @Test
    fun `음소거를 켜지 않으면 페이스 안내가 나온다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.replay(track)
            h.engine.finish(FinishReason.USER)

            assertTrue(
                h.voice.requests.any { it.phraseKey in pacePhrases },
                h.voice.requests
                    .map { it.phraseKey }
                    .toString(),
            )
        }

    @Test
    fun `음소거를 켜면 페이스 안내만 끄고 스냅샷과 저장 상태에 남긴다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.maintenance25Min(), backgroundScope)
            h.engine.begin()
            h.engine.setCoachingMuted(true)
            assertEquals(
                true,
                h.holder.snapshot.value!!
                    .coachingMuted,
            )

            h.replay(track)
            val saved = h.store.active()?.paceCoachState
            h.engine.finish(FinishReason.USER)

            assertTrue(
                h.voice.requests.none { it.phraseKey in pacePhrases },
                h.voice.requests
                    .map { it.phraseKey }
                    .toString(),
            )
            // 1km 구간 안내처럼 페이스 상태가 아닌 안내는 그대로 나간다.
            assertTrue(h.voice.requests.any { it.phraseKey == TrackingPhrases.SPLIT_KM })
            // 이어 달리기로 복원할 PaceCoach 상태에 음소거가 들어 있다.
            assertTrue(saved?.contains("\"muted\":true") == true, saved)
        }
}
