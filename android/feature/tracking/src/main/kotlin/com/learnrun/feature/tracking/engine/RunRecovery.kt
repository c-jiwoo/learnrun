package com.learnrun.feature.tracking.engine

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.LocationPermission
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.ShortRunPolicy
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.NoPolicyInput
import com.learnrun.core.domain.tracking.RecoveryPrompt
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.RunSessionStore
import com.learnrun.core.domain.tracking.SplitCalculator
import com.learnrun.core.domain.tracking.StageRunPolicy
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import kotlinx.coroutines.flow.first
import java.time.Duration

/**
 * 앱 실행 때 남은 `run_sessions` 행을 보고 이어 달릴지 정한다(research 13절, FR-005, T044).
 *
 * - FINISHING: 종료 저장이 실패한 행. 묻지 않고 확정을 다시 한다(FR-004).
 * - 위치 권한 없음: 묻지 않고 마지막 저장 지점에서 끝낸다(PERMISSION_REVOKED).
 * - 마지막 저장에서 24시간이 지났으면 묻지 않고 끝낸다(APP_EXIT).
 * - 측정: 공백 20초 이하만 묻는다. 넘으면 묻지 않고 끝낸다(APP_EXIT, 유효성은 003 FR-009).
 * - 일반: 공백 길이와 관계없이 묻는다.
 * 공백은 같은 boot면 elapsedRealtime 차이, 재부팅했으면 wall clock 차이다.
 */
class RunRecovery(
    private val store: RunSessionStore,
    private val runs: RunRepository,
    private val permissions: PermissionStateProvider?,
    private val policies: Map<String, RunPolicy>,
    private val clock: Clock,
    private val monotonic: MonotonicClock,
    private val config: TrackingRuleConfig,
) {
    sealed interface Plan {
        data object None : Plan

        data class Ask(
            val prompt: RecoveryPrompt,
            val session: RunSessionRecord,
            val record: RunRecord,
            val gapMs: Long,
        ) : Plan

        data class Close(
            val session: RunSessionRecord,
            val reason: FinishReason,
        ) : Plan
    }

    suspend fun assess(): Plan {
        val session = store.active() ?: return Plan.None
        if (session.state == RunSessionState.FINISHING) return Plan.Close(session, session.finishReason ?: FinishReason.APP_EXIT)
        val record = runs.observe(session.runId).first() ?: return Plan.None
        // 목표를 채운 스테이지 러닝은 자동 종료 직전에 끊긴 것이다. 이어 달리기를 묻지 않고 목표 달성으로 닫는다(FR-025).
        // 설정으로 자동 종료를 끈 러닝은 목표 뒤에도 달리던 중이라 평소처럼 이어 달리기를 묻는다(2026-11-17).
        if (session.kind.isStageRun && session.goalCompletedAt != null && autoFinishesOnGoal(session, record)) {
            return Plan.Close(session, FinishReason.GOAL)
        }
        if (permissions?.refresh()?.location == LocationPermission.NONE) return Plan.Close(session, FinishReason.PERMISSION_REVOKED)
        val gap = gapMs(session)
        val sinceSaved = Duration.between(session.lastCheckpointAt, clock.now()).toMillis()
        if (sinceSaved > config.recoveryPromptTimeoutMs) return Plan.Close(session, FinishReason.APP_EXIT)
        if (session.kind == RunKind.ASSESSMENT && gap > config.assessmentGapLimitMs) return Plan.Close(session, FinishReason.APP_EXIT)
        val prompt =
            RecoveryPrompt(
                runId = session.runId,
                kind = session.kind,
                gapMs = gap,
                elapsedMs = session.elapsedMs,
                distanceMeters = session.distanceMeters,
                lastCheckpointAt = session.lastCheckpointAt,
            )
        return Plan.Ask(prompt, session, record, gap)
    }

    fun gapMs(session: RunSessionRecord): Long =
        if (session.bootCount == monotonic.bootCount()) {
            ((monotonic.elapsedRealtimeNanos() - session.lastCheckpointElapsedNanos) / 1_000_000).coerceAtLeast(0)
        } else {
            Duration.between(session.lastCheckpointAt, clock.now()).toMillis().coerceAtLeast(0)
        }

    // 저장된 정책 상태로 시작 때 정한 자동 종료 설정을 읽는다. 상태가 없거나 읽지 못하면 켜짐이다.
    private fun autoFinishesOnGoal(
        session: RunSessionRecord,
        record: RunRecord,
    ): Boolean {
        val context = RunContext.of(record)
        val policy = policies[context.policy.name] ?: StageRunPolicy
        return policy.autoFinishesOnGoal(policy.decodeState(session.policyState, context.policyInput(NoPolicyInput), context.start))
    }

    /**
     * 저장된 기록으로 마지막 저장 지점에서 끝낸다. FINISHING 행(지난 종료 저장 실패)도 같은 길로 다시 확정한다.
     * 이미 끝난 run이면 저장소가 행만 지운다.
     */
    suspend fun close(
        session: RunSessionRecord,
        reason: FinishReason,
    ): DomainResult<Unit> {
        val record = runs.observe(session.runId).first() ?: return DomainResult.Failure(DomainError.Conflict(RUN_NOT_FOUND))
        if (!record.inProgress) return store.finish(session, TrackingResult(record.tracking))
        val context = RunContext.of(record)
        val tracking = record.tracking
        val splits = SplitCalculator()
        splits.restore(session.nextSplitIndex, tracking.splits.sumOf { it.movingMs }, tracking.distanceMeters, tracking.movingMs)
        val gapPoints = TrackingFinalizer.gapPointsOf(tracking.routePoints, tracking.movingMs, config)
        val final =
            TrackingFinalizer.finalize(
                base = tracking,
                context = context,
                // 마지막 저장 지점에서 끝낸다(APP_EXIT·PERMISSION_REVOKED). 방치 자동 종료는 일시정지 시작이다.
                endedAt =
                    if (reason ==
                        FinishReason.PAUSE_TIMEOUT
                    ) {
                        session.pausedAt ?: session.lastCheckpointAt
                    } else {
                        session.lastCheckpointAt
                    },
                reason = reason,
                restSplit = splits.finish(tracking.distanceMeters, tracking.movingMs),
                gapSplits = TrackingFinalizer.gapSplitsOf(gapPoints, config),
                config = config,
            )
        val policy = policies[context.policy.name] ?: StageRunPolicy
        val state = policy.decodeState(session.policyState, context.policyInput(NoPolicyInput), context.start)
        val closed = policy.finalize(state, final, reason).tracking
        return store.finish(
            session.copy(state = RunSessionState.FINISHING, finishReason = reason),
            TrackingResult(closed),
            // 009 짧은 기록 전송 보류. RunEngine 종료 저장과 같은 기준이다(FR-006).
            holdUpload = ShortRunPolicy.shouldHold(context.kind, closed),
        )
    }

    private companion object {
        const val RUN_NOT_FOUND = "RUN_NOT_FOUND"
    }
}
