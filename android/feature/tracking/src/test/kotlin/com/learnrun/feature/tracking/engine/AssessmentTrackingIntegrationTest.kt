package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.assessment.AssessmentPhrases
import com.learnrun.core.domain.assessment.AssessmentPlanFactory
import com.learnrun.core.domain.assessment.AssessmentRules
import com.learnrun.core.domain.assessment.AssessmentRunPolicy
import com.learnrun.core.domain.assessment.MeasurementCalculator
import com.learnrun.core.domain.assessment.model.AssessmentHudState
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.ZoneOffset
import java.util.UUID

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

    // S15P31E104-569: 멈춘 채 일시정지하고 재개하면 멈춤 구간이 열린 채 남아 이동 시간이 늘지 않고 측정이 잘렸다.
    @Test
    fun `멈춘 채 일시정지했다 20초 안에 재개하면 측정을 이어 가 이동 10분에 끝낸다`() =
        runTest(UnconfinedTestDispatcher()) {
            val base = TrackingStarts.firstAssessment()
            val request = base.copy(goalSnapshot = base.goalSnapshot!!.copy(goal = Goal(Axis.DURATION, durationMs = 120_000)))
            val h = EngineHarness(request, backgroundScope, policy = AssessmentRunPolicy)
            val track =
                TrackReplaySource.legs(
                    ReplayStream.SIGNAL_WAIT_30S,
                    listOf(
                        TrackReplaySource.Leg(300, 2.5, 90.0),
                        TrackReplaySource.Leg(15, 0.0, 90.0, spm = 0.0),
                        TrackReplaySource.Leg(400, 2.5, 90.0),
                    ),
                    jitterMeters = 1.0,
                )
            h.engine.begin()
            h.replay(track, toSecond = 310)
            assertTrue(h.events.contains(RunEvent.StoppedExcludedStarted))
            h.engine.pause()
            h.idle(10)
            h.engine.resume()
            h.replay(track, fromSecond = 321)

            assertTrue(h.engine.finished)
            val saved = h.store.finished.single()
            assertEquals(TrackingEndReason.GOAL, saved.trackingEndReason)
            val longest =
                saved.segments
                    .filter { it.kind == TrackSegmentKind.STOPPED_EXCLUDED }
                    .maxOfOrNull { Duration.between(it.startedAt, it.endedAt).seconds } ?: 0
            // 20초 이상 멈춤 구간이 남으면 결과 계산(MeasurementCalculator)이 측정을 자른다.
            assertTrue(longest < 20, "가장 긴 멈춤 ${longest}초")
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

    // 019 FR-008: 멈추면 HUD에 남은 초가 보이고, 일시정지 중에는 멈춤 시간을 세지 않아 20초 멈춤으로 끝나지 않는다.
    @Test
    fun `멈춘 채 일시정지하면 20초가 지나도 측정이 끝나지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.firstAssessment(), backgroundScope, policy = AssessmentRunPolicy)
            h.engine.begin()
            val track = TrackReplaySource.load(ReplayStream.SIGNAL_WAIT_30S)
            h.replay(track, toSecond = 130)
            val stopped =
                h.holder.snapshot.value!!
                    .policyView as AssessmentHudState
            val endsIn = stopped.stopEndsInMs
            assertNotNull(endsIn)
            assertTrue(endsIn!! in 1L..AssessmentRules.STOP_END_MS, "$endsIn")

            h.engine.pause()
            h.idle(20)
            assertFalse(h.engine.finished)
            val paused =
                h.holder.snapshot.value!!
                    .policyView as AssessmentHudState
            assertNull(paused.stopEndsInMs)
            assertEquals(stopped.movingMs, paused.movingMs)
        }

    // 2026-11-13(FR-006): 엔진은 일시정지로 측정을 끝내지 않는데 결과 계산만 20초 넘는 일시정지에서 측정을 잘랐다.
    @Test
    fun `일시정지를 30초 두고 다시 달려 끝내면 결과도 일시정지에서 자르지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val h = EngineHarness(TrackingStarts.firstAssessment(), backgroundScope, policy = AssessmentRunPolicy)
            h.engine.begin()
            val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)
            h.replay(track, toSecond = 300)
            h.engine.pause()
            h.idle(30)
            assertFalse(h.engine.finished)
            h.engine.resume()
            h.replay(track, fromSecond = 331, toSecond = 720)
            h.engine.finish(FinishReason.USER)

            val saved = h.store.finished.single()
            val record =
                AssessmentFixtures
                    .run(AssessmentFixtures.USER_12MIN.spec, 19, FixedClock(TrackReplaySource.DEFAULT_START, ZoneOffset.UTC), owner)
                    .copy(startedAt = TrackReplaySource.DEFAULT_START, tracking = saved)
            val result = MeasurementCalculator.compute(record, AssessmentPlanFactory.fromRun(record))

            assertEquals(MeasurementEndReason.USER, result.endReason)
            assertEquals(saved.distanceMeters, result.distanceMeters)
            val moving = MeasurementCalculator.movingMs(TrackReplaySource.DEFAULT_START, saved.endedAt!!, saved.segments, saved.pauses)
            assertEquals(moving, result.sustainedMs)
            assertTrue(result.sustainedMs > 10 * 60_000L, "버틴 시간 ${result.sustainedMs}ms")
        }

    private val owner = Id(UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-000000000565"))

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
            assertEquals(65_000L, walking.movingMs)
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
