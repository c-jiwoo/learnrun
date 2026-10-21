package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.tracking.MetronomeSetting
import com.learnrun.core.domain.tracking.MetronomeTargetSource
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.RunWarnings
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import java.time.Duration

/** 시작 버튼 때 만드는 `run_sessions` 첫 행. 메트로놈은 꺼짐으로 시작한다(data-model 4절). */
object RunSessions {
    fun fresh(
        context: RunContext,
        clock: Clock,
        monotonic: MonotonicClock,
        config: TrackingRuleConfig,
        policyState: String? = null,
        metronomeTargetSpm: Int = config.metronomeDefaultSpm,
        metronomeTargetSource: MetronomeTargetSource = MetronomeTargetSource.DEFAULT,
    ): RunSessionRecord {
        val nanos = monotonic.elapsedRealtimeNanos()
        val wall = clock.now()
        // 시작 버튼부터 지금까지(run 생성·FGS 시작에 걸린 시간)도 경과 시간에 넣는다.
        val sinceStart = Duration.between(context.startedAt, wall).let { if (it.isNegative) Duration.ZERO else it }
        return RunSessionRecord(
            runId = context.runId,
            policy = context.policy,
            kind = context.kind,
            mode = context.mode,
            state = RunSessionState.PREPARING,
            pauseKind = null,
            pausedAt = null,
            autoPauseEnabled = context.autoPause,
            startedAt = context.startedAt,
            startElapsedNanos = nanos - sinceStart.toNanos(),
            bootCount = monotonic.bootCount(),
            lastCheckpointAt = wall,
            lastCheckpointElapsedNanos = nanos,
            elapsedMs = sinceStart.toMillis(),
            movingMs = 0,
            distanceMeters = 0.0,
            currentContinuousMs = 0,
            maxContinuousMovingMs = null,
            durationGoalAchieved = null,
            goalCompletedAt = null,
            nextSplitIndex = 0,
            lastPointSeq = -1,
            lastCadenceSeq = -1,
            lastHeartRateSeq = -1,
            lastSegmentSeq = -1,
            stepCounterBase = null,
            cadenceSource = null,
            paceCoachState = null,
            metronome = MetronomeSetting(false, metronomeTargetSpm, metronomeTargetSource, false),
            policyState = policyState,
            warnings = RunWarnings(),
            ruleVersion = config.version,
        )
    }
}
