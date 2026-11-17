package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.assessment.AssessmentRunPolicy
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.NoPolicyInput
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.RunPolicyKey
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.StagePolicyInput
import com.learnrun.core.domain.tracking.StageRunPolicy
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.tracking.ReplayClock
import com.learnrun.core.fixtures.tracking.ReplayStream
import com.learnrun.core.fixtures.tracking.ReplayTrack
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.UUID

// T028: 앱이 꺼졌다 다시 열렸을 때 이어 달리기 판단(research 13절, FR-005).
@OptIn(ExperimentalCoroutinesApi::class)
class RunRecoveryTest {
    private val track = TrackReplaySource.load(ReplayStream.TRACK_400M_5LAPS)

    /** run 하나를 [seconds]초 달리다 프로세스가 죽은 상황. */
    private class Crashed(
        val request: StartRequest,
        assessmentPolicy: RunPolicy = RecordingPolicy(),
        // 달리는 동안 쓸 스테이지 정책. 복구(RunRecovery)는 늘 실제 [StageRunPolicy]를 쓴다.
        private val stagePolicy: RunPolicy = StageRunPolicy,
        // 시작 때 넣은 정책 입력. 자동 종료를 끈 러닝은 StagePolicyInput(false)다(2026-11-17).
        private val policyInput: PolicyInput = NoPolicyInput,
    ) {
        val clock = ReplayClock()
        val runs = InMemoryRunRepository(Id(UUID.fromString("11111111-1111-4111-8111-000000000006")), clock, SeededIdGenerator(6))
        val store = FakeRunSessionStore(runs)
        val permissions =
            FakePermissionStateProvider(
                clock,
                FakePermissionStateProvider.deniedState(clock).copy(location = LocationPermission.WHILE_IN_USE),
            )
        val policies: Map<String, RunPolicy> = mapOf("STAGE" to StageRunPolicy, "ASSESSMENT" to assessmentPolicy)
        lateinit var harness: EngineHarness

        suspend fun crash(
            scope: CoroutineScope,
            seconds: Long,
            track: ReplayTrack,
        ) {
            runs.start(request)
            harness =
                EngineHarness(
                    request,
                    scope,
                    policy =
                        if (RunPolicyKey.of(request.kind) == RunPolicyKey.STAGE) {
                            stagePolicy
                        } else {
                            policies.getValue(RunPolicyKey.of(request.kind).name)
                        },
                    clock = clock,
                    store = store,
                    policyInput = policyInput,
                )
            harness.engine.begin()
            harness.replay(track, toSecond = seconds)
        }

        fun recovery() = RunRecovery(store, runs, permissions, policies, clock, clock, TrackingRuleConfig.DEFAULT)
    }

    private suspend fun crashed(
        request: StartRequest,
        scope: CoroutineScope,
        seconds: Long = 25,
        stagePolicy: RunPolicy = StageRunPolicy,
        policyInput: PolicyInput = NoPolicyInput,
    ): Crashed = Crashed(request, stagePolicy = stagePolicy, policyInput = policyInput).also { it.crash(scope, seconds, track) }

    @Test fun `실제 측정 정책도 20초 초과 공백을 마지막 저장 지점에서 닫는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val c = Crashed(TrackingStarts.firstAssessment(), AssessmentRunPolicy)
            c.crash(backgroundScope, 25, track)
            c.clock.advanceMs(30_000)
            val plan = c.recovery().assess() as RunRecovery.Plan.Close
            assertEquals(FinishReason.APP_EXIT, plan.reason)
            assertEquals(DomainResult.Success(Unit), c.recovery().close(plan.session, plan.reason))
            val record = c.runs.observe(TrackingStarts.RUN_ID).first()!!
            assertNull(record.tracking.completed)
            assertEquals(plan.session.lastCheckpointAt, record.endedAt)
        }

    @Test fun `실제 측정 정책은 저장된 계획으로 재개하며 시작 안내를 반복하지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val c = Crashed(TrackingStarts.firstAssessment(), AssessmentRunPolicy)
            c.crash(backgroundScope, 25, track)
            c.clock.advanceMs(10_000)
            val plan = c.recovery().assess() as RunRecovery.Plan.Ask
            val resumed =
                EngineHarness(
                    c.request,
                    backgroundScope,
                    policy = AssessmentRunPolicy,
                    session = plan.session,
                    restored = plan.record.tracking,
                    clock = c.clock,
                    store = c.store,
                )
            resumed.engine.resumeAfterGap(plan.gapMs)
            assertTrue(resumed.voice.requests.isEmpty())
            resumed.engine.finish(FinishReason.USER)
            val record = c.runs.observe(TrackingStarts.RUN_ID).first()!!
            assertNull(record.tracking.completed)
            assertEquals(plan.session.movingMs, record.tracking.movingMs)
        }

    private fun holdDistance80(): StartRequest {
        val base = TrackingStarts.distance5Km()
        return base.copy(
            goalSnapshot =
                base.goalSnapshot!!.copy(
                    goal =
                        com.learnrun.core.domain.model.Goal(
                            com.learnrun.core.domain.model.Axis.DISTANCE,
                            distanceMeters = 80.0,
                        ),
                ),
            startSnapshot =
                base.startSnapshot!!.copy(
                    journeyId = TrackingStarts.LADDER_ID,
                    journeyKind = com.learnrun.core.domain.model.stage.JourneyKind.HOLD,
                    stageRuleVersion = "stage-2.0.0",
                    targetDistanceMeters = 80.0,
                ),
        )
    }

    @Test
    fun `목표를 채운 뒤 위치 권한이 회수돼도 복구는 목표 달성 시점의 GOAL로 닫는다`() =
        runTest(UnconfinedTestDispatcher()) {
            // 기록의 실제 끝은 목표를 채운 때다. 권한 회수 검사보다 GOAL 분기가 먼저다(FR-025).
            val c = crashed(holdDistance80(), backgroundScope, seconds = 40, stagePolicy = KeepRecordingStagePolicy)
            c.permissions.updateOs { it.copy(location = LocationPermission.NONE) }

            val plan = c.recovery().assess() as RunRecovery.Plan.Close

            assertEquals(FinishReason.GOAL, plan.reason)
        }

    @Test
    fun `목표를 채운 뒤 일시정지 상태로 저장된 세션도 이어 달리기를 묻지 않고 GOAL로 닫는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val c = crashed(holdDistance80(), backgroundScope, seconds = 40, stagePolicy = KeepRecordingStagePolicy)
            c.harness.engine.pause()
            assertEquals(RunSessionState.PAUSED, c.store.active()!!.state)

            val plan = c.recovery().assess() as RunRecovery.Plan.Close

            assertEquals(FinishReason.GOAL, plan.reason)
            assertEquals(DomainResult.Success(Unit), c.recovery().close(plan.session, plan.reason))
            assertEquals(
                TrackingEndReason.GOAL,
                c.runs
                    .observe(TrackingStarts.RUN_ID)
                    .first()!!
                    .tracking.trackingEndReason,
            )
        }

    @Test
    fun `목표를 채운 직후 강제 종료되면 이어 달리기를 묻지 않고 저장된 최장 거리로 GOAL 종료한다`() =
        runTest(UnconfinedTestDispatcher()) {
            val request = holdDistance80()
            // 자동 종료(FR-025)가 저장되기 전에 프로세스가 죽은 상황이다. 달리는 동안은 자동 종료를 끈 정책으로 목표 뒤까지 중간 저장한다.
            val c = crashed(request, backgroundScope, seconds = 40, stagePolicy = KeepRecordingStagePolicy)
            val session = c.store.active()!!
            assertTrue(session.maxContinuousDistanceMeters!! >= 80.0)
            assertNotNull(session.goalCompletedAt)

            val plan = c.recovery().assess() as RunRecovery.Plan.Close
            assertEquals(FinishReason.GOAL, plan.reason)
            assertEquals(DomainResult.Success(Unit), c.recovery().close(plan.session, plan.reason))
            val tracking =
                c.runs
                    .observe(TrackingStarts.RUN_ID)
                    .first()!!
                    .tracking
            assertEquals(session.maxContinuousDistanceMeters, tracking.maxContinuousDistanceMeters)
            assertEquals(true, tracking.completed)
            assertEquals(TrackingEndReason.GOAL, tracking.trackingEndReason)
            assertEquals(session.goalCompletedAt, tracking.goalCompletedAt)
        }

    @Test
    fun `자동 종료를 끈 러닝은 목표를 채운 뒤 끊겨도 GOAL로 닫지 않고 이어 달리기를 묻는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val c = crashed(holdDistance80(), backgroundScope, seconds = 40, policyInput = StagePolicyInput(autoFinish = false))
            assertNotNull(c.store.active()!!.goalCompletedAt)

            val plan = c.recovery().assess()

            assertTrue(plan is RunRecovery.Plan.Ask, plan.toString())
        }

    @Test
    fun `일반 달리기는 공백 길이와 관계없이 묻는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val c = crashed(TrackingStarts.maintenance25Min(), backgroundScope)
            c.clock.advanceMs(3 * 60 * 60_000L)

            val plan = c.recovery().assess() as RunRecovery.Plan.Ask

            assertEquals(TrackingStarts.RUN_ID, plan.prompt.runId)
            // 마지막 저장(20초)부터 3시간 5초가 지났다.
            assertEquals(3 * 60 * 60_000L + 5_000, plan.gapMs)
        }

    @Test
    fun `측정 공백 15초는 이어서 재고 공백은 APP_GAP으로 남아 이동 시간·거리에 들어가지 않는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val c = crashed(TrackingStarts.firstAssessment(), backgroundScope)
            c.clock.advanceMs(10_000)
            val plan = c.recovery().assess() as RunRecovery.Plan.Ask
            assertEquals(15_000L, plan.gapMs)

            val resumed =
                EngineHarness(
                    c.request,
                    backgroundScope,
                    policy = c.policies.getValue("ASSESSMENT"),
                    session = plan.session,
                    restored = plan.record.tracking,
                    clock = c.clock,
                    store = c.store,
                )
            resumed.engine.resumeAfterGap(plan.gapMs)
            resumed.engine.finish(FinishReason.USER)

            val record = c.runs.observe(TrackingStarts.RUN_ID).first()!!
            val gap = record.tracking.segments.single { it.kind == TrackSegmentKind.APP_GAP }
            assertEquals(Duration.ofSeconds(15), Duration.between(gap.startedAt, gap.endedAt))
            assertEquals(plan.session.movingMs, record.tracking.movingMs)
            assertEquals(plan.session.distanceMeters, record.tracking.distanceMeters, 1e-9)
            // 같은 runId, 시작 조건 그대로.
            assertEquals(c.request.startSnapshot!!.targetPace, record.start.targetPace)
            assertEquals(TrackReplaySource.DEFAULT_START, record.startedAt)
        }

    @Test
    fun `측정 공백 35초는 묻지 않고 마지막 저장 지점에서 APP_EXIT로 끝낸다`() =
        runTest(UnconfinedTestDispatcher()) {
            val c = crashed(TrackingStarts.firstAssessment(), backgroundScope)
            c.clock.advanceMs(30_000)

            val plan = c.recovery().assess() as RunRecovery.Plan.Close
            assertEquals(FinishReason.APP_EXIT, plan.reason)
            assertEquals(DomainResult.Success(Unit), c.recovery().close(plan.session, plan.reason))

            val record = c.runs.observe(TrackingStarts.RUN_ID).first()!!
            assertEquals(TrackingEndReason.APP_EXIT, record.tracking.trackingEndReason)
            assertEquals(plan.session.lastCheckpointAt, record.tracking.endedAt)
            assertNull(c.store.active())
        }

    @Test
    fun `위치 권한이 없으면 묻지 않고 PERMISSION_REVOKED로 끝낸다`() =
        runTest(UnconfinedTestDispatcher()) {
            val c = crashed(TrackingStarts.maintenance25Min(), backgroundScope)
            c.permissions.updateOs { it.copy(location = LocationPermission.NONE) }

            val plan = c.recovery().assess() as RunRecovery.Plan.Close

            assertEquals(FinishReason.PERMISSION_REVOKED, plan.reason)
        }

    @Test
    fun `24시간 동안 답이 없으면 다음 실행에 APP_EXIT로 닫는다`() =
        runTest(UnconfinedTestDispatcher()) {
            val c = crashed(TrackingStarts.maintenance25Min(), backgroundScope)
            c.clock.advanceMs(25 * 60 * 60_000L)

            val plan = c.recovery().assess() as RunRecovery.Plan.Close

            assertEquals(FinishReason.APP_EXIT, plan.reason)
        }

    @Test
    fun `재부팅해 boot count가 바뀌면 공백을 wall clock으로 잰다`() =
        runTest(UnconfinedTestDispatcher()) {
            val c = crashed(TrackingStarts.maintenance25Min(), backgroundScope)
            c.clock.reboot(Duration.ofMinutes(2))

            val plan = c.recovery().assess() as RunRecovery.Plan.Ask

            // 마지막 저장(20초) 뒤 5초 달리다 꺼지고 2분 쉬었다.
            assertEquals(5_000L + 120_000, plan.gapMs)
            assertTrue(plan.session.bootCount != c.clock.bootCount())
        }
}
