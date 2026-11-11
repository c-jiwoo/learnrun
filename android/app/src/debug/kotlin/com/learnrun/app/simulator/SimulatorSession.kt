package com.learnrun.app.simulator

import android.os.SystemClock
import com.learnrun.app.simulator.judge.ComparisonMode
import com.learnrun.app.simulator.judge.ComparisonReason
import com.learnrun.app.simulator.judge.ExecutionJudge
import com.learnrun.app.simulator.judge.ExecutionJudgement
import com.learnrun.app.simulator.judge.LoggedEvent
import com.learnrun.app.simulator.server.CommandProcessor
import com.learnrun.app.simulator.server.ObservationPublisher
import com.learnrun.app.simulator.server.ObservationStream
import com.learnrun.app.simulator.server.PlaybackView
import com.learnrun.app.simulator.storage.ExecutionLogStore
import com.learnrun.app.simulator.storage.InitialDataIds
import com.learnrun.app.simulator.storage.InitialDataSeeder
import com.learnrun.app.simulator.storage.OperationalBackup
import com.learnrun.app.simulator.storage.SimulatorStorage
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.report.PendingReportFinalizer
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.core.simulator.control.RunnerControl
import com.learnrun.core.simulator.input.InputGenerator
import com.learnrun.core.simulator.input.InputTick
import com.learnrun.core.simulator.inputs.SwitchableTrackingInputs
import com.learnrun.core.simulator.scenario.CanonicalJson
import com.learnrun.core.simulator.scenario.Capability
import com.learnrun.core.simulator.scenario.OutcomeScaling
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioClockShift
import com.learnrun.core.simulator.scenario.ScenarioExporter
import com.learnrun.core.simulator.scenario.ScenarioParser
import com.learnrun.core.simulator.time.VirtualTimeline
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers as CoroutineDispatchers

/**
 * 시뮬레이션 실행 세션(T041, data-model 4절).
 *
 * DISABLED → READY(앱에서 켬) → PREPARING(검증·저장 공간·초기 데이터·입력 모드 잠금·앱 run 시작) → PLAYING ↔ PAUSED →
 * COMPLETED(종료 명령으로 결과 저장 완료)·STOPPED(개발자 중단)·FAILED.
 *
 * - 실행 준비 때 새 테스트 저장 공간을 열고 initialData를 복원한 뒤 가상 입력을 설치한다. 그래서 앱 run은 시나리오 시작 시각에 시작한다.
 * - 앱 run은 기존 controller로 시작하고, 시작 조건이 시나리오와 다르면 준비를 거절한다. 시작 성공을 확인한 뒤에야 입력을 공급한다.
 * - 진행 목표는 실제 경과 시간 × 배속이고, 그 사이 가상 deadline은 [VirtualTimeline]이 모두 순서대로 처리한다.
 * - 일시정지는 진행기만 멈춘다. 앱 달리기를 일시정지하지 않는다.
 * - 웹 조작 명령은 [CommandProcessor]가 세션 스레드에서 [RunnerControl]로 넘긴다. 정지 중 입력은 재개 때 시간이 가기 전에 접수 순서대로 적용한다(T062).
 * - 끝난 실행도 마지막 하나는 조작 이력 내보내기(T063)를 위해 남겨 둔다.
 * - 끝나면(완료·중단·실패) 가상 입력을 걷고 운영 저장 공간으로 돌아간다. 관찰 스트림과 실행 로그는 남겨 웹에서 결과를 볼 수 있다.
 * - 강제 종료 뒤에는 [recover]로 끊긴 실행의 저장 공간을 다시 열고 006 복구 선택을 기다린다(T064, [SimulatorRecovery]).
 * - 반영 모드(REFLECT, T104)는 테스트 저장 공간 대신 운영 계정 DB에 기록한다. 준비 순서는 data-model 8절이다:
 *   (server) 전송 확인 → 가상 시계 이동 → 백업([OperationalBackup]) → (SCENARIO) 새 ID로 바꾼 initialData 복원 → 가상 입력 → 앱 run 시작.
 *   백업 뒤 단계가 실패하면 FAILED로 끝내고 자동으로 되돌리지 않는다. "지금 계정 상태"(CURRENT_ACCOUNT)는 복원·시작 조건 비교를 건너뛴다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SimulatorSession(
    private val storage: SimulatorStorage,
    private val seeder: InitialDataSeeder,
    private val databases: UserDatabaseProvider,
    private val stages: StageRepository,
    private val controller: RunSessionController,
    private val reader: RunSessionReader,
    private val voice: VoiceGuidance,
    private val logs: ExecutionLogStore,
    private val elapsedRealtimeMs: () -> Long = SystemClock::elapsedRealtime,
    private val recovery: SimulatorRecovery? = null,
    /** 006 복구 판단(`RunSessionControllerImpl.checkRecovery`). 테스트 저장 공간에 들어간 뒤 부른다. */
    private val checkRecovery: suspend () -> Unit = {},
    private val dispatcher: CoroutineDispatcher = CoroutineDispatchers.Default.limitedParallelism(1),
    /** 음성 큐가 받은 요청. 판정의 coaching은 요청 시각으로 센다(T087). */
    private val voiceRequests: Flow<Pair<GuidanceTicket, GuidanceRequest>> = emptyFlow(),
    /** 008이 달리는 동안 연 피로 신호. 판정의 fatigue는 이것으로 센다. */
    private val fatigueSignals: Flow<FatigueSignal> = emptyFlow(),
    /** 판정용 종료 기록을 읽는다. 없으면 record 항목은 판정 불가다. */
    private val runs: RunRepository? = null,
    /** 009 결과 확정. 결과 화면이 열려 있지 않아도 실행이 끝나면 가상 입력을 걷기 전에 부른다(FR-038). */
    private val finalizer: PendingReportFinalizer? = null,
    /** 반영 모드에 필요한 것. 없으면 반영 모드로 시작하지 않는다. */
    private val reflect: ReflectSupport? = null,
    /** 시작한 엔진이 첫 가상 대기를 걸 때까지 기다리는 상한(실제 ms). 엔진 없는 테스트는 0이다. */
    private val engineWaiterMs: Long = ENGINE_WAITER_MS,
    /**
     * 이 run이 끝나도 본 앱이 결과 화면으로 가지 않게 한다(`ActiveRunSessionHolder.suppressFinished`). 테스트 공간 run은 끝나면
     * 운영 DB로 돌아가 본 앱이 읽을 수 없다(015 Clarification). 엔진이 끝내는 즉시 달리기 화면이 결과로 가므로 시작할 때 걸어 둔다.
     */
    private val suppressFinished: (RunId) -> Unit = {},
) {
    enum class State { DISABLED, READY, PREPARING, RECOVERY_WAIT, PLAYING, PAUSED, COMPLETED, STOPPED, FAILED }

    /** 실행 기록을 둘 곳(FR-024·029). TEST는 실행별 테스트 저장 공간, REFLECT는 운영 계정 DB다. */
    enum class StorageMode { TEST, REFLECT }

    /** 반영 모드의 시작 상태(FR-033). CURRENT_ACCOUNT는 initialData를 복원하지 않고 지금 계정 그대로 시작한다. */
    enum class StartState { SCENARIO, CURRENT_ACCOUNT }

    data class RunOptions(
        val storageMode: StorageMode = StorageMode.TEST,
        val startState: StartState = StartState.SCENARIO,
        // server flavor 반영 모드는 서버 전송 확인이 있어야 시작한다(FR-034).
        val serverTransferAcknowledged: Boolean = false,
        // 되돌리지 않은 백업을 덮어써도 된다는 확인.
        val overwriteBackup: Boolean = false,
        // 지금 계정 상태에서 기록 유지 시나리오를 기록 도전으로 달린다(FR-036).
        val challenge: Boolean = false,
        // 지금 계정 상태에서 러너 평소 페이스를 이번 러닝 목표 페이스 범위 가운데로 맞춘다(FR-037).
        val matchTargetPace: Boolean = false,
    )

    class ReflectSupport(
        val backup: OperationalBackup,
        val serverFlavor: Boolean,
        val now: () -> Instant,
        val elapsedRealtimeNanos: () -> Long,
        val bootCount: () -> Int,
        val profiles: ProfileRepository,
        val plans: TodayRunPlanReader,
        /** 지금 계정의 유효한 AI·학습 동의 가운데 가장 늦은 동의 시각. 가상 시작 시각을 이보다 앞에 두지 않는다(T131). */
        val latestConsentAt: suspend () -> Instant? = { null },
    )

    data class Status(
        val state: State,
        val simulationId: String? = null,
        val scenarioName: String? = null,
        val speed: Int = 1,
        val virtualAtMs: Long = 0,
        val endAtMs: Long? = null,
        val message: String? = null,
        val comparison: ComparisonMode = ComparisonMode.Enabled,
        // 실행이 끝난 뒤의 기대 결과 판정. 판정 전이면 null이다(T089).
        val judgement: ExecutionJudgement? = null,
        val storageMode: StorageMode = StorageMode.TEST,
        val startState: StartState = StartState.SCENARIO,
        // 앱이 시작한 달리기 종류. 시작 조건을 읽기 전이면 null이다.
        val runKind: RunKind? = null,
        // 목표 페이스에 맞춰 바꾼 러너 평소 페이스(FR-037). 맞추지 않았으면 null이다. outcome 비율을 적용했으면 그 평소 페이스다.
        val matchedPaceSecPerKm: Double? = null,
        // 지금 계정 상태에서 시나리오 outcome 비율로 다시 정한 값(FR-039). 적용하지 않았으면 null이다.
        val outcome: OutcomeView? = null,
    ) {
        val running: Boolean get() = state == State.PLAYING || state == State.PAUSED
    }

    /** outcome 비율을 적용한 이번 러닝 목표와 다시 정한 종료 시각·러너 페이스(FR-039). 화면과 실행 로그에 같은 값을 남긴다. */
    data class OutcomeView(
        val goalDurationMs: Long?,
        val goalDistanceMeters: Double?,
        val lengthRatio: Double?,
        val endAtMs: Long,
        val fastSecPerKm: Double,
        val slowSecPerKm: Double,
        val basePaceSecPerKm: Double,
        val swingPaceSecPerKm: Double?,
        val fatigueStartAtMs: Long?,
    ) {
        fun toJson(): JsonObject =
            JsonObject(
                mapOf(
                    "goalDurationMs" to (goalDurationMs?.let(::JsonPrimitive) ?: JsonNull),
                    "goalDistanceMeters" to (goalDistanceMeters?.let(::JsonPrimitive) ?: JsonNull),
                    "lengthRatio" to (lengthRatio?.let(::JsonPrimitive) ?: JsonNull),
                    "endAtMs" to JsonPrimitive(endAtMs),
                    "fastSecPerKm" to JsonPrimitive(fastSecPerKm),
                    "slowSecPerKm" to JsonPrimitive(slowSecPerKm),
                    "basePaceSecPerKm" to JsonPrimitive(basePaceSecPerKm),
                    "swingPaceSecPerKm" to (swingPaceSecPerKm?.let(::JsonPrimitive) ?: JsonNull),
                    "fatigueStartAtMs" to (fatigueStartAtMs?.let(::JsonPrimitive) ?: JsonNull),
                ),
            )
    }

    // 지금 계정 상태에서 고른 달리기 종류와 맞춘 러너 평소 페이스, 그 값으로 바꾼 시나리오. 고르지 않았으면 종류·페이스는 null이다.
    private class StartChoice(
        val scenario: Scenario,
        val kind: RunKind? = null,
        val paceSecPerKm: Double? = null,
        val outcome: OutcomeView? = null,
    )

    private class Active(
        val scenario: Scenario,
        val source: JsonObject?,
        val simulationId: String,
        val timeline: VirtualTimeline,
        val publisher: ObservationPublisher,
        val log: ExecutionLogStore.Writer,
        val watchEnabled: Boolean,
        val control: RunnerControl,
        val comparison: ComparisonMode,
        val jobs: MutableList<Job> = mutableListOf(),
        @Volatile var stopping: Boolean = false,
    ) {
        var commands: CommandProcessor? = null
        var bridge: SimulatorInputBridge? = null

        // 앱이 시작한 달리기. Finished 이벤트에서 받아 판정용 종료 기록을 읽는다.
        @Volatile var runId: RunId? = null

        // RECOVERY_WAIT에서 아직 복구 선택을 처리하지 않았다.
        @Volatile var recovering: Boolean = false

        // outcome 비율로 종료 시각·이벤트를 다시 정했다. 내보내기는 원본 대신 이 시나리오의 시각을 쓴다.
        @Volatile var outcomeApplied: Boolean = false
    }

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val mutex = Mutex()
    private val statusFlow = MutableStateFlow(Status(State.DISABLED))
    private val streamFlow = MutableStateFlow<ObservationStream?>(null)

    @Volatile
    private var active: Active? = null

    // 마지막으로 시작한 실행. 끝난 뒤에도 내보내기에 쓴다.
    @Volatile
    private var latest: Active? = null

    val status: StateFlow<Status> = statusFlow.asStateFlow()

    /** 웹 서버가 읽는 지금(또는 마지막) 실행의 관찰 스트림. */
    val stream: StateFlow<ObservationStream?> = streamFlow.asStateFlow()

    /** 지금(또는 마지막) 실행의 웹 명령 처리기. 끝난 실행의 처리기는 입력 명령을 EXECUTION_ENDED로 거절한다. */
    val commands: CommandProcessor? get() = latest?.commands

    fun enable() = statusFlow.update { if (it.state == State.DISABLED) it.copy(state = State.READY) else it }

    fun disable() {
        if (statusFlow.value.running || statusFlow.value.state == State.PREPARING) return
        statusFlow.value = Status(State.DISABLED)
    }

    /**
     * 새 실행을 준비하고 앱 run을 시작한다. 실패하면 FAILED이고 입력은 시작하지 않는다.
     * [source]는 읽어 들인 시나리오 원본 JSON이다. 없으면 조작 이력을 내보내지 못한다.
     */
    suspend fun start(
        scenario: Scenario,
        speed: Int,
        source: JsonObject? = null,
        comparison: ComparisonMode = ComparisonMode.Enabled,
        // 누가 시작했는지(APP/WEB). 웹 시작은 WebExecutionControl을 거친다.
        origin: String = ObservationPublisher.ORIGIN_APP,
        options: RunOptions = RunOptions(),
    ): Status =
        mutex.withLock {
            val current = statusFlow.value.state
            check(current in RESTARTABLE) { "$current 상태에서는 새 실행을 시작할 수 없다" }
            require(speed in ScenarioParser.SPEEDS) { "배속은 1, 10, 60 중 하나다" }
            // 본 앱 달리기가 진행 중이면 저장 공간을 바꾸지 않는다. 바꾸면 그 달리기가 쓰던 DB가 닫혀 끝나지 않은 채 남는다.
            if (reader.snapshot.value != null) {
                statusFlow.update { it.copy(state = State.FAILED, message = APP_RUN_ACTIVE) }
                return@withLock statusFlow.value
            }
            val simulationId = UUID.randomUUID().toString()
            // 지금 계정 상태로 시작하면 시작 조건이 시나리오와 달라 기대 결과와 비교하지 않는다.
            val compared =
                if (options.startState ==
                    StartState.CURRENT_ACCOUNT
                ) {
                    comparison.with(ComparisonReason.CurrentAccount)
                } else {
                    comparison
                }
            statusFlow.value =
                Status(
                    State.PREPARING,
                    simulationId,
                    scenario.name,
                    speed,
                    0,
                    scenario.endAtMs,
                    comparison = compared,
                    storageMode = options.storageMode,
                    startState = options.startState,
                )
            try {
                prepare(scenario, source, simulationId, speed, compared, origin, options)
            } catch (e: Exception) {
                fail("준비하지 못했다: ${e.message}")
            }
            statusFlow.value
        }

    private suspend fun prepare(
        scenario: Scenario,
        source: JsonObject?,
        simulationId: String,
        speed: Int,
        comparison: ComparisonMode,
        origin: String,
        options: RunOptions,
    ) {
        // 앱에서 실시간 조작하는 실행은 1초 이하 간격만 받는다(web-protocol 3절).
        if (scenario.inputIntervalMs > MAX_APP_INTERVAL_MS) return fail("앱 재생은 inputIntervalMs ${MAX_APP_INTERVAL_MS}ms 이하만 된다")
        // 기록 도전·목표 페이스 맞춤은 백업 전에 확인한다. 준비할 수 없으면 계정 데이터를 건드리지 않고 멈춘다.
        val choice = startChoice(scenario, options) ?: return
        val chosen = choice.scenario
        val prepared =
            when (options.storageMode) {
                StorageMode.REFLECT -> {
                    prepareReflect(chosen, simulationId, options) ?: return
                }

                StorageMode.TEST -> {
                    if (options.startState == StartState.CURRENT_ACCOUNT) return fail("지금 계정 상태로 시작은 본 앱에 반영할 때만 된다")
                    storage.enter(simulationId, fresh = true)
                    recovery?.mark(SimulatorRecovery.Marker(simulationId, scenario.scenarioId))
                    when (val restored = seeder.restore(scenario)) {
                        is DomainResult.Failure -> {
                            return fail("초기 데이터를 복원하지 못했다: ${restored.error}")
                        }

                        is DomainResult.Success -> {
                            // 테스트 DB에는 온보딩 행이 없어 실행 중 본 앱을 열면 온보딩으로 간다. 테스트 공간에서만 완료로 둔다.
                            runCatching { seeder.markOnboarded(scenario) }
                            scenario
                        }
                    }
                }
            }
        val userId = databases.currentUserId() ?: return fail("로그인한 계정이 없다")
        val runId = Id(UUID.randomUUID())
        // 반영 모드는 운영 DB에 남으므로 결과 화면으로 가는 흐름을 그대로 둔다.
        if (options.storageMode == StorageMode.TEST) suppressFinished(runId)
        val record =
            when (val decoded = SimulatorStart.record(prepared, runId, userId)) {
                is DomainResult.Success -> choice.kind?.let { decoded.value.copy(kind = it) } ?: decoded.value
                is DomainResult.Failure -> return fail("시작 조건을 읽지 못했다: ${decoded.error}")
            }
        statusFlow.update {
            it.copy(
                runKind = record.kind,
                matchedPaceSecPerKm = choice.paceSecPerKm,
                outcome = choice.outcome,
                endAtMs = prepared.endAtMs,
            )
        }
        // 시작 전에 가상 입력·시계를 설치해 앱 run이 시나리오 시작 시각에 시작하게 한다.
        val run =
            build(
                prepared,
                source,
                simulationId,
                speed,
                record.mode == RunMode.PHONE_WATCH,
                startAtMs = 0,
                comparison = comparison,
                origin = origin,
                options = options,
            )
        run.outcomeApplied = choice.outcome != null
        choice.kind?.let { run.publisher.startChoice(it.name, choice.paceSecPerKm, choice.outcome?.toJson()) }
        val start =
            when (options.startState) {
                StartState.SCENARIO -> scenarioStart(prepared, record, runId)
                StartState.CURRENT_ACCOUNT -> currentAccountStart(prepared, record, runId)
            } ?: return
        observe(run)
        when (val started = controller.start(start)) {
            is DomainResult.Failure -> {
                val error = started.error as? DomainError.Validation
                // 화면에 보이는 달리기는 시작 전에 걸렀다. 여기 오면 snapshot 없이 엔진만 남은 달리기다.
                return if (error?.code == ValidationCodes.NOT_ALLOWED && error.field == "runSession") {
                    fail(APP_RUN_LEFT_OVER)
                } else {
                    fail("앱 달리기를 시작하지 못했다: ${started.error}")
                }
            }

            is DomainResult.Success -> {
                Unit
            }
        }
        play(run)
    }

    /**
     * 반영 모드 준비(data-model 8절). 전송 확인 → 가상 시계 이동 → 백업 → 복구 표식 → (SCENARIO) 새 ID로 바꾼 initialData 복원.
     * 실패하면 이유를 남기고 null이다. 백업 뒤 실패는 되돌리지 않고 화면의 되돌리기에 맡긴다.
     */
    private suspend fun prepareReflect(
        scenario: Scenario,
        simulationId: String,
        options: RunOptions,
    ): Scenario? {
        val support = reflect ?: return failed("이 빌드에서는 본 앱 반영 모드를 쓸 수 없다")
        if (support.serverFlavor && !options.serverTransferAcknowledged) return failed(SERVER_TRANSFER_UNCONFIRMED)
        val userId = databases.currentUserId() ?: return failed("로그인한 계정이 없다")
        val shifted =
            when (
                val result =
                    ScenarioClockShift.shift(
                        scenario,
                        support.now(),
                        support.elapsedRealtimeNanos(),
                        support.bootCount(),
                        shiftInitialData = options.startState == StartState.SCENARIO,
                        notBefore = support.latestConsentAt()?.plus(CONSENT_MARGIN),
                    )
            ) {
                is ScenarioClockShift.Result.Rejected -> return failed(result.reason)
                is ScenarioClockShift.Result.Shifted -> result.scenario
            }
        val prepared =
            if (options.startState == StartState.SCENARIO) {
                val renumbered = InitialDataIds.renumber(shifted.initialData, userId)
                shifted.copy(initialData = renumbered, baseline = shifted.baseline.copy(initialDataHash = CanonicalJson.sha256(renumbered)))
            } else {
                shifted
            }
        // 시나리오 초기 상태로 만들 수 없는 계정이면 백업·계정 변경 없이 멈춘다.
        if (options.startState == StartState.SCENARIO) {
            // 시나리오의 스테이지는 서버 규칙(사다리 예약 등)을 거친 값이 아니라 서버가 사다리를 거절하고 뒤 기록도 막힌다(research §14).
            // fake 빌드는 화면 확인 뒤 되돌리기로 정리할 수 있지만, server 빌드는 실제 서버에 거절된 기록이 남아 시작하지 않는다.
            if (support.serverFlavor && hasStage(scenario)) return failed(SERVER_STAGE_SCENARIO)
            seeder.reflectBlocker(prepared)?.let { return failed(it) }
        }
        when (val made = support.backup.create(userId, simulationId, options.overwriteBackup)) {
            is OperationalBackup.Outcome.Rejected -> return failed(made.message)
            is OperationalBackup.Outcome.Done -> Unit
        }
        recovery?.mark(SimulatorRecovery.Marker(simulationId, scenario.scenarioId, StorageMode.REFLECT, options.startState, prepared.clock))
        if (options.startState == StartState.SCENARIO) {
            val restored = seeder.restore(prepared)
            if (restored is DomainResult.Failure) return failed("초기 데이터를 복원하지 못했다: ${restored.error}. $RESTORE_HINT")
        }
        return prepared
    }

    // 시나리오 시작 조건으로 시작한다. 앱이 준비한 시작 조건이 시나리오와 다르면 거절한다.
    private suspend fun scenarioStart(
        scenario: Scenario,
        record: RunRecord,
        runId: Id,
    ): RunStartRequest? {
        val request = SimulatorStart.startRequest(scenario, record, runId)
        val policyInput =
            when (val input = SimulatorStart.policyInput(scenario)) {
                is DomainResult.Success -> input.value
                is DomainResult.Failure -> return failed("정책 입력을 읽지 못했다: ${input.error}")
            }
        when (val prepared = stages.prepareStart(request)) {
            is DomainResult.Failure -> {
                return failed("시작을 준비하지 못했다: ${prepared.error}")
            }

            is DomainResult.Success -> {
                val mismatches = SimulatorStart.startMismatches(record, prepared.value)
                if (mismatches.isNotEmpty()) return failed("앱 시작 조건이 시나리오와 다르다: ${mismatches.joinToString()}")
            }
        }
        return RunStartRequest(request, policyInput)
    }

    // 지금 계정 상태로 앱 시작 준비 경로를 따라 시작한다(T105). 시작 조건은 앱이 준비한 값을 그대로 쓴다.
    private suspend fun currentAccountStart(
        scenario: Scenario,
        record: RunRecord,
        runId: Id,
    ): RunStartRequest? {
        val support = reflect ?: return failed("이 빌드에서는 본 앱 반영 모드를 쓸 수 없다")
        val profile = withTimeoutOrNull(READ_MS) { support.profiles.observe().first() } ?: return failed("계정 프로필을 읽지 못했다")
        val stage = withTimeoutOrNull(READ_MS) { stages.observe().first() }
        val plan = if (record.kind == RunKind.ASSESSMENT) null else withTimeoutOrNull(READ_MS) { support.plans.observe().first() }
        val request =
            when (
                val built =
                    SimulatorStart.currentAccountRequest(
                        scenario,
                        record.kind,
                        record.mode,
                        profile,
                        stage,
                        plan,
                        scenario.clock.startedAt.toInstant(),
                    )
            ) {
                is DomainResult.Success -> built.value
                is DomainResult.Failure -> return failed("지금 계정 상태로 ${record.kind} 달리기를 준비하지 못했다: ${built.error}")
            }
        val start = request.start.copy(runId = runId)
        return when (val prepared = stages.prepareStart(start)) {
            is DomainResult.Failure -> failed("시작을 준비하지 못했다: ${prepared.error}")
            is DomainResult.Success -> RunStartRequest(start.copy(startSnapshot = prepared.value), request.policyInput)
        }
    }

    /**
     * 지금 계정 상태에서 고른 달리기 종류와 목표 페이스 맞춤(FR-036·037), 결과별 시나리오의 비율 맞춤(FR-039). 고르지 않았으면 빈 선택이다.
     * 반영 모드·지금 계정 상태·기록 유지(또는 기록 도전) 시나리오에서만 받는다. 기록 도전이거나 페이스를 맞추거나 시나리오에 outcome이 있으면
     * 앱 시작 준비와 같이 오늘 계획을 해석해 목표를 미리 확인하고, 해석하지 못하면 이유를 남기고 null이다.
     *
     * outcome이 있으면 종료 시각·종료 명령·러너 평소 페이스(흔들림·피로 곡선 포함)를 이번 러닝 목표·목표 페이스 범위에 비율로 다시 정한다.
     * 이때 "목표 페이스에 맞춤"을 켜도 범위 가운데로 덮어쓰지 않는다. 오버페이스·너무 느림처럼 페이스가 결과를 정하는 시나리오가
     * 범위 가운데로 바뀌면 다른 결과가 나오기 때문에 outcome 페이스가 우선한다. 기록 도전을 고르면 도전 목표에 비율을 적용한다.
     */
    private suspend fun startChoice(
        scenario: Scenario,
        options: RunOptions,
    ): StartChoice? {
        val currentAccount = options.storageMode == StorageMode.REFLECT && options.startState == StartState.CURRENT_ACCOUNT
        val scaled = scenario.outcome != null && currentAccount
        if (!options.challenge && !options.matchTargetPace && !scaled) return StartChoice(scenario)
        if (options.storageMode != StorageMode.REFLECT || options.startState != StartState.CURRENT_ACCOUNT) {
            return failed(CHOICE_CURRENT_ACCOUNT_ONLY)
        }
        val scenarioKind = SimulatorStart.kind(scenario)
        if (scenarioKind != RunKind.MAINTENANCE && scenarioKind != RunKind.CHALLENGE) {
            return failed("기록 도전·목표 페이스 맞춤은 기록 유지 시나리오에서만 고를 수 있다($scenarioKind)")
        }
        val kind = if (options.challenge) RunKind.CHALLENGE else scenarioKind
        val support = reflect ?: return failed("이 빌드에서는 본 앱 반영 모드를 쓸 수 없다")
        val plan = withTimeoutOrNull(READ_MS) { support.plans.observe().first() }
        val target =
            when (val resolved = SimulatorStart.currentAccountTarget(kind, plan)) {
                is DomainResult.Success -> resolved.value
                is DomainResult.Failure -> return failed("지금 계정 상태로 $kind 달리기를 준비하지 못했다: ${resolved.error}")
            }
        if (scaled) {
            val applied =
                when (val result = OutcomeScaling.scale(scenario, target.goal, target.paceRange)) {
                    is OutcomeScaling.Result.Applied -> result.applied
                    is OutcomeScaling.Result.Rejected -> return failed("시나리오 비율을 이번 러닝 목표에 적용하지 못했다: ${result.reason}")
                }
            val view =
                OutcomeView(
                    goalDurationMs = target.goal.durationMs,
                    goalDistanceMeters = target.goal.distanceMeters,
                    lengthRatio = scenario.outcome?.lengthRatio,
                    endAtMs = applied.scenario.endAtMs,
                    fastSecPerKm = target.paceRange.fastSecPerKm,
                    slowSecPerKm = target.paceRange.slowSecPerKm,
                    basePaceSecPerKm = applied.basePaceSecPerKm,
                    swingPaceSecPerKm = applied.swingPaceSecPerKm,
                    fatigueStartAtMs = applied.fatigueStartAtMs,
                )
            return StartChoice(applied.scenario, kind, applied.basePaceSecPerKm, view)
        }
        val pace = if (options.matchTargetPace) (target.paceRange.fastSecPerKm + target.paceRange.slowSecPerKm) / 2 else null
        val chosen = pace?.let { scenario.copy(runner = scenario.runner.copy(basePaceSecPerKm = it)) } ?: scenario
        return StartChoice(chosen, kind, pace)
    }

    private suspend fun <T> failed(message: String): T? {
        fail(message)
        return null
    }

    // 실행 하나의 시간원·입력 생성기·관찰 스트림·명령 처리기를 만들고 가상 입력을 설치한다. [startAtMs]까지의 입력은 버린다.
    private fun build(
        scenario: Scenario,
        source: JsonObject?,
        simulationId: String,
        speed: Int,
        watchEnabled: Boolean,
        startAtMs: Long,
        comparison: ComparisonMode = ComparisonMode.Enabled,
        origin: String = ObservationPublisher.ORIGIN_APP,
        options: RunOptions = RunOptions(),
    ): Active {
        val timeline =
            VirtualTimeline(
                scenario.clock,
                startAtMs = startAtMs,
                initialSpeed = speed,
                wakeSettleMs = WAKE_SETTLE_MS,
                handOffSettleMs = HAND_OFF_SETTLE_MS,
            )
        val generator = InputGenerator(scenario, watchEnabled)
        // 재개 시각 전 입력은 공급하지 않지만 러너 이동·예약 이벤트 상태는 그대로 쌓는다.
        while ((generator.nextTickMs() ?: Long.MAX_VALUE) < startAtMs) generator.step()
        val control = RunnerControl(scenario, generator)
        val log = logs.open(simulationId)
        val publisher =
            ObservationPublisher(
                scenario = scenario,
                simulationId = simulationId,
                playback = { statusFlow.value.let { PlaybackView(it.state.name, it.speed, timeline.nowMs) } },
                runSnapshot = { reader.snapshot.value },
                sink = log::append,
                comparison = comparison,
                origin = origin,
                storageMode = options.storageMode.name,
                startState = options.startState.name,
            )
        val run = Active(scenario, source, simulationId, timeline, publisher, log, watchEnabled, control, comparison)
        run.commands =
            CommandProcessor(
                simulationId = simulationId,
                control = control,
                playback = playback(run),
                watchEnabled = watchEnabled,
                // 서버 스레드에서 부른다. 세션 스레드에서 입력 생성과 번갈아 처리한다.
                onSession = { block -> runBlocking(dispatcher) { block() } },
                publish = { atMs, payload -> publisher.commandResult(atMs, payload) },
            )
        active = run
        latest = run
        streamFlow.value = publisher.stream

        val bridge =
            SimulatorInputBridge(
                scenario = scenario,
                timeline = timeline,
                generator = generator,
                controller = controller,
                scope = scope,
                onTick = { tick -> onTick(run, generator, tick) },
                onCommand = { atMs, action, result -> publisher.command(atMs, action.name, result) },
            )
        run.bridge = bridge
        SwitchableTrackingInputs.install(bridge.inputs)
        return run
    }

    // 앱 run이 시작(또는 복구로 재개)된 뒤에야 입력을 공급한다.
    private fun play(run: Active) {
        statusFlow.update { it.copy(state = State.PLAYING, virtualAtMs = run.timeline.nowMs) }
        run.bridge?.startSupply()
        // 실제 시간 기준점은 재생을 시작한 이 순간이다. 코루틴이 늦게 돌아도 그 사이 시간을 잃지 않는다.
        val playingSince = elapsedRealtimeMs()
        run.jobs +=
            scope.launch {
                // 엔진을 기다렸으면 기다린 시간은 흘리지 않는다.
                tick(run, if (awaitEngineWaiter(run)) elapsedRealtimeMs() else playingSince)
            }
    }

    // 엔진 runner는 준비 중에 실제 시간으로 1초씩 쉰다. 첫 가상 대기를 걸기 전에 시간을 흘리면 60x에서 처음 수십 초의 tick이 빠진다.
    // 기다렸으면 true다.
    private suspend fun awaitEngineWaiter(run: Active): Boolean {
        if (engineWaiterMs <= 0 || run.timeline.hasSleepingWaiter()) return false
        withTimeoutOrNull(engineWaiterMs) {
            while (!run.timeline.hasSleepingWaiter()) delay(WAITER_POLL_MS)
        }
        return true
    }

    /** 강제 종료로 끊긴 실행이 있으면 그 표식이다. */
    fun pendingRecovery(): SimulatorRecovery.Marker? = recovery?.pending()

    /**
     * 강제 종료 뒤 재실행(T064). 끊긴 실행의 테스트 저장 공간을 그대로 열고, `recovery.resumeAtMs`에 시간원을 둔 채 006 복구 판단을 부른다.
     * 006이 물으면 RECOVERY_WAIT에서 [decideRecovery](또는 앱 복구 화면)의 선택을 기다린다. 이어 가면 새 simulationId로 그 시각부터 공급하고,
     * 끝내기면 공급하지 않는다. 시뮬레이터 상태·checkpoint는 대신 복원하지 않는다.
     */
    suspend fun recover(
        scenario: Scenario,
        speed: Int,
        source: JsonObject? = null,
    ): Status =
        mutex.withLock {
            val current = statusFlow.value.state
            check(current in RESTARTABLE) { "$current 상태에서는 복구를 시작할 수 없다" }
            require(speed in ScenarioParser.SPEEDS) { "배속은 1, 10, 60 중 하나다" }
            val marker = recovery?.pending()
            val simulationId = UUID.randomUUID().toString()
            statusFlow.value =
                Status(
                    State.PREPARING,
                    simulationId,
                    scenario.name,
                    speed,
                    0,
                    scenario.endAtMs,
                    storageMode = marker?.storageMode ?: StorageMode.TEST,
                    startState = marker?.startState ?: StartState.SCENARIO,
                )
            try {
                when {
                    marker == null -> {
                        fail("강제 종료로 끊긴 실행이 없다")
                    }

                    else -> {
                        SimulatorRecovery.check(scenario, marker)?.let { fail(it) }
                            ?: resumeRun(scenario, source, simulationId, speed, marker)
                    }
                }
            } catch (e: Exception) {
                fail("복구를 준비하지 못했다: ${e.message}")
            }
            statusFlow.value
        }

    private suspend fun resumeRun(
        scenario: Scenario,
        source: JsonObject?,
        simulationId: String,
        speed: Int,
        marker: SimulatorRecovery.Marker,
    ) {
        if (scenario.inputIntervalMs > MAX_APP_INTERVAL_MS) return fail("앱 재생은 inputIntervalMs ${MAX_APP_INTERVAL_MS}ms 이하만 된다")
        val resumeAtMs = scenario.recovery!!.resumeAtMs
        // 신규 실행과 달리 지우거나 초기 데이터를 다시 넣지 않는다. 006이 남긴 기록만 읽는다.
        // 반영 실행은 운영 DB에 남았으므로 저장 공간을 바꾸지 않고, 시작 때 옮긴 시계로 이어 간다.
        val resumed =
            when (marker.storageMode) {
                StorageMode.REFLECT -> {
                    marker.clock?.let { scenario.copy(clock = it) } ?: return fail("반영 실행 표식에 옮긴 시계가 없다")
                }

                StorageMode.TEST -> {
                    storage.enter(marker.namespace, fresh = false)
                    scenario
                }
            }
        val userId = databases.currentUserId() ?: return fail("로그인한 계정이 없다")
        val record =
            when (val decoded = SimulatorStart.record(resumed, Id(UUID.randomUUID()), userId)) {
                is DomainResult.Success -> decoded.value
                is DomainResult.Failure -> return fail("시작 조건을 읽지 못했다: ${decoded.error}")
            }
        val run =
            build(
                resumed,
                source,
                simulationId,
                speed,
                record.mode == RunMode.PHONE_WATCH,
                startAtMs = resumeAtMs,
                options = RunOptions(marker.storageMode, marker.startState),
            )
        run.recovering = true
        // 가상 시계가 재개 시각에 있는 채로 006이 공백을 잰다.
        checkRecovery()
        val prompt =
            controller.observeRecovery().first()
                ?: return fail("006이 이어 갈 달리기를 찾지 못했거나 묻지 않고 닫았다")
        SimulatorRecovery.checkCheckpoint(run.timeline.instantAt(resumeAtMs), prompt)?.let { return fail(it) }
        observe(run)
        statusFlow.update { it.copy(state = State.RECOVERY_WAIT, virtualAtMs = resumeAtMs, message = null) }
        // 앱 복구 화면에서 골라도 따라간다. 이어 가면 엔진 snapshot이 생긴다.
        run.jobs +=
            scope.launch {
                controller.observeRecovery().first { it == null }
                if (!run.recovering || active !== run) return@launch
                val resumed = withTimeoutOrNull(EXTERNAL_DECISION_MS) { reader.snapshot.first { it != null } } != null
                afterDecision(run, resumed)
            }
    }

    /** RECOVERY_WAIT에서 006 복구 선택을 보낸다. 앱 복구 화면에서 고른 것과 같은 controller 명령이다. */
    suspend fun decideRecovery(decision: RecoveryDecision) {
        val run = active ?: return
        if (statusFlow.value.state != State.RECOVERY_WAIT || !run.recovering) return
        run.recovering = false
        when (val result = controller.recover(decision)) {
            is DomainResult.Failure -> withContext(dispatcher) { abort(run, "006 복구 선택이 실패했다: ${result.error}") }
            is DomainResult.Success -> withContext(dispatcher) { afterDecision(run, decision == RecoveryDecision.RESUME) }
        }
    }

    private suspend fun afterDecision(
        run: Active,
        resumed: Boolean,
    ) {
        run.recovering = false
        if (active !== run) return
        if (resumed) {
            play(run)
        } else {
            run.publisher.finished(run.timeline.nowMs, State.STOPPED.name, "복구에서 끝내기를 골라 입력을 공급하지 않았다")
            close(run)
            recovery?.clear()
            statusFlow.update { it.copy(state = State.STOPPED, message = "복구에서 끝내기를 골랐다") }
        }
    }

    // 실제 경과 시간에 배속을 곱해 진행한다. 일시정지 중에는 진행기가 진행하지 않는다.
    private suspend fun tick(
        run: Active,
        since: Long,
    ) {
        var last = since
        while (scope.isActive && active === run) {
            delay(TICK_MS)
            val now = elapsedRealtimeMs()
            try {
                run.timeline.advanceReal(now - last)
            } catch (e: IOException) {
                abort(run, "실행 로그를 쓰지 못했다: ${e.message}")
                return
            } catch (e: Exception) {
                abort(run, "가상 입력을 공급하지 못했다: ${e.message}")
                return
            }
            last = now
            statusFlow.update { if (it.simulationId == run.simulationId) it.copy(virtualAtMs = run.timeline.nowMs) else it }
        }
    }

    private fun onTick(
        run: Active,
        generator: InputGenerator,
        tick: InputTick,
    ) {
        val position = generator.track.positionAt(generator.runner.trueDistanceMeters)
        run.publisher.truePosition(position.lat, position.lon)
        val state = generator.schedule.state
        run.publisher.sourceState(
            JsonObject(
                mapOf(
                    "gpsAvailable" to JsonPrimitive(state.gpsAvailable),
                    "gpsOutages" to JsonArray(state.gpsOutages.map(::JsonPrimitive)),
                    "watchConnected" to JsonPrimitive(state.watchConnected),
                    "watchMeasuring" to JsonPrimitive(state.watchMeasuring),
                    "watchDisconnects" to JsonArray(state.watchDisconnects.map(::JsonPrimitive)),
                    "phoneBatteryPercent" to JsonPrimitive(state.phoneBatteryPercent),
                    "watchBatteryPercent" to JsonPrimitive(state.watchBatteryPercent),
                ),
            ),
        )
        run.publisher.inputs(tick)
    }

    private fun observe(run: Active) {
        run.jobs +=
            // controller가 즉시 Started·Finished를 보내도 놓치지 않게 구독 등록까지 여기서 끝낸다.
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                reader.events.collect { event ->
                    run.publisher.runEvent(run.timeline.nowMs, event)
                    if (event is RunEvent.Finished) {
                        run.runId = event.runId
                        finished(run)
                    }
                }
            }
        run.jobs += scope.launch { reader.snapshot.collect { snapshot -> snapshot?.let { run.publisher.engine(run.timeline.nowMs, it) } } }
        run.jobs += scope.launch { voice.results.collect { run.publisher.coaching(run.timeline.nowMs, it) } }
        run.jobs +=
            scope.launch {
                voiceRequests.collect { (ticket, request) ->
                    run.publisher.coachingRequest(run.timeline.nowMs, ticket, request)
                }
            }
        run.jobs += scope.launch { fatigueSignals.collect { run.publisher.fatigue(run.timeline.nowMs, it) } }
    }

    fun pause() {
        val run = active ?: return
        if (statusFlow.value.state != State.PLAYING) return
        run.timeline.paused = true
        statusFlow.update { it.copy(state = State.PAUSED) }
    }

    /** 앱 화면의 재개. 상태는 바로 바꾸고, 대기 입력 적용과 시간 재개는 세션 스레드에서 한다. */
    fun resume() {
        val run = active ?: return
        if (statusFlow.value.state != State.PAUSED) return
        statusFlow.update { it.copy(state = State.PLAYING) }
        scope.launch { if (active === run) resumeOnSession(run) }
    }

    // 대기 입력을 접수 순서대로 적용한 뒤에야 시간을 다시 흘린다.
    private fun resumeOnSession(run: Active) {
        run.commands?.resumed()
        run.timeline.paused = false
        statusFlow.update { if (it.state == State.PAUSED) it.copy(state = State.PLAYING) else it }
    }

    private fun playback(run: Active) =
        object : CommandProcessor.Playback {
            override val state: String get() = if (active === run) statusFlow.value.state.name else ENDED_STATE
            override val speed: Int get() = statusFlow.value.speed
            override val virtualAtMs: Long get() = run.timeline.nowMs

            override fun pause() = this@SimulatorSession.pause()

            // 처리기가 세션 스레드에서 부르므로 바로 적용한다.
            override fun resume() = resumeOnSession(run)

            override fun speed(speed: Int) = setSpeed(speed)
        }

    /**
     * 실행 [simulationId]의 조작 이력을 합친 새 시나리오와 결과(T063). 지금 실행이나 마지막 실행만 된다.
     * 원본 JSON이 없거나 다른 실행이면 null이다.
     */
    suspend fun export(simulationId: String): JsonObject? {
        val run = latest?.takeIf { it.simulationId == simulationId } ?: return null
        val source = run.source ?: return null
        return withContext(dispatcher) {
            val exported =
                when (
                    val result =
                        ScenarioExporter.export(
                            source,
                            run.control.applied,
                            run.watchEnabled,
                            run.scenario.runner,
                            run.scenario.course,
                            timing = run.scenario.takeIf { run.outcomeApplied },
                        )
                ) {
                    is ScenarioExporter.Result.Exported -> result.json
                    is ScenarioExporter.Result.Invalid -> return@withContext null
                }
            val (snapshot, boundary) = run.publisher.stream.snapshot()
            JsonObject(
                mapOf(
                    "simulationId" to JsonPrimitive(simulationId),
                    "scenario" to exported,
                    "result" to JsonObject(snapshot + ("snapshotSequence" to JsonPrimitive(boundary))),
                    "commands" to JsonArray(run.publisher.stream.payloads(ObservationPublisher.COMMAND_RESULT)),
                ),
            )
        }
    }

    fun setSpeed(speed: Int) {
        require(speed in ScenarioParser.SPEEDS) { "배속은 1, 10, 60 중 하나다" }
        active?.timeline?.speed = speed
        statusFlow.update { it.copy(speed = speed) }
    }

    /** 개발자 중단. 앱 run을 기존 controller로 끝내고 결과 저장이 끝나면 STOPPED다. */
    suspend fun stop() {
        val run = active ?: return
        if (!statusFlow.value.running) return
        run.stopping = true
        run.timeline.paused = false
        if (controller.finish(FinishReason.USER) is DomainResult.Failure) abort(run, "앱 달리기를 끝내지 못했다")
    }

    /**
     * 본 앱에서 시작해 진행 중인 달리기(측정·오늘의 달리기)를 사용자 종료로 끝낸다. 시뮬레이터 실행이 막히지 않게 할 때 쓴다.
     * 그 달리기는 운영 저장 공간에서 시작했으므로 결과도 운영 기록에 남는다. 시뮬레이터 실행 중에는 [stop]을 쓴다.
     */
    suspend fun finishAppRun(): DomainResult<Unit> =
        mutex.withLock {
            check(active == null) { "시뮬레이터 실행 중에는 중단으로 끝낸다" }
            controller.finish(FinishReason.USER)
        }

    /** 지금 계정의 반영 전 백업. 반영 모드가 없거나 로그인 전이면 null이다. */
    fun backupInfo(): OperationalBackup.Info? = databases.currentUserId()?.let { reflect?.backup?.info(it) }

    /** 반영 전 백업으로 되돌린다(FR-031). 시뮬레이터 실행 중에는 하지 않는다. */
    suspend fun restoreBackup(): OperationalBackup.Outcome =
        mutex.withLock {
            val backup = reflect?.backup ?: return@withLock OperationalBackup.Outcome.Rejected(OperationalBackup.NO_BACKUP, "반영 모드를 쓸 수 없다")
            if (statusFlow.value.state !in RESTARTABLE) {
                return@withLock OperationalBackup.Outcome.Rejected(OperationalBackup.BUSY, "시뮬레이터 실행 중에는 되돌리지 않는다")
            }
            val userId =
                databases.currentUserId()
                    ?: return@withLock OperationalBackup.Outcome.Rejected(OperationalBackup.NOT_SIGNED_IN, "로그인한 계정이 없다")
            backup.restore(userId)
        }

    private suspend fun finished(run: Active) =
        withContext(NonCancellable) {
            if (active !== run) return@withContext
            val state = if (run.stopping) State.STOPPED else State.COMPLETED
            run.publisher.finished(run.timeline.nowMs, state.name, null)
            // 009 결과 확정(GAP 저장)이 가상 입력을 걷기 전에 끝나야 DEM 대신 코스 고도로 계산된다(FR-038).
            awaitGapStored(run)
            // 판정 입력(종료 기록)은 실행의 저장 공간을 닫기 전에 읽는다. 판정은 실행 로그에 남겨야 해서 로그를 닫기 전에 한다.
            val judgement = runCatching { judge(run) }.getOrNull()
            judgement?.let { run.publisher.judged(run.timeline.nowMs, it) }
            // close는 이 이벤트 구독 작업도 취소한다. 저장 공간 복귀와 최종 상태 갱신은 끝까지 수행한다.
            close(run)
            recovery?.clear()
            statusFlow.update { it.copy(state = state, virtualAtMs = run.timeline.nowMs, judgement = judgement) }
        }

    /**
     * 009 결과 확정을 시작하고 종료 기록에 GAP 보충이 생길 때까지 기다린다. 결과 화면이 확정을 이미 시작했으면 그 처리를 함께 기다린다.
     * 확정기·기록 저장소가 없거나 상한을 넘기면 기다리지 않고 넘어간다. 확정은 앱 범위에서 계속된다.
     */
    private suspend fun awaitGapStored(run: Active) {
        val id = run.runId ?: return
        withTimeoutOrNull(FINALIZE_WAIT_MS) {
            finalizer?.let { runCatching { it.finalize(id) } }
            runs?.observe(id)?.first { it != null && TrackingSupplementGroup.GAP in it.supplementedGroups }
        }
    }

    // 시나리오 값 그대로의 실행만 판정한다. 종료 기록은 시간 제한 안에서 읽고, 못 읽으면 record 항목이 판정 불가가 된다.
    private suspend fun judge(run: Active): ExecutionJudgement {
        val required =
            run.scenario.capabilities
                .filterValues { it == Capability.REQUIRED }
                .keys
        val assertions =
            run.scenario.expected.assertions
                .filter { it.feature in required }
        val finished = run.runId?.let { id -> runs?.let { withTimeoutOrNull(JUDGE_READ_MS) { it.observe(id).first() } } }
        val log =
            run.publisher.stream
                .ofTypes(setOf(ExecutionJudge.RUN_EVENT, ExecutionJudge.COACHING, ExecutionJudge.FATIGUE))
                .map { LoggedEvent(it.virtualAtMs, it.type, it.payload as JsonObject) }
        val result = ExecutionJudge.resultFrom(log, finished?.tracking?.takeIf { it.endedAt != null })
        return ExecutionJudge.judge(
            assertions,
            run.comparison,
            run.timeline.nowMs,
            result.toJson(
                run.scenario.clock.startedAt
                    .toInstant(),
            ),
        )
    }

    private suspend fun abort(
        run: Active,
        message: String,
    ) = withContext(NonCancellable) {
        if (active !== run) return@withContext
        runCatching { controller.finish(FinishReason.USER) }
        runCatching { run.publisher.finished(run.timeline.nowMs, State.FAILED.name, message) }
        close(run)
        recovery?.clear()
        statusFlow.update { it.copy(state = State.FAILED, message = message) }
    }

    private suspend fun fail(message: String) {
        active?.let { close(it) } ?: release()
        statusFlow.update { it.copy(state = State.FAILED, message = message) }
    }

    private suspend fun close(run: Active) {
        if (active === run) active = null
        runCatching { run.commands?.ended() }
        run.jobs.forEach { it.cancel() }
        runCatching { run.log.close() }
        release()
    }

    // 가상 입력을 걷고 운영 저장 공간으로 돌아간다.
    private suspend fun release() {
        SwitchableTrackingInputs.clear()
        storage.leave()
    }

    companion object {
        private const val TICK_MS = 50L

        // 진행을 미루는 상한(실제 시간). 깨운 엔진 tick이 다음 1초 대기를 걸 때까지와 넘긴 입력을 엔진이 다 처리할 때까지다.
        // 음성 큐는 깨운 뒤 TTS를 기다려 다시 대기로 돌아오지 않으므로 깨운 코루틴 상한은 짧게 둔다. 길면 그동안 웹 갱신이 멈춘다(T120).
        private const val WAKE_SETTLE_MS = 200L
        private const val HAND_OFF_SETTLE_MS = 1_000L

        // 시작한 엔진이 첫 가상 대기를 걸 때까지 기다리는 상한(실제 시간)과 확인 간격
        private const val ENGINE_WAITER_MS = 3_000L

        // 동의 시각과 가상 시작 시각이 같으면 서버 비교(동의가 시작보다 뒤인가)에서 경계가 흔들리지 않게 1초 띄운다.
        private val CONSENT_MARGIN: java.time.Duration = java.time.Duration.ofSeconds(1)
        private const val WAITER_POLL_MS = 10L
        private const val MAX_APP_INTERVAL_MS = 1_000L

        // 앱 복구 화면에서 이어 가기를 골랐을 때 엔진 snapshot을 기다리는 실제 시간.
        private const val EXTERNAL_DECISION_MS = 3_000L

        // 판정용 종료 기록을 기다리는 실제 시간. 넘기면 record 항목은 판정 불가로 둔다.
        private const val JUDGE_READ_MS = 2_000L

        // 009 결과 확정(GAP 저장)을 기다리는 실제 시간. DEM 조회를 건너뛰므로 보통 바로 끝난다.
        private const val FINALIZE_WAIT_MS = 3_000L

        // 지금 계정 상태(프로필·스테이지·오늘 계획)를 읽는 실제 시간.
        private const val READ_MS = 2_000L
        private val RESTARTABLE = setOf(State.READY, State.COMPLETED, State.STOPPED, State.FAILED)

        const val SERVER_STAGE_SCENARIO =
            "서버 빌드에서는 스테이지가 든 시나리오를 시나리오 초기 상태로 반영하지 않는다. 서버가 그 스테이지를 거절한다. 시작 상태를 \"지금 계정 상태\"로 바꿔 시작한다."
        const val SERVER_TRANSFER_UNCONFIRMED = "서버 빌드에서 본 앱에 반영하면 서버 계정까지 전송된다. 전송을 확인한 뒤 시작한다."
        const val CHOICE_CURRENT_ACCOUNT_ONLY = "기록 도전·목표 페이스 맞춤은 본 앱에 반영하면서 지금 계정 상태로 시작할 때만 된다."
        private const val RESTORE_HINT = "백업은 남아 있어 되돌리기로 반영 전 상태로 돌아갈 수 있다"

        const val APP_RUN_ACTIVE = "본 앱 달리기가 진행 중이라 시작하지 않았다. 그 달리기를 끝낸 뒤 다시 시작한다."
        const val APP_RUN_LEFT_OVER = "앱에 끝나지 않은 달리기가 남아 있어 시작하지 못했다. 앱을 완전히 종료하고 LearnRun을 먼저 연 뒤 다시 시작한다."

        // 끝난 실행의 처리기가 보는 상태. 입력 명령은 EXECUTION_ENDED로 거절한다.
        private val ENDED_STATE = State.COMPLETED.name
    }
}

/** initialData에 스테이지가 들어 있다. 반영 모드로 복원하면 서버 규칙을 거치지 않은 스테이지가 된다. */
fun hasStage(scenario: Scenario): Boolean = scenario.initialData["stage"] is JsonObject

private fun ComparisonMode.with(reason: ComparisonReason): ComparisonMode =
    when (this) {
        ComparisonMode.Enabled -> ComparisonMode.Disabled(listOf(reason))
        is ComparisonMode.Disabled -> if (reason in reasons) this else ComparisonMode.Disabled(reasons + reason)
    }

/** 실행 로그를 보관하는 곳. */
fun executionLogRoot(filesDir: File): File = File(filesDir, "simulator/executions")
