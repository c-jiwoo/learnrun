package com.learnrun.core.data.tracking

import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.tracking.MetronomeSetting
import com.learnrun.core.domain.tracking.MetronomeTargetSource
import com.learnrun.core.domain.tracking.RunPolicyKey
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.RunWarnings
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.RecordingSyncCoordinator
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import com.learnrun.core.fixtures.tracking.TrackingStarts
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.ZoneId

/** 006 저장 테스트 공통 준비. in-memory 계정 DB에 run 하나를 시작해 두고 세션 행을 만든다. */
class TrackingStore(
    val account: TestAccount = TestAccount.open(),
) {
    val clock = FixedClock(TrackReplaySource.DEFAULT_START, ZoneId.of("Asia/Seoul"))
    val ids = SeededIdGenerator(6)
    val outbox = OutboxWriter(ids)
    val runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
    val sync = RecordingSyncCoordinator()
    val writer = RunCheckpointWriter(account.databases, runs, sync)

    suspend fun startRun(runId: RunId = TrackingStarts.RUN_ID): RunId {
        val started = runs.start(TrackingStarts.maintenance25Min(runId = runId).copy(startedAt = null))
        check(started is DomainResult.Success) { "run 시작 실패: $started" }
        return started.value
    }

    fun session(
        runId: RunId,
        elapsedMs: Long = 0,
    ): RunSessionRecord =
        RunSessionRecord(
            runId = runId,
            policy = RunPolicyKey.STAGE,
            kind = RunKind.MAINTENANCE,
            mode = RunMode.PHONE,
            state = RunSessionState.RUNNING,
            pauseKind = null,
            pausedAt = null,
            autoPauseEnabled = true,
            startedAt = TrackReplaySource.DEFAULT_START,
            startElapsedNanos = 0,
            bootCount = 1,
            lastCheckpointAt = TrackReplaySource.DEFAULT_START.plusMillis(elapsedMs),
            lastCheckpointElapsedNanos = elapsedMs * 1_000_000,
            elapsedMs = elapsedMs,
            movingMs = elapsedMs,
            distanceMeters = elapsedMs / 1_000 * 2.5,
            currentContinuousMs = elapsedMs,
            maxContinuousMovingMs = elapsedMs,
            durationGoalAchieved = false,
            goalCompletedAt = null,
            nextSplitIndex = 0,
            lastPointSeq = -1,
            lastCadenceSeq = -1,
            lastHeartRateSeq = -1,
            lastSegmentSeq = -1,
            stepCounterBase = 1_000.0,
            cadenceSource = null,
            paceCoachState = null,
            metronome = MetronomeSetting(false, 170, MetronomeTargetSource.DEFAULT, false),
            policyState = null,
            warnings = RunWarnings(),
            ruleVersion = "tracking-1",
        )

    fun points(seqs: IntRange): List<RoutePoint> =
        seqs.map { seq ->
            RoutePoint(seq, at(seq), 37.526 + seq * 0.00002, 126.925, 10.0, 4.0)
        }

    fun patch(
        seqs: IntRange,
        elapsedMs: Long = (seqs.last + 1) * 1_000L,
    ): TrackingPatch =
        TrackingPatch(
            elapsedMs = elapsedMs,
            movingMs = elapsedMs,
            maxContinuousMovingMs = elapsedMs,
            durationGoalAchieved = false,
            distanceMeters = elapsedMs / 1_000 * 2.5,
            averagePaceSecPerKm = 400.0,
            stepCount = elapsedMs / 1_000 * 3,
            routePoints = points(seqs),
            trackingRuleVersion = "tracking-1",
        )

    /** 지금 저장된 tracking에 종료 시각만 넣은 확정 값. */
    suspend fun finished(
        runId: RunId,
        endedAt: Instant = at(30),
    ): TrackingResult =
        TrackingResult(
            runs
                .observe(runId)
                .first()!!
                .tracking
                .copy(endedAt = endedAt),
        )

    fun close() = account.close()

    companion object {
        fun at(second: Int): Instant = TrackReplaySource.DEFAULT_START.plusSeconds(second.toLong())

        val OTHER_RUN_ID: Id = Id(java.util.UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000007"))
    }
}
