package com.learnrun.app.watch

import android.app.Application
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.tracking.RunCheckpointWriter
import com.learnrun.core.data.tracking.RunStartWriter
import com.learnrun.core.domain.coach.InMemoryPhraseRegistry
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.interval.IntervalPolicy
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.tracking.StageRunPolicy
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.watch.WatchMeasurementStarter
import com.learnrun.core.domain.watch.WatchStartDecision
import com.learnrun.core.fixtures.fake.FakePermissionStateProvider
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryConsentRepository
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Optional
import java.util.UUID

/**
 * T018: 휴대폰+워치 시작 전 워치 확인을 실제 006 controller·Room 시작 트랜잭션과 연결해 본다(013 FR-012).
 * 001 시작 조건은 저장 뒤 바꿀 수 없으므로, 확인 결과에 따라 처음부터 맞는 방식으로 저장되는지 확인한다.
 * 엔진은 Dispatchers.Default에서 실행되므로 가상 시간 대신 runBlocking으로 위치 등록 대기와 시간 기준을 맞춘다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PhoneWatchStartFallbackTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val userId = Id(UUID.fromString("00000000-0013-4000-8000-000000000218"))
    private val clock = FixedClock(IntervalSamples.STARTED_AT, IntervalSamples.ZONE)
    private val ids = SeededIdGenerator(218)
    private val scope = CoroutineScope(Dispatchers.Default)
    private val config = TrackingRuleConfig.DEFAULT
    private val monotonic =
        object : MonotonicClock {
            override fun elapsedRealtimeNanos() = 0L

            override fun bootCount() = 1
        }
    private val holder = ActiveRunSessionHolder()
    private lateinit var databases: UserDatabaseProvider
    private lateinit var stages: StageRepositoryImpl
    private lateinit var runs: RunRepositoryImpl
    private lateinit var store: RunCheckpointWriter
    private lateinit var controllerFor: (WatchMeasurementStarter?) -> RunSessionControllerImpl
    private lateinit var tts: TtsVoiceOutput

    @Before
    fun setUp() =
        runBlocking {
            context.deleteDatabase(UserDatabaseProvider.fileName(userId))
            databases = UserDatabaseProvider(context)
            databases.open(userId)
            val outbox = OutboxWriter(ids)
            val consents = InMemoryConsentRepository(userId, clock, ids, emptyMap())
            stages = StageRepositoryImpl(databases, outbox, clock, StageRuleEngineImpl(), ids, consents)
            runs = RunRepositoryImpl(databases, outbox, clock, ids, RunCompletionNotifier(), consents)
            store = RunCheckpointWriter(databases, runs)
            val voice =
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
            val metronome =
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
            val factory =
                RunEngineFactory(
                    config,
                    clock,
                    monotonic,
                    store,
                    voice,
                    holder,
                    object : LocationUpdates {
                        // 위치 요청 등록만 알리고 fix는 내지 않는다. 006은 등록을 확인해야 시작한다(005 T067).
                        override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
                            flow {
                                onRegistered()
                                awaitCancellation()
                            }

                        override fun availability(): Flow<LocationAvailability> = emptyFlow()
                    },
                    BarometerSource(context),
                    StepCounterSource(context),
                    Optional.empty(),
                    tts,
                    PauseTonePlayer(),
                    RunNotification(context),
                    emptyFlow(),
                )
            controllerFor = { starter ->
                RunSessionControllerImpl(
                    context,
                    stages,
                    runs,
                    RunStartWriter(databases, runs),
                    store,
                    mapOf("INTERVAL" to IntervalPolicy, "STAGE" to StageRunPolicy),
                    factory,
                    FakePermissionStateProvider(clock),
                    clock,
                    monotonic,
                    config,
                    metronome,
                    scope,
                    Optional.ofNullable(starter),
                )
            }
        }

    @After
    fun tearDown() =
        runBlocking {
            scope.coroutineContext[Job]!!.cancelAndJoin()
            tts.shutdown()
            databases.delete(userId)
        }

    private val watchRunId = Id(UUID.fromString("00000000-0013-4000-8000-000000000318"))

    // 스테이지 없이도 시작할 수 있는 인터벌을 휴대폰+워치로 고른 요청.
    private fun phoneWatchRequest(mode: RunMode = RunMode.PHONE_WATCH): RunStartRequest {
        val base = TrackingStarts.maintenance25Min(startedAt = clock.now()).copy(kind = RunKind.INTERVAL, mode = mode, phonePosition = null)
        return RunStartRequest(
            base.copy(startSnapshot = base.startSnapshot!!.copy(currentStageNumber = 6, selectedStageNumber = 3)),
            IntervalSamples.plan(IntervalSamples.USER_C),
        )
    }

    private class RecordingStarter(
        private val decide: (RunStartRequest) -> WatchStartDecision,
    ) : WatchMeasurementStarter {
        val calls = mutableListOf<RunStartRequest>()

        override suspend fun confirm(request: RunStartRequest): WatchStartDecision {
            calls += request
            return decide(request)
        }
    }

    // 013 bridge처럼 runId를 미리 발급해 넣는다.
    private fun RunStartRequest.withRunId() = copy(start = start.copy(runId = watchRunId))

    @Test
    fun `워치 확인이 없으면 휴대폰만과 기본 위치로 저장하고 한 번 알린다`() =
        runBlocking {
            val starter =
                RecordingStarter { request ->
                    val fallback =
                        request.withRunId().let {
                            it.copy(
                                start = it.start.copy(mode = RunMode.PHONE, phonePosition = PhonePosition.POCKET),
                            )
                        }
                    WatchStartDecision(fallback, fellBack = true)
                }
            val controller = controllerFor(starter)

            val result = controller.start(phoneWatchRequest())

            assertTrue("$result", result is DomainResult.Success)
            assertEquals(watchRunId, result.getOrNull())
            val saved = runs.observe(watchRunId).first()!!
            assertEquals(RunMode.PHONE, saved.mode)
            assertEquals(PhonePosition.POCKET, saved.phonePosition)
            assertTrue(holder.snapshot.first { it != null }!!.watchStartFailed)
            assertEquals(1, starter.calls.size)
            assertEquals(DomainResult.Success(Unit), controller.finish())
        }

    @Test
    fun `워치 확인이 되면 휴대폰+워치로 저장하고 알리지 않는다`() =
        runBlocking {
            val starter = RecordingStarter { WatchStartDecision(it.withRunId(), fellBack = false) }
            val controller = controllerFor(starter)

            val result = controller.start(phoneWatchRequest())

            assertTrue("$result", result is DomainResult.Success)
            val saved = runs.observe(watchRunId).first()!!
            assertEquals(RunMode.PHONE_WATCH, saved.mode)
            assertFalse(holder.snapshot.first { it != null }!!.watchStartFailed)
            assertEquals(DomainResult.Success(Unit), controller.finish())
        }

    @Test
    fun `휴대폰만 요청은 워치 확인을 부르지 않는다`() =
        runBlocking {
            val starter = RecordingStarter { WatchStartDecision(it, fellBack = false) }
            val controller = controllerFor(starter)
            val phone = phoneWatchRequest(RunMode.PHONE).let { it.copy(start = it.start.copy(phonePosition = PhonePosition.ARMBAND)) }

            val result = controller.start(phone)

            assertTrue("$result", result is DomainResult.Success)
            assertEquals(0, starter.calls.size)
            assertEquals(DomainResult.Success(Unit), controller.finish())
        }
}
