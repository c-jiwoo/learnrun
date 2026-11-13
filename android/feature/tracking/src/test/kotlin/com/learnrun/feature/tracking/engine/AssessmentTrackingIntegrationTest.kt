package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.assessment.AssessmentPhrases
import com.learnrun.core.domain.assessment.AssessmentRunPolicy
import com.learnrun.core.domain.assessment.MeasurementCalculator
import com.learnrun.core.domain.assessment.model.AssessmentHudState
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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

/** T063: 센서 재생 대역과 실제 006 엔진·003 정책을 연결한다. 음성은 재생 요청까지만 검증한다. */
@OptIn(ExperimentalCoroutinesApi::class)
class AssessmentTrackingIntegrationTest {
    @Test
    fun `목표가 없으면 실제 엔진이 안전 상한에 종료하고 해당 cue를 요청한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val base = TrackingStarts.firstAssessment(safetyLimitMs = 30_000)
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
    fun `실제 엔진은 20초 멈춤에 측정을 끝낸다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.firstAssessment(), backgroundScope, policy = AssessmentRunPolicy)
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

    // 2026-11-13(FR-006, US1-9): 화면은 계속 재는데 결과만 일시정지 지점에서 잘리던 문제. 일시정지도 20초에 끝낸다.
    @Test
    fun `일시정지를 20초 넘게 두면 실제 엔진이 일시정지를 누른 시각을 기준으로 측정을 끝낸다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.firstAssessment(), backgroundScope, policy = AssessmentRunPolicy)
            h.engine.begin()
            h.replay(TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS), toSecond = 300)
            h.engine.pause()
            h.idle(19)
            assertFalse(h.engine.finished)
            h.idle(6)

            assertTrue(h.engine.finished)
            val saved = h.store.finished.single()
            assertEquals(TrackingEndReason.STOP, saved.trackingEndReason)
            assertEquals(1, h.voice.requests.count { it.phraseKey == AssessmentPhrases.STOPPED })
            val pausedAt = saved.pauses.single().startedAt
            assertEquals(300L, Duration.between(TrackReplaySource.DEFAULT_START, pausedAt).seconds)
            // 결과 계산이 자르는 지점(일시정지 시작)까지의 이동 시간이 버틴 시간이다.
            val sustained = MeasurementCalculator.movingMs(TrackReplaySource.DEFAULT_START, pausedAt, saved.segments, saved.pauses)
            assertTrue(sustained in 295_000L..300_000L, "버틴 시간 ${sustained}ms")
        }

    @Test
    fun `일시정지 20초 안에 다시 달리면 측정을 이어 가고 쉰 시간은 이동 시간에서 뺀다`() =
        runTest(UnconfinedTestDispatcher()) {
            val base = TrackingStarts.firstAssessment()
            val request = base.copy(goalSnapshot = base.goalSnapshot!!.copy(goal = Goal(Axis.DURATION, durationMs = 120_000)))
            val h = EngineHarness(request, backgroundScope, policy = AssessmentRunPolicy)
            h.engine.begin()
            val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)
            h.replay(track, toSecond = 300)
            h.engine.pause()
            h.idle(10)
            assertFalse(h.engine.finished)
            h.engine.resume()
            h.replay(track, fromSecond = 311, toSecond = 700)

            assertTrue(h.engine.finished)
            val saved = h.store.finished.single()
            assertEquals(TrackingEndReason.GOAL, saved.trackingEndReason)
            // 이동 10분은 쉰 10초만큼 늦게 찬다.
            val endedAfter = Duration.between(TrackReplaySource.DEFAULT_START, saved.endedAt).seconds
            assertTrue(endedAfter in 609L..615L, "종료 ${endedAfter}초")
        }

    @Test
    fun `실제 추적 루프는 목표에 닿아도 이동 10분을 채운 뒤 자동 종료하고 시작과 종료 cue를 한 번 요청한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val base = TrackingStarts.firstAssessment()
            val request = base.copy(goalSnapshot = base.goalSnapshot!!.copy(goal = Goal(Axis.DURATION, durationMs = 120_000)))
            val h = EngineHarness(request, backgroundScope, policy = AssessmentRunPolicy)
            h.engine.begin()
            val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)
            h.replay(track, toSecond = 300)
            // 2분 목표는 이미 넘었지만 이동 10분 전이라 끝나지 않는다(FR-002).
            assertFalse(h.engine.finished)
            h.replay(track, fromSecond = 301, toSecond = 660)

            assertTrue(h.engine.finished)
            val saved = h.store.finished.single()
            assertEquals(TrackingEndReason.GOAL, saved.trackingEndReason)
            assertNull(saved.completed)
            assertEquals(1, h.voice.requests.count { it.phraseKey == AssessmentPhrases.START })
            assertEquals(1, h.voice.requests.count { it.phraseKey == AssessmentPhrases.GOAL_REACHED })
            assertEquals(1, h.events.count { it is RunEvent.Finished })
        }

    @Test
    fun `2026-11-09 전에 시작한 걷고 달리기 run은 구간 cue 없이 시작 안내만 내고 사용자 종료도 보존한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val base = TrackingStarts.firstAssessment()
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
            assertEquals(65_000L, walking.elapsedMs)
            assertTrue(walking.distanceMeters > 0)
            h.replay(track, fromSecond = 66, toSecond = 125)
            // 걷기·달리기 구간을 되살리지 않으므로(003 T141) 구간 전환 안내는 없다.
            assertEquals(1, h.voice.requests.count { it.phraseKey == AssessmentPhrases.START })
            assertTrue(h.voice.requests.none { it.phraseKey.startsWith("assessment.segment") })
            h.engine.finish(FinishReason.USER)
            assertEquals(
                TrackingEndReason.USER,
                h.store.finished
                    .single()
                    .trackingEndReason,
            )
        }
}
