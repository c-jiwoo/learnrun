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
import com.learnrun.app.simulator.di.SimulatorServerFactory
import com.learnrun.app.simulator.judge.ComparisonMode
import com.learnrun.app.simulator.judge.ComparisonReason
import com.learnrun.app.simulator.server.SimulatorServer
import com.learnrun.app.simulator.storage.CourseStore
import com.learnrun.core.data.auth.AuthRepositoryImpl
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.interval.IntervalRuleConfig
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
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
            "interval" to IntervalRuleConfig.RULE_VERSION,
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

        override fun start() {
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
            // 조작 이력 내보내기는 원본 JSON에 적용한 명령을 합친다.
            val source = current.selected?.let { Json.parseToJsonElement(ScenarioResources.text(it)).jsonObject }
            val comparison = comparison(scenario.runner.toDraft(), runner, current.usePreparedCourse)
            viewModelScope.launch { session.start(run, current.speed, source, comparison) }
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
        }
    }
