package com.learnrun.app.simulator.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.learnrun.app.BuildConfig
import com.learnrun.app.simulator.SimulatorSession
import com.learnrun.app.simulator.SimulatorSession.RunOptions
import com.learnrun.app.simulator.SimulatorSession.StartState
import com.learnrun.app.simulator.SimulatorSession.StorageMode
import com.learnrun.app.simulator.SimulatorStart
import com.learnrun.app.simulator.di.SimulatorServerFactory
import com.learnrun.app.simulator.hasStage
import com.learnrun.app.simulator.judge.ComparisonMode
import com.learnrun.app.simulator.judge.ComparisonReason
import com.learnrun.app.simulator.server.SimulatorServer
import com.learnrun.app.simulator.storage.CourseStore
import com.learnrun.app.simulator.storage.OperationalBackup
import com.learnrun.core.data.auth.AuthRepositoryImpl
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.stage.StageRuleConfig
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.simulator.runner.RunnerModel
import com.learnrun.core.simulator.scenario.ExpectedBaseline
import com.learnrun.core.simulator.scenario.Fitness
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioParser
import com.learnrun.core.simulator.scenario.ScenarioResources
import com.learnrun.core.simulator.scenario.VirtualRunner
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/** 015 시뮬레이터 debug 진입점(T046). 앱 내비게이션을 건드리지 않으려고 별도 런처 항목으로 연다. */
@AndroidEntryPoint
class SimulatorActivity : ComponentActivity() {
    private val model: SimulatorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LearnRunTheme {
                val state by model.state.collectAsState()
                SimulatorScreen(state = state, actions = model)
            }
        }
    }
}

/** 이 앱 빌드의 기준 버전. 시나리오가 쓰는 기능의 규칙 버전만 골라 비교한다(BASELINE_MISMATCH). */
object AppBaseline {
    val ruleVersions: Map<String, String> =
        mapOf(
            "tracking" to TrackingRuleConfig.DEFAULT.version,
            "fatigue" to FatigueRuleSet.DEFAULT.version,
            "stage" to StageRuleConfig.RULE_VERSION,
        )

    fun load(name: String): ScenarioParseResult {
        val text = ScenarioResources.text(name)
        val declared =
            (ScenarioParser.parse(text) as? ScenarioParseResult.Valid)?.scenario?.baseline?.ruleVersions
                ?: return ScenarioParser.parse(text)
        val expected = ExpectedBaseline(BuildConfig.VERSION_NAME, declared.keys.associateWith { ruleVersions[it] ?: "unknown" })
        return ScenarioParser.parse(text, expected)
    }
}

@HiltViewModel
class SimulatorViewModel
    @Inject
    constructor(
        private val session: SimulatorSession,
        private val servers: SimulatorServerFactory,
        private val courses: CourseStore,
        private val auth: AuthRepositoryImpl,
        private val databases: UserDatabaseProvider,
        reader: RunSessionReader,
    ) : ViewModel(),
        SimulatorActions {
        private data class Local(
            val selected: String? = null,
            val scenario: Scenario? = null,
            val scenarioError: String? = null,
            val runner: RunnerDraft? = null,
            val speed: Int = 10,
            val serverToken: String? = null,
            val serverError: String? = null,
            val usePreparedCourse: Boolean = false,
            // 저장된 세션을 확인하기 전에는 null이다.
            val signedIn: Boolean? = null,
            val storageMode: StorageMode = StorageMode.TEST,
            val startState: StartState = StartState.SCENARIO,
            // 지금 계정 상태에서 고른 기록 도전·목표 페이스 맞춤(FR-036·037).
            val challenge: Boolean = false,
            val matchTargetPace: Boolean = false,
            val dialog: SimulatorDialog? = null,
            // 확인 창에서 받은 답. 시작 한 번에만 쓴다.
            val serverAcknowledged: Boolean = false,
            val backup: OperationalBackup.Info? = null,
            val backupMessage: String? = null,
        )

        private val local = MutableStateFlow(Local())
        private var server: SimulatorServer? = null

        val state: StateFlow<SimulatorUiState> =
            combine(local, session.status, reader.snapshot, preparedCourse()) { local, status, run, prepared ->
                SimulatorUiState(
                    scenarios = ScenarioResources.available(),
                    selectedScenario = local.selected,
                    scenarioError = local.scenarioError,
                    runner = local.runner,
                    scenarioRunner = local.scenario?.runner?.toDraft(),
                    speed = local.speed,
                    playback = status.state,
                    virtualAtMs = status.virtualAtMs,
                    endAtMs = status.endAtMs ?: local.scenario?.endAtMs,
                    message = status.message,
                    judgement = status.judgement,
                    runState = run?.state?.name,
                    runDistanceMeters = run?.distanceMeters,
                    serverOn = local.serverToken != null,
                    serverToken = local.serverToken,
                    serverError = local.serverError,
                    recoverable = local.scenario?.recovery != null && session.pendingRecovery() != null,
                    preparedCourse = prepared,
                    usePreparedCourse = local.usePreparedCourse && prepared != null,
                    signedIn = local.signedIn,
                    storageMode = local.storageMode,
                    startState = local.startState,
                    runStorageMode = status.storageMode,
                    serverFlavor = SERVER_FLAVOR,
                    backupCreatedAt = local.backup?.createdAt?.let(BACKUP_TIME::format),
                    backupAvailable = local.backup?.state == OperationalBackup.State.AVAILABLE,
                    backupMessage = local.backupMessage,
                    scenarioHasStage = local.scenario?.let(::hasStage) == true,
                    notCompared = notCompared(local, prepared != null),
                    runKindChoosable = runKindChoosable(local),
                    challenge = local.challenge,
                    matchTargetPace = local.matchTargetPace,
                    runKind = status.runKind,
                    matchedPaceSecPerKm = status.matchedPaceSecPerKm,
                    scenarioHasOutcome = local.scenario?.outcome != null,
                    outcome = status.outcome,
                    dialog = local.dialog,
                )
            }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyState())

        init {
            session.enable()
            viewModelScope.launch {
                // 앱 프로세스가 이 화면부터 열리면 계정 DB가 닫혀 있다. 본 앱 시작 화면처럼 저장된 세션으로 연다.
                // 테스트 공간에 들어가 있으면 이미 열려 있으므로 다시 열지 않는다.
                if (databases.currentUserId() == null) auth.resumeSession()
                auth.observeSession().collect { signed -> local.update { it.copy(signedIn = signed != null) } }
            }
            // 실행 전에 붙은 대시보드도 새 실행을 보게 한다.
            viewModelScope.launch { session.stream.collect { stream -> server?.follow(stream) } }
            // 반영 실행을 시작·종료하거나 계정이 바뀌면 백업 정보를 다시 읽는다.
            viewModelScope.launch {
                combine(session.status.map { it.state }, local.map { it.signedIn }) { _, _ -> }.collect { refreshBackup() }
            }
            ScenarioResources.available().firstOrNull()?.let(::selectScenario)
        }

        override fun selectScenario(name: String) {
            when (val parsed = AppBaseline.load(name)) {
                is ScenarioParseResult.Valid -> {
                    val runner = parsed.scenario.runner
                    local.update {
                        it.copy(
                            selected = name,
                            scenario = parsed.scenario,
                            scenarioError = null,
                            runner = runner.toDraft(),
                            speed = parsed.scenario.initialSpeed,
                        )
                    }
                }

                is ScenarioParseResult.Invalid -> {
                    local.update {
                        it.copy(
                            selected = name,
                            scenario = null,
                            runner = null,
                            scenarioError =
                                parsed.errors.take(3).joinToString { e ->
                                    "${e.code} ${e.path}"
                                },
                        )
                    }
                }
            }
        }

        override fun selectFitness(fitness: Fitness) {
            val preset = RunnerModel.preset(fitness)
            local.update {
                it.copy(
                    runner = it.runner?.copy(fitness = fitness, basePaceSecPerKm = preset.paceSecPerKm, baseCadenceSpm = preset.cadenceSpm),
                )
            }
        }

        override fun resetRunner() = local.update { it.copy(runner = it.scenario?.runner?.toDraft()) }

        override fun finishAppRun() {
            viewModelScope.launch { session.finishAppRun() }
        }

        override fun adjustPace(deltaSecPerKm: Double) =
            local.update {
                it.copy(
                    runner =
                        it.runner?.let { r ->
                            r.copy(
                                basePaceSecPerKm =
                                    (
                                        r.basePaceSecPerKm +
                                            deltaSecPerKm
                                    ).coerceAtLeast(MIN_PACE),
                            )
                        },
                )
            }

        override fun adjustMaxHeartRate(deltaBpm: Double) =
            local.update {
                it.copy(
                    runner =
                        it.runner?.let { r ->
                            r.copy(
                                maxHeartRateBpm =
                                    (
                                        r.maxHeartRateBpm +
                                            deltaBpm
                                    ).coerceAtLeast(MIN_HEART_RATE),
                            )
                        },
                )
            }

        override fun adjustCadence(deltaSpm: Double) =
            local.update {
                it.copy(
                    runner =
                        it.runner?.let { r ->
                            r.copy(
                                baseCadenceSpm =
                                    (
                                        r.baseCadenceSpm +
                                            deltaSpm
                                    ).coerceAtLeast(MIN_CADENCE),
                            )
                        },
                )
            }

        override fun selectSpeed(speed: Int) {
            local.update { it.copy(speed = speed) }
            if (session.status.value.running) session.setSpeed(speed)
        }

        override fun start() = start(overwriteBackup = false)

        private fun start(overwriteBackup: Boolean) {
            val current = local.value
            val scenario = current.scenario ?: return
            val runner = current.runner ?: return
            val edited =
                scenario.copy(
                    runner =
                        scenario.runner.copy(
                            fitness = runner.fitness,
                            basePaceSecPerKm = runner.basePaceSecPerKm,
                            maxHeartRateBpm = runner.maxHeartRateBpm,
                            baseHeartRateBpm = scenario.runner.baseHeartRateBpm.coerceAtMost(runner.maxHeartRateBpm),
                            baseCadenceSpm = runner.baseCadenceSpm,
                        ),
                )
            // 웹에서 준비한 코스는 시작할 때의 사본만 쓴다. 실행 중 다시 저장해도 이 실행은 바뀌지 않는다.
            val run = if (current.usePreparedCourse) courses.applyTo(edited) else edited
            // 반영 모드는 시작 전에 서버 전송과 이전 백업 덮어쓰기를 확인한다(FR-030·034).
            val reflect = current.storageMode == StorageMode.REFLECT
            if (reflect && SERVER_FLAVOR &&
                !current.serverAcknowledged
            ) {
                return local.update { it.copy(dialog = SimulatorDialog.SERVER_TRANSFER) }
            }
            if (reflect && !overwriteBackup && current.backup?.state == OperationalBackup.State.AVAILABLE) {
                return local.update { it.copy(dialog = SimulatorDialog.OVERWRITE_BACKUP) }
            }
            // 조작 이력 내보내기는 원본 JSON에 적용한 명령을 합친다.
            val source = current.selected?.let { Json.parseToJsonElement(ScenarioResources.text(it)).jsonObject }
            val comparison = comparison(scenario.runner.toDraft(), runner, current.usePreparedCourse)
            val options =
                RunOptions(
                    storageMode = current.storageMode,
                    startState = if (reflect) current.startState else StartState.SCENARIO,
                    serverTransferAcknowledged = current.serverAcknowledged,
                    overwriteBackup = overwriteBackup,
                    challenge = runKindChoosable(current) && current.challenge,
                    matchTargetPace = runKindChoosable(current) && current.matchTargetPace,
                )
            local.update { it.copy(serverAcknowledged = false, backupMessage = null) }
            viewModelScope.launch {
                session.start(run, current.speed, source, comparison, options = options)
                refreshBackup()
            }
        }

        override fun selectStorageMode(mode: StorageMode) = local.update { it.copy(storageMode = mode) }

        override fun selectStartState(startState: StartState) = local.update { it.copy(startState = startState) }

        override fun selectChallenge(challenge: Boolean) = local.update { it.copy(challenge = challenge) }

        override fun matchTargetPace(on: Boolean) = local.update { it.copy(matchTargetPace = on) }

        // 반영 모드·지금 계정 상태에서 기록 유지 시나리오만 달리기 종류와 목표 페이스 맞춤을 고른다(FR-036·037).
        private fun runKindChoosable(local: Local): Boolean =
            local.storageMode == StorageMode.REFLECT &&
                local.startState == StartState.CURRENT_ACCOUNT &&
                local.scenario?.let(SimulatorStart::kind) == RunKind.MAINTENANCE

        override fun requestRestore() = local.update { it.copy(dialog = SimulatorDialog.RESTORE, backupMessage = null) }

        override fun confirmDialog() {
            val dialog = local.value.dialog ?: return
            local.update { it.copy(dialog = null) }
            when (dialog) {
                SimulatorDialog.SERVER_TRANSFER -> {
                    local.update { it.copy(serverAcknowledged = true) }
                    start()
                }

                SimulatorDialog.OVERWRITE_BACKUP -> {
                    start(overwriteBackup = true)
                }

                SimulatorDialog.RESTORE -> {
                    viewModelScope.launch {
                        val message =
                            when (val result = session.restoreBackup()) {
                                is OperationalBackup.Outcome.Done -> "반영 전 상태로 되돌렸다. 본 앱 화면을 다시 열면 바뀐 데이터가 보인다."
                                is OperationalBackup.Outcome.Rejected -> result.message
                            }
                        local.update { it.copy(backupMessage = message) }
                        refreshBackup()
                    }
                }
            }
        }

        override fun dismissDialog() = local.update { it.copy(dialog = null, serverAcknowledged = false) }

        private suspend fun refreshBackup() {
            val info = withContext(Dispatchers.IO) { session.backupInfo() }
            local.update { it.copy(backup = info) }
        }

        // 실행 전에 알려 주는 비교하지 않을 이유. 시작할 때 세션이 같은 이유로 판정을 끈다.
        private fun notCompared(
            local: Local,
            preparedAvailable: Boolean,
        ): List<ComparisonReason> {
            val scenario = local.scenario ?: return emptyList()
            val runner = local.runner ?: return emptyList()
            val reasons =
                (
                    comparison(
                        scenario.runner.toDraft(),
                        runner,
                        local.usePreparedCourse && preparedAvailable,
                    ) as? ComparisonMode.Disabled
                )?.reasons.orEmpty()
            val current = local.storageMode == StorageMode.REFLECT && local.startState == StartState.CURRENT_ACCOUNT
            return if (current) reasons + ComparisonReason.CurrentAccount else reasons
        }

        // 시나리오와 다르게 시작한 실행은 기대 결과와 비교하지 않는다(FR-026).
        private fun comparison(
            scenario: RunnerDraft,
            runner: RunnerDraft,
            preparedCourse: Boolean,
        ): ComparisonMode {
            val fields =
                buildList {
                    if (runner.fitness != scenario.fitness) add("fitness")
                    if (runner.basePaceSecPerKm != scenario.basePaceSecPerKm) add("basePaceSecPerKm")
                    if (runner.maxHeartRateBpm != scenario.maxHeartRateBpm) add("maxHeartRateBpm")
                    if (runner.baseCadenceSpm != scenario.baseCadenceSpm) add("baseCadenceSpm")
                }
            val reasons =
                buildList {
                    if (fields.isNotEmpty()) add(ComparisonReason.RunnerEdited(fields))
                    if (preparedCourse) add(ComparisonReason.PreparedCourse)
                }
            return if (reasons.isEmpty()) ComparisonMode.Enabled else ComparisonMode.Disabled(reasons)
        }

        override fun usePreparedCourse(on: Boolean) = local.update { it.copy(usePreparedCourse = on) }

        // 웹이 저장한 준비 코스 이름. 서버 스레드에서 저장하므로 주기적으로 다시 읽는다.
        private fun preparedCourse() =
            flow {
                while (true) {
                    emit(courses.next()?.let { "${it.name} (${"%.2f".format(it.totalDistanceMeters * it.repeatCount / 1_000)}km)" })
                    delay(COURSE_REFRESH_MS)
                }
            }.distinctUntilChanged()

        override fun stop() {
            viewModelScope.launch { session.stop() }
        }

        // 강제 종료 뒤 재실행. 러너 값은 시나리오 그대로 써야 끊긴 실행과 같은 입력이 이어진다.
        override fun recover() {
            val current = local.value
            val scenario = current.scenario ?: return
            val source = current.selected?.let { Json.parseToJsonElement(ScenarioResources.text(it)).jsonObject }
            viewModelScope.launch { session.recover(scenario, current.speed, source) }
        }

        override fun decideRecovery(resume: Boolean) {
            viewModelScope.launch { session.decideRecovery(if (resume) RecoveryDecision.RESUME else RecoveryDecision.FINISH) }
        }

        override fun pause() = session.pause()

        override fun resume() = session.resume()

        override fun setServer(on: Boolean) {
            if (on == (server != null)) return
            if (!on) {
                server?.close()
                server = null
                local.update { it.copy(serverToken = null, serverError = null) }
                return
            }
            val created = servers.create()
            try {
                val token = created.open()
                server = created
                local.update { it.copy(serverToken = token, serverError = null) }
            } catch (e: SimulatorServer.PortInUseException) {
                local.update { it.copy(serverToken = null, serverError = "포트 ${SimulatorServer.PORT}을 이미 쓰고 있어 서버를 켜지 못했다") }
            } catch (e: java.io.IOException) {
                local.update { it.copy(serverToken = null, serverError = "서버를 켜지 못했다: ${e.message}") }
            }
        }

        override fun onCleared() {
            server?.close()
            server = null
        }

        private fun emptyState() =
            SimulatorUiState(
                scenarios = emptyList(),
                selectedScenario = null,
                scenarioError = null,
                runner = null,
                scenarioRunner = null,
                speed = 10,
                playback = SimulatorSession.State.DISABLED,
                virtualAtMs = 0,
                endAtMs = null,
                message = null,
                runState = null,
                runDistanceMeters = null,
                serverOn = false,
                serverToken = null,
                serverError = null,
            )

        private fun VirtualRunner.toDraft() = RunnerDraft(fitness, basePaceSecPerKm, maxHeartRateBpm, baseCadenceSpm)

        private companion object {
            const val MIN_PACE = 180.0
            const val MIN_HEART_RATE = 100.0
            const val MIN_CADENCE = 60.0
            const val COURSE_REFRESH_MS = 2_000L
            val SERVER_FLAVOR = BuildConfig.FLAVOR == "server"
            val BACKUP_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("M월 d일 HH:mm").withZone(ZoneId.systemDefault())
        }
    }
