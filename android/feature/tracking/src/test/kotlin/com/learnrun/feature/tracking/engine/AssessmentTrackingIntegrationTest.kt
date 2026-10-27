package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.assessment.AssessmentPhrases
import com.learnrun.core.domain.assessment.AssessmentRunPolicy
import com.learnrun.core.domain.assessment.model.AssessmentHudState
import com.learnrun.core.domain.assessment.model.SegmentKind
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** T063: 센서 재생 대역과 실제 006 엔진·003 정책을 연결한다. 음성은 재생 요청까지만 검증한다. */
@OptIn(ExperimentalCoroutinesApi::class)
class AssessmentTrackingIntegrationTest {
    @Test
    fun `목표가 없으면 실제 엔진이 안전 상한에 종료하고 해당 cue를 요청한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val base = TrackingStarts.firstAssessment(autoPause = false, safetyLimitMs = 30_000)
            val request = base.copy(goalSnapshot = base.goalSnapshot!!.copy(goal = null))
            val h = EngineHarness(request, backgroundScope, policy = AssessmentRunPolicy)
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS), toSecond = 60)
            assertTrue(h.engine.finished)
            assertEquals(
                TrackingEndReason.SAFETY_LIMIT,
                h.store.finished
                    .single()
                    .trackingEndReason,
            )
            assertEquals(1, h.voice.requests.count { it.phraseKey == AssessmentPhrases.SAFETY_LIMIT })
        }

    @Test
    fun `실제 엔진의 20초 멈춤 종료는 자동 일시정지 설정과 무관하다`() =
        runTest(UnconfinedTestDispatcher()) {
            for (autoPause in listOf(false, true)) {
                val h = EngineHarness(TrackingStarts.firstAssessment(autoPause = autoPause), backgroundScope, policy = AssessmentRunPolicy)
                h.engine.begin()
                h.replay(TrackReplaySource.load(ReplayStream.SIGNAL_WAIT_30S))
                assertTrue(h.engine.finished)
                assertEquals(
                    TrackingEndReason.STOP,
                    h.store.finished
                        .single()
                        .trackingEndReason,
                )
                assertEquals(1, h.voice.requests.count { it.phraseKey == AssessmentPhrases.STOPPED })
            }
        }

    @Test
    fun `실제 추적 루프는 측정 목표 도달로 자동 종료하고 시작과 종료 cue를 한 번 요청한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val base = TrackingStarts.firstAssessment(autoPause = false)
            val request = base.copy(goalSnapshot = base.goalSnapshot!!.copy(goal = Goal(Axis.DURATION, durationMs = 120_000)))
            val h = EngineHarness(request, backgroundScope, policy = AssessmentRunPolicy)
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS), toSecond = 180)

            assertTrue(h.engine.finished)
            val saved = h.store.finished.single()
            assertEquals(TrackingEndReason.GOAL, saved.trackingEndReason)
            assertNull(saved.completed)
            assertEquals(1, h.voice.requests.count { it.phraseKey == AssessmentPhrases.START })
            assertEquals(1, h.voice.requests.count { it.phraseKey == AssessmentPhrases.GOAL_REACHED })
            assertEquals(1, h.events.count { it is RunEvent.Finished })
        }

    @Test
    fun `걷고 달리기 구간은 엔진 HUD와 cue가 함께 바뀌고 사용자 종료도 보존한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val base = TrackingStarts.firstAssessment(autoPause = false)
            val request =
                base.copy(
                    goalSnapshot = base.goalSnapshot!!.copy(goal = null, assessmentConfiguration = AssessmentConfiguration.WALK_RUN),
                )
            val h = EngineHarness(request, backgroundScope, policy = AssessmentRunPolicy)
            h.engine.begin()
            val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)
            h.replay(track, toSecond = 65)
            val walking =
                h.holder.snapshot.value!!
                    .policyView as AssessmentHudState
            assertEquals(SegmentKind.WALK, walking.segment)
            assertEquals(65_000L, walking.elapsedMs)
            assertTrue(walking.distanceMeters > 0)
            h.replay(track, fromSecond = 66, toSecond = 125)
            assertEquals(
                SegmentKind.RUN,
                (
                    h.holder.snapshot.value!!
                        .policyView as AssessmentHudState
                ).segment,
            )
            assertEquals(1, h.voice.requests.count { it.phraseKey == AssessmentPhrases.START })
            assertEquals(1, h.voice.requests.count { it.phraseKey == AssessmentPhrases.SEGMENT_WALK })
            assertEquals(1, h.voice.requests.count { it.phraseKey == AssessmentPhrases.SEGMENT_RUN })
            h.engine.finish(FinishReason.USER)
            assertEquals(
                TrackingEndReason.USER,
                h.store.finished
                    .single()
                    .trackingEndReason,
            )
        }
}
