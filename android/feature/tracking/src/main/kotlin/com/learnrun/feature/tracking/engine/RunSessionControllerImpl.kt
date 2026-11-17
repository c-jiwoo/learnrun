package com.learnrun.feature.tracking.engine

import android.content.Context
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.map
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.port.RunQuery
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.MetronomeTarget
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.NoPolicyInput
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.RecoveryPrompt
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.RunPolicyKey
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunSessionStore
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.tracking.RunStartStore
import com.learnrun.core.domain.tracking.StagePolicyInput
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.watch.WatchMeasurementStarter
import com.learnrun.core.domain.watch.WatchStartDecision
import com.learnrun.feature.tracking.audio.MetronomeController
import com.learnrun.feature.tracking.di.TrackingScope
import com.learnrun.feature.tracking.di.policyFor
import com.learnrun.feature.tracking.service.RunTrackingService
import com.learnrun.feature.tracking.settings.GoalAutoFinishPreference
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Optional
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 시작·일시정지·종료·복구 명령(contracts/run-session.md, T040). 시작은 005 시작 버튼과 003 측정 시작이 부른다.
 * 처리 순서: `StageRepository.prepareStart` → [RunStartStore](run 생성·정책 보충값·세션 행 한 트랜잭션)
 * → 추적 구독의 위치 요청 등록 확인 → 엔진 시작 → FGS 시작 요청.
 * FGS를 띄우지 못하면 같은 run을 START_FAILED·거리 0으로 닫고 Validation([FOREGROUND_START_FAILED]) 실패를 돌려준다.
 * 휴대폰+워치는 저장 전에 013 [WatchMeasurementStarter]로 워치 시작을 확인한다. 확인이 없으면 013이 돌려준 휴대폰만 요청으로
 * 시작하고 화면에 한 번 알린다. 001 시작 조건은 저장 뒤 바꿀 수 없어서 저장 전에 정한다(013 FR-012).
 */
@Singleton
class RunSessionControllerImpl
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val stages: StageRepository,
        private val runs: RunRepository,
        private val startStore: RunStartStore,
        private val store: RunSessionStore,
        private val policies: Map<String, @JvmSuppressWildcards RunPolicy>,
        private val factory: RunEngineFactory,
        private val permissions: PermissionStateProvider,
        private val clock: Clock,
        private val monotonic: MonotonicClock,
        private val config: TrackingRuleConfig,
        private val metronome: MetronomeController,
        @TrackingScope private val scope: CoroutineScope,
        private val holder: ActiveRunSessionHolder,
        // 스테이지 러닝 시작 때 "목표 달성 시 자동 종료" 설정을 읽는다(006 FR-025, 2026-11-17).
        private val goalAutoFinish: GoalAutoFinishPreference,
        private val watchStarter: Optional<WatchMeasurementStarter> = Optional.empty(),
    ) : RunSessionController {
        companion object {
            /** start·recover(RESUME)가 FGS를 띄우지 못해 run을 START_FAILED로 닫았을 때의 Validation 코드. */
            const val FOREGROUND_START_FAILED = "FOREGROUND_START_FAILED"
            const val LOCATION_REGISTRATION_FAILED = "LOCATION_REGISTRATION_FAILED"

            private const val ASSESSMENT_LIMIT = 50
        }

        private val mutex = Mutex()
        private var runner: RunEngineRunner? = null
        private val recoveryPrompt = MutableStateFlow<RecoveryPrompt?>(null)
        private var pendingRecovery: RunRecovery.Plan.Ask? = null
        private var pendingClose: RunRecovery.Plan.Close? = null

        data class ClosingRecovery(
            val error: DomainError? = null,
        )

        private val closingRecoveryFlow = MutableStateFlow<ClosingRecovery?>(null)
        val closingRecovery = closingRecoveryFlow.asStateFlow()
        private val metronomeLink = MetronomeSessionLink(metronome)

        private val recovery: RunRecovery
            get() = RunRecovery(store, runs, permissions, policies, clock, monotonic, config)

        override suspend fun start(request: RunStartRequest): DomainResult<RunId> =
            mutex.withLock {
                if (activeRunner() != null ||
                    store.active() != null
                ) {
                    return@withLock validationFailure(ValidationCodes.NOT_ALLOWED, "runSession")
                }
                clearRecovery()
                val decision = confirmWatch(request)
                // 워치가 측정을 시작한 run. 기록을 만들지 못하면 워치를 멈춘다(013 FR-012).
                val watchRun =
                    decision.request.start.runId
                        .takeIf { decision.request.start.mode == RunMode.PHONE_WATCH }
                val result =
                    try {
                        startConfirmed(decision)
                    } catch (e: CancellationException) {
                        watchRun?.let { withContext(NonCancellable) { abortWatch(it) } }
                        throw e
                    }
                if (result is DomainResult.Failure) watchRun?.let { abortWatch(it) }
                result
            }

        private suspend fun startConfirmed(decision: WatchStartDecision): DomainResult<RunId> {
            val effective = withGoalAutoFinish(decision.request)
            val policy = policies.policyFor(effective.policy) ?: return validationFailure(ValidationCodes.NOT_ALLOWED, "policy")
            val target = metronomeTarget(effective.start.mode)
            return stages
                .prepareStart(effective.start)
                .flatMap { snapshot ->
                    val prepared = effective.start.copy(startSnapshot = snapshot)
                    startStore.start(prepared) { record ->
                        val context = RunContext.of(record)
                        RunSessions.fresh(
                            context,
                            clock,
                            monotonic,
                            config,
                            policy.encodeState(policy.initialState(context.policyInput(effective.policyInput), record.start)),
                            target.spm,
                            target.source,
                        )
                    }
                }.flatMap { record ->
                    val launched = factory.create(RunContext.of(record), store.active()!!, null, policy, effective.policyInput)
                    launch(launched)
                    // 엔진이 시작하기 전에 표시해 첫 스냅샷부터 안내가 실린다(013 FR-012).
                    if (decision.fellBack) launched.onEngine { markWatchStartFailed() }
                    launched.beginAfterLocationRegistered().flatMap {
                        launched.closeIfForegroundFailed(startForeground()).map { record.id }
                    }
                }
        }

        // 스테이지 러닝은 시작 버튼을 누른 때의 자동 종료 설정을 정책 입력으로 넣는다. 정책 상태에 저장돼 복구에도 같은 값을 쓴다.
        // 측정이나 이미 정책 입력을 가진 시작(시뮬레이터 등)은 그대로 둔다.
        private suspend fun withGoalAutoFinish(request: RunStartRequest): RunStartRequest {
            if (request.policy != RunPolicyKey.STAGE || request.policyInput != NoPolicyInput) return request
            return request.copy(policyInput = StagePolicyInput(autoFinish = goalAutoFinish.awaitAutoFinish()))
        }

        // 휴대폰+워치이고 013이 있으면 워치 확인을 기다린다. 013이 없거나 다른 방식이면 요청 그대로다.
        private suspend fun confirmWatch(request: RunStartRequest): WatchStartDecision {
            val starter = watchStarter.orElse(null)
            if (request.start.mode != RunMode.PHONE_WATCH || starter == null) return WatchStartDecision(request, fellBack = false)
            return starter.confirm(request)
        }

        // 013이 없으면 할 일이 없다. 워치가 측정 중이 아니면 워치가 종료 명령을 거절한다.
        private suspend fun abortWatch(runId: RunId) {
            watchStarter.orElse(null)?.abort(runId)
        }

        override suspend fun pause(): DomainResult<Unit> = command { pause() }

        override suspend fun resume(): DomainResult<Unit> = command { resume() }

        override suspend fun finish(reason: FinishReason): DomainResult<Unit> =
            mutex.withLock {
                activeRunner()?.let { return@withLock it.onEngine { finish(reason) } }
                val plan = pendingClose ?: return@withLock validationFailure(ValidationCodes.NOT_ALLOWED, "runSession")
                closeRecovery(plan)
            }

        override suspend fun setMetronome(enabled: Boolean): DomainResult<Unit> {
            if (activeRunner() == null) return validationFailure(ValidationCodes.NOT_ALLOWED, "runSession")
            metronome.setEnabled(enabled)
            return DomainResult.Success(Unit)
        }

        override suspend fun setCoachingMuted(muted: Boolean): DomainResult<Unit> {
            val runner = activeRunner() ?: return validationFailure(ValidationCodes.NOT_ALLOWED, "runSession")
            runner.onEngine { setCoachingMuted(muted) }
            return DomainResult.Success(Unit)
        }

        override suspend fun recover(decision: RecoveryDecision): DomainResult<Unit> =
            mutex.withLock {
                val plan = pendingRecovery ?: return@withLock validationFailure(ValidationCodes.NOT_ALLOWED, "recovery")
                if (store.active()?.runId != plan.session.runId) {
                    clearRecovery()
                    return@withLock validationFailure(ValidationCodes.NOT_ALLOWED, "recovery")
                }
                pendingRecovery = null
                recoveryPrompt.value = null
                when (decision) {
                    RecoveryDecision.FINISH -> {
                        closeRecovery(RunRecovery.Plan.Close(plan.session, FinishReason.APP_EXIT))
                    }

                    RecoveryDecision.RESUME -> {
                        resumeFrom(plan)
                    }
                }
            }

        /** 앱 실행 때 한 번 부른다. 묻지 않고 닫을 행은 여기서 닫고, 물어야 하면 [observeRecovery]로 낸다. */
        suspend fun checkRecovery() {
            mutex.withLock {
                if (activeRunner() != null) return
                // 화면 재생성으로 다시 확인해도 실패 안내와 원래 종료 이유를 유지한다.
                pendingClose?.let {
                    if (store.active()?.runId == it.session.runId) {
                        if (closingRecoveryFlow.value == null) closeRecovery(it)
                        return
                    }
                }
                clearRecovery()
                when (val plan = recovery.assess()) {
                    RunRecovery.Plan.None -> {
                        Unit
                    }

                    is RunRecovery.Plan.Close -> {
                        closeRecovery(plan)
                    }

                    is RunRecovery.Plan.Ask -> {
                        pendingRecovery = plan
                        recoveryPrompt.value = plan.prompt
                    }
                }
            }
        }

        override fun observeRecovery(): Flow<RecoveryPrompt?> = recoveryPrompt.asStateFlow()

        private fun clearRecovery() {
            pendingRecovery = null
            recoveryPrompt.value = null
            pendingClose = null
            closingRecoveryFlow.value = null
        }

        // mutex 안에서만 부른다. 러너 없이 마지막 저장 지점을 확정하고 기존 결과 전달 경로를 쓴다.
        private suspend fun closeRecovery(plan: RunRecovery.Plan.Close): DomainResult<Unit> {
            if (store.active()?.runId != plan.session.runId) {
                clearRecovery()
                return validationFailure(ValidationCodes.NOT_ALLOWED, "recovery")
            }
            pendingClose = plan
            val previous = closingRecoveryFlow.value
            closingRecoveryFlow.value = ClosingRecovery()
            val result =
                try {
                    recovery.close(plan.session, plan.reason)
                } catch (e: CancellationException) {
                    closingRecoveryFlow.value = previous
                    throw e
                } catch (_: Exception) {
                    // Room 예외도 실패로 보여 줘야 재시도 버튼이 나온다. 저장 중 표시로 남기지 않는다.
                    DomainResult.Failure(DomainError.Unavailable())
                }
            when (result) {
                is DomainResult.Failure -> {
                    closingRecoveryFlow.value = ClosingRecovery(result.error)
                }

                is DomainResult.Success -> {
                    if (plan.reason != FinishReason.START_FAILED) holder.markFinished(plan.session.runId, plan.session.kind)
                    clearRecovery()
                }
            }
            stopWatchOf(plan.session)
            return result
        }

        /** 서비스가 받은 배터리 잔량. */
        suspend fun onBatteryLevel(percent: Int) {
            activeRunner()?.onEngine { onBatteryLevel(percent) }
        }

        /** 서비스가 startForeground에 실패했을 때 부른다. */
        suspend fun onForegroundFailed() {
            activeRunner()?.onEngine { finish(FinishReason.START_FAILED) }
        }

        private suspend fun resumeFrom(plan: RunRecovery.Plan.Ask): DomainResult<Unit> {
            val context = RunContext.of(plan.record)
            val policy = policies.policyFor(context.policy) ?: return validationFailure(ValidationCodes.NOT_ALLOWED, "policy")
            val launched = factory.create(context, plan.session, plan.record.tracking, policy, NoPolicyInput)
            launch(launched)
            // 앱을 다시 띄워 이어 가는 휴대폰+워치 run에 워치를 다시 붙인다. 시각 보정을 기다리느라 복구를 막지 않는다.
            if (context.mode ==
                RunMode.PHONE_WATCH
            ) {
                watchStarter.orElse(null)?.let { starter -> scope.launch { starter.reattach(context.runId) } }
            }
            launched.onEngine { resumeAfterGap(recovery.gapMs(plan.session)) }
            return launched.closeIfForegroundFailed(startForeground())
        }

        // 이전 실행에서 남은 휴대폰+워치 run을 이어 가지 않고 닫으면 워치 측정도 멈춘다.
        private suspend fun stopWatchOf(session: RunSessionRecord) {
            if (session.mode == RunMode.PHONE_WATCH) abortWatch(session.runId)
        }

        private suspend fun launch(next: RunEngineRunner) {
            runner = next
            metronomeLink.launch(next, scope) { if (runner === next) runner = null }
        }

        // 첫 측정과 최근 5회 기록으로 목표 케이던스를 정한다(FR-026).
        // 최근 기록은 5건만 읽는다. 첫 측정은 RunQuery에 오름차순 정렬이 없어 측정 기록을 최신순으로 읽고 그중 가장 이른 것을 쓴다.
        private suspend fun metronomeTarget(mode: RunMode): MetronomeTarget.Result {
            val recent = runs.observePage(RunQuery(limit = config.metronomeRecentRuns)).first()
            val assessments = runs.observePage(RunQuery(kinds = setOf(RunKind.ASSESSMENT), limit = ASSESSMENT_LIMIT)).first()
            return MetronomeTarget.compute(recent + assessments, mode, config)
        }

        private fun activeRunner(): RunEngineRunner? = runner?.takeIf { !it.engine.finished }

        private suspend fun command(block: suspend RunEngine.() -> Unit): DomainResult<Unit> {
            val current = activeRunner() ?: return validationFailure(ValidationCodes.NOT_ALLOWED, "runSession")
            current.onEngine(block)
            return DomainResult.Success(Unit)
        }

        // 위치 타입 FGS는 앱이 보일 때만 시작할 수 있다(Android 14+). 실패하면 false.
        private fun startForeground(): Boolean =
            try {
                RunTrackingService.start(context)
                true
            } catch (_: IllegalStateException) {
                false
            } catch (_: SecurityException) {
                false
            }
    }

/**
 * FGS를 띄우지 못했으면 run을 START_FAILED로 닫고 [RunSessionControllerImpl.FOREGROUND_START_FAILED] 실패를 돌려준다.
 * 닫기 저장이 실패해도 실패를 돌려준다. 그 run은 FINISHING으로 남아 runner가 다시 확정한다.
 */
internal suspend fun RunEngineRunner.closeIfForegroundFailed(started: Boolean): DomainResult<Unit> {
    if (started) return DomainResult.Success(Unit)
    onEngine { finish(FinishReason.START_FAILED) }
    return validationFailure(RunSessionControllerImpl.FOREGROUND_START_FAILED, "foregroundService")
}
