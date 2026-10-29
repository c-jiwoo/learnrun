package com.learnrun.app.simulator.di

import android.content.Context
import com.learnrun.app.simulator.SimulatorRecovery
import com.learnrun.app.simulator.SimulatorSession
import com.learnrun.app.simulator.executionLogRoot
import com.learnrun.app.simulator.judge.ExecutionJudge
import com.learnrun.app.simulator.server.ObservationPublisher
import com.learnrun.app.simulator.server.SimulatorServer
import com.learnrun.app.simulator.server.WebExecutionControl
import com.learnrun.app.simulator.storage.CourseStore
import com.learnrun.app.simulator.storage.ExecutionLogStore
import com.learnrun.app.simulator.storage.InitialDataSeeder
import com.learnrun.app.simulator.storage.SimulatorStorage
import com.learnrun.app.simulator.ui.AppBaseline
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import com.learnrun.feature.tracking.audio.VoiceGuidanceQueue
import com.learnrun.feature.tracking.di.FatigueSignals
import com.learnrun.feature.tracking.engine.RunSessionControllerImpl
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.FileNotFoundException
import javax.inject.Singleton

/** 015 시뮬레이터 debug 바인딩(T044). 세션·저장소·로그는 앱 하나에 하나씩이고, 서버는 화면에서 켤 때마다 새로 만든다. */
@Module
@InstallIn(SingletonComponent::class)
object SimulatorModule {
    @Provides
    @Singleton
    fun executionLogStore(
        @ApplicationContext context: Context,
    ): ExecutionLogStore = ExecutionLogStore(executionLogRoot(context.filesDir))

    @Provides
    @Singleton
    fun simulatorSession(
        storage: SimulatorStorage,
        seeder: InitialDataSeeder,
        databases: UserDatabaseProvider,
        stages: StageRepository,
        controller: RunSessionController,
        reader: RunSessionReader,
        voice: VoiceGuidance,
        logs: ExecutionLogStore,
        @ApplicationContext context: Context,
        recoveryCheck: RunSessionControllerImpl,
        voiceQueue: VoiceGuidanceQueue,
        @FatigueSignals fatigueSignals: SharedFlow<FatigueSignal>,
        runs: RunRepository,
    ): SimulatorSession =
        SimulatorSession(
            storage,
            seeder,
            databases,
            stages,
            controller,
            reader,
            voice,
            logs,
            recovery = SimulatorRecovery(File(context.filesDir, "simulator")),
            checkRecovery = recoveryCheck::checkRecovery,
            voiceRequests = voiceQueue.requests,
            fatigueSignals = fatigueSignals,
            runs = runs,
        )

    /** 다음 실행에 쓸 코스(T070). 웹에서 저장하고 앱 화면에서 실행할 때 고른다. */
    @Provides
    @Singleton
    fun courseStore(
        @ApplicationContext context: Context,
    ): CourseStore = CourseStore(File(context.filesDir, "simulator/courses"))

    /** 켤 때마다 새 서버. 정적 파일은 debug assets `simulator/` 아래만 읽는다. */
    @Provides
    fun simulatorServerFactory(
        @ApplicationContext context: Context,
        session: SimulatorSession,
        courses: CourseStore,
        databases: UserDatabaseProvider,
        reader: RunSessionReader,
    ): SimulatorServerFactory =
        SimulatorServerFactory {
            SimulatorServer(
                assets = { path ->
                    try {
                        context.assets.open("simulator/$path")
                    } catch (_: FileNotFoundException) {
                        null
                    }
                },
                observations = { session.stream.value },
                commands = { session.commands },
                // NanoHTTPD 요청 스레드에서 부른다.
                exports = { id -> runBlocking { session.export(id) } },
                courses = courses,
                scenarios = ::scenarioList,
                judgements = { id ->
                    session.status.value
                        .takeIf { it.simulationId == id }
                        ?.judgement
                        ?.let(ExecutionJudge::toJson)
                },
                executions =
                    WebExecutionControl(
                        state = { session.status.value.state },
                        signedIn = { databases.currentUserId() != null },
                        appRunActive = { reader.snapshot.value != null },
                        loadScenario = { name -> (AppBaseline.load(name) as? ScenarioParseResult.Valid)?.scenario },
                        startRun = { scenario, speed ->
                            // 웹 시작은 시나리오 러너 값 그대로라 비교한다. 조작 이력 내보내기를 위해 원본 JSON을 넘긴다.
                            val source =
                                runCatching {
                                    Json
                                        .parseToJsonElement(
                                            ScenarioResources.text(scenario.scenarioId),
                                        ).jsonObject
                                }.getOrNull()
                            session.start(scenario, speed, source, origin = ObservationPublisher.ORIGIN_WEB)
                        },
                        stopRun = { session.stop() },
                        launch = { block -> webScope.launch { block() } },
                    ),
                tokenFile = File(context.filesDir, "simulator/session-token"),
            )
        }

    // 웹 명령을 서버 스레드에서 받아 세션으로 넘긴다. 세션이 자기 스레드에서 순서를 지킨다.
    private val webScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private fun scenarioList(): JsonArray =
        JsonArray(
            ScenarioResources.available().mapNotNull { name ->
                (AppBaseline.load(name) as? ScenarioParseResult.Valid)?.scenario?.let { scenario ->
                    JsonObject(
                        mapOf(
                            "name" to JsonPrimitive(name),
                            "scenarioId" to JsonPrimitive(scenario.scenarioId),
                            "displayName" to JsonPrimitive(scenario.name),
                            "revision" to JsonPrimitive(scenario.revision),
                            "initialSpeed" to JsonPrimitive(scenario.initialSpeed),
                            "capabilities" to
                                JsonObject(
                                    scenario.capabilities
                                        .map { (feature, capability) ->
                                            feature.wireName to
                                                JsonPrimitive(capability.name)
                                        }.toMap(),
                                ),
                        ),
                    )
                }
            },
        )
}

fun interface SimulatorServerFactory {
    fun create(): SimulatorServer
}
