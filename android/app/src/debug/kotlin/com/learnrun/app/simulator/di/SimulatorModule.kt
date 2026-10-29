package com.learnrun.app.simulator.di

import android.content.Context
import com.learnrun.app.simulator.SimulatorRecovery
import com.learnrun.app.simulator.SimulatorSession
import com.learnrun.app.simulator.executionLogRoot
import com.learnrun.app.simulator.server.SimulatorServer
import com.learnrun.app.simulator.storage.CourseStore
import com.learnrun.app.simulator.storage.ExecutionLogStore
import com.learnrun.app.simulator.storage.InitialDataSeeder
import com.learnrun.app.simulator.storage.SimulatorStorage
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.feature.tracking.audio.VoiceGuidanceQueue
import com.learnrun.feature.tracking.di.FatigueSignals
import com.learnrun.feature.tracking.engine.RunSessionControllerImpl
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.runBlocking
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
            )
        }
}

fun interface SimulatorServerFactory {
    fun create(): SimulatorServer
}
