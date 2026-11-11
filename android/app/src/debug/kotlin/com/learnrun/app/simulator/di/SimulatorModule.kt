package com.learnrun.app.simulator.di

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.SystemClock
import android.provider.Settings
import com.learnrun.app.BuildConfig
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
import com.learnrun.app.simulator.storage.OperationalBackup
import com.learnrun.app.simulator.storage.SimulatorStorage
import com.learnrun.app.simulator.storage.latestActiveConsentAt
import com.learnrun.app.simulator.ui.AppBaseline
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.report.PendingReportFinalizer
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import com.learnrun.feature.tracking.audio.VoiceGuidanceQueue
import com.learnrun.feature.tracking.di.FatigueSignals
import com.learnrun.feature.tracking.engine.ActiveRunSessionHolder
import com.learnrun.feature.tracking.engine.RunSessionControllerImpl
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.Multibinds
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
import java.time.Instant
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
        finalizer: PendingReportFinalizer,
        backup: OperationalBackup,
        profiles: ProfileRepository,
        plans: TodayRunPlanReader,
        holder: ActiveRunSessionHolder,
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
            finalizer = finalizer,
            reflect =
                SimulatorSession.ReflectSupport(
                    backup = backup,
                    serverFlavor = BuildConfig.FLAVOR == "server",
                    now = Instant::now,
                    elapsedRealtimeNanos = SystemClock::elapsedRealtimeNanos,
                    bootCount = { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0) },
                    profiles = profiles,
                    plans = plans,
                    latestConsentAt = {
                        val userId = databases.currentUserId()
                        val db = databases.currentOrNull()
                        if (userId == null || db == null) {
                            null
                        } else {
                            db
                                .consentRecordDao()
                                .listAll(userId.toString())
                                .filter { it.withdrawnAt == null }
                                .maxOfOrNull { it.agreedAt }
                        }
                    },
                ),
            suppressFinished = holder::suppressFinished,
        )

    /** 반영 모드 백업(T103). 시뮬레이터 실행 상태는 SimulatorSession이 막고, 여기서는 본 앱 달리기와 테스트 저장 공간만 본다. */
    @Provides
    @Singleton
    fun operationalBackup(
        @ApplicationContext context: Context,
        databases: UserDatabaseProvider,
        storage: SimulatorStorage,
        reader: RunSessionReader,
        extras: Set<@JvmSuppressWildcards OperationalBackup.Extra>,
    ): OperationalBackup =
        OperationalBackup(
            databaseFile = { context.getDatabasePath(UserDatabaseProvider.fileName(it)) },
            root = File(context.filesDir, "simulator/backups"),
            databases = databases,
            extras = extras,
            schemaVersion = { user ->
                val path = context.getDatabasePath(UserDatabaseProvider.fileName(user)).path
                SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY).use { it.version }
            },
            appVersion = BuildConfig.VERSION_NAME,
            busy = {
                when {
                    reader.snapshot.value != null -> "본 앱 달리기가 진행 중이다. 끝낸 뒤 다시 한다"
                    storage.currentNamespace != null -> "시뮬레이터 테스트 저장 공간을 쓰는 중이다"
                    else -> null
                }
            },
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

/** 반영 모드 백업에 함께 넣을 DB 밖 파일. 기본은 없고 fake flavor가 가짜 서버 상태를 더한다(T110). */
@Module
@InstallIn(SingletonComponent::class)
abstract class OperationalBackupExtrasModule {
    @Multibinds
    abstract fun extras(): Set<OperationalBackup.Extra>
}

fun interface SimulatorServerFactory {
    fun create(): SimulatorServer
}
