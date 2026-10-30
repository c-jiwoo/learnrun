package com.learnrun.app.watch

import android.content.Context
import com.learnrun.app.assessment.AssessmentPolicyModule
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.tracking.RunCheckpointWriter
import com.learnrun.core.data.tracking.RunStartWriter
import com.learnrun.core.domain.coach.InMemoryPhraseRegistry
import com.learnrun.core.domain.interval.IntervalPolicy
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.tracking.StageRunPolicy
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.watch.WatchMeasurementStarter
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryConsentRepository
import com.learnrun.core.fixtures.fake.RecordingSyncCoordinator
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.tracking.audio.MetronomeController
import com.learnrun.feature.tracking.audio.MetronomeSound
import com.learnrun.feature.tracking.audio.PauseTonePlayer
import com.learnrun.feature.tracking.audio.SpeakOutcome
import com.learnrun.feature.tracking.audio.TtsVoiceOutput
import com.learnrun.feature.tracking.audio.VoiceGuidanceQueue
import com.learnrun.feature.tracking.audio.VoiceOutput
import com.learnrun.feature.tracking.engine.ActiveRunSessionHolder
import com.learnrun.feature.tracking.engine.RunEngineFactory
import com.learnrun.feature.tracking.engine.RunSessionControllerImpl
import com.learnrun.feature.tracking.service.RunNotification
import com.learnrun.feature.tracking.source.BarometerSource
import com.learnrun.feature.tracking.source.StepCounterSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import java.util.Optional

/**
 * 실제 006 controller·엔진과 001 Room 저장소를 잇는 013 테스트 준비(T018·T019). Robolectric에서 쓴다.
 * 위치는 요청 등록만 알리고 fix는 내지 않는다. 006은 등록을 확인해야 시작한다(005 T067).
 * 엔진은 Dispatchers.Default에서 돌므로 테스트는 runBlocking으로 실제 시간을 쓴다.
 */
class RunControllerHarness(
    private val context: Context,
    private val userId: Id,
    seed: Long,
    val monotonic: MonotonicClock = FIXED_MONOTONIC,
) {
    val clock = FixedClock(IntervalSamples.STARTED_AT, IntervalSamples.ZONE)
    val ids = SeededIdGenerator(seed)
    val holder = ActiveRunSessionHolder()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val config = TrackingRuleConfig.DEFAULT
    lateinit var databases: UserDatabaseProvider
        private set
    lateinit var stages: StageRepositoryImpl
        private set
    lateinit var runs: RunRepositoryImpl
        private set
    private lateinit var store: RunCheckpointWriter
    private lateinit var tts: TtsVoiceOutput
    private lateinit var voice: VoiceGuidanceQueue
    private lateinit var metronome: MetronomeController

    suspend fun open() {
        context.deleteDatabase(UserDatabaseProvider.fileName(userId))
        databases = UserDatabaseProvider(context)
        databases.open(userId)
        val outbox = OutboxWriter(ids)
        val consents = InMemoryConsentRepository(userId, clock, ids, emptyMap())
        stages = StageRepositoryImpl(databases, outbox, clock, StageRuleEngineImpl(), ids, consents)
        runs = RunRepositoryImpl(databases, outbox, clock, ids, RunCompletionNotifier(), consents)
        store = RunCheckpointWriter(databases, runs, RecordingSyncCoordinator())
        voice =
            VoiceGuidanceQueue(
                InMemoryPhraseRegistry(),
                object : VoiceOutput {
                    override suspend fun speak(
                        text: String,
                        onStarted: () -> Unit,
                    ): SpeakOutcome = SpeakOutcome.DONE

                    override fun stop() = Unit
                },
                clock,
                { 0L },
                scope,
                { true },
                { false },
                { false },
                config.version,
            )
        voice.start()
        metronome =
            MetronomeController(
                object : MetronomeSound {
                    override fun start(spm: Int) = true

                    override fun stop() = Unit

                    override fun setGain(gain: Float) = Unit
                },
                MutableStateFlow(false),
                scope,
            )
        tts = TtsVoiceOutput(context)
    }

    suspend fun close() {
        scope.coroutineContext[Job]!!.cancelAndJoin()
        tts.shutdown()
        databases.delete(userId)
    }

    fun controller(
        starter: WatchMeasurementStarter? = null,
        watchLive: WatchLiveData? = null,
        locations: LocationUpdates? = null,
        permissions: PermissionStateProvider = FakePermissionStateProvider(clock),
    ): RunSessionControllerImpl {
        val factory =
            RunEngineFactory(
                config,
                clock,
                monotonic,
                store,
                voice,
                holder,
                locations ?: object : LocationUpdates {
                    override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
                        flow {
                            onRegistered()
                            awaitCancellation()
                        }

                    override fun availability(): Flow<LocationAvailability> = emptyFlow()
                },
                BarometerSource(context),
                StepCounterSource(context),
                Optional.ofNullable(watchLive),
                tts,
                PauseTonePlayer(),
                RunNotification(context),
                emptyFlow(),
            )
        return RunSessionControllerImpl(
            context,
            stages,
            runs,
            RunStartWriter(databases, runs),
            store,
            mapOf("INTERVAL" to IntervalPolicy, "STAGE" to StageRunPolicy, "ASSESSMENT" to AssessmentPolicyModule.assessmentPolicy()),
            factory,
            permissions,
            clock,
            monotonic,
            config,
            metronome,
            scope,
            holder,
            Optional.ofNullable(starter),
        )
    }

    /** 스테이지 없이도 시작할 수 있는 인터벌을 고른 요청. 005처럼 runId는 비워 둔다. */
    fun intervalRequest(mode: RunMode = RunMode.PHONE_WATCH): RunStartRequest {
        val base =
            TrackingStarts
                .maintenance25Min(startedAt = clock.now())
                .copy(kind = RunKind.INTERVAL, mode = mode, phonePosition = null, runId = null)
        return RunStartRequest(
            base.copy(startSnapshot = base.startSnapshot!!.copy(currentStageNumber = 6, selectedStageNumber = 3)),
            IntervalSamples.plan(IntervalSamples.USER_C),
        )
    }

    companion object {
        val FIXED_MONOTONIC =
            object : MonotonicClock {
                override fun elapsedRealtimeNanos() = 0L

                override fun bootCount() = 1
            }

        /** 실제 경과 시간. 워치 샘플이 최근 값으로 인정되도록 엔진과 bridge가 같은 시계를 쓴다. */
        val REAL_MONOTONIC =
            object : MonotonicClock {
                override fun elapsedRealtimeNanos() = System.nanoTime()

                override fun bootCount() = 1
            }
    }
}
