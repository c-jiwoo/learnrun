package com.learnrun.app.stage

import android.app.Application
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.data.tracking.RunCheckpointWriter
import com.learnrun.core.data.tracking.RunStartWriter
import com.learnrun.core.domain.coach.InMemoryPhraseRegistry
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.interval.IntervalPolicy
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.RunQuery
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.tracking.StageRunPolicy
import com.learnrun.core.domain.tracking.TrackingRuleConfig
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
 * 실제 controller → StageRepository(Room) → 시작 트랜잭션을 연결해 007 출발 호환성을 검사한다.
 * 엔진은 Dispatchers.Default에서 실행되므로 runBlocking으로 등록 대기와 엔진의 시간 기준을 맞춘다.
 * runTest의 가상 시간은 실제 위치 구독이 실행되기 전에 등록 제한 시간을 소진할 수 있다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class IntervalStartCompatibilityTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val userId = Id(UUID.fromString("00000000-0032-4000-8000-000000000001"))
    private val clock = FixedClock(IntervalSamples.STARTED_AT, IntervalSamples.ZONE)
    private val ids = SeededIdGenerator(32)
    private val scope = CoroutineScope(Dispatchers.Default)
    private val config = TrackingRuleConfig.DEFAULT
    private val monotonic =
        object : MonotonicClock {
            override fun elapsedRealtimeNanos() = 0L

            override fun bootCount() = 1
        }
    private lateinit var databases: UserDatabaseProvider
    private lateinit var stages: StageRepositoryImpl
    private lateinit var runs: RunRepositoryImpl
    private lateinit var store: RunCheckpointWriter
    private lateinit var controller: RunSessionControllerImpl
    private lateinit var tts: TtsVoiceOutput
    private val registrationRequested = CompletableDeferred<Unit>()
    private var registrationGate: CompletableDeferred<Unit>? = null
    private var registrationError: Throwable? = null
    private var registrationDelayMillis = 0L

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
            store = RunCheckpointWriter(databases, runs, RecordingSyncCoordinator())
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
            val holder = ActiveRunSessionHolder()
            val factory =
                RunEngineFactory(
                    config,
                    clock,
                    monotonic,
                    store,
                    voice,
                    holder,
                    object : LocationUpdates {
                        override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> =
                            kotlinx.coroutines.flow.flow {
                                registrationRequested.complete(Unit)
                                registrationError?.let { throw it }
                                registrationGate?.await()
                                delay(registrationDelayMillis)
                                onRegistered()
                                kotlinx.coroutines.awaitCancellation()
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
            controller =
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
                    holder,
                )
        }

    @After
    fun tearDown() =
        runBlocking {
            scope.coroutineContext[Job]!!.cancelAndJoin()
            tts.shutdown()
            databases.delete(userId)
        }

    private fun intervalRequest(): RunStartRequest {
        val base = TrackingStarts.maintenance25Min(startedAt = clock.now()).copy(kind = RunKind.INTERVAL)
        return RunStartRequest(
            base.copy(startSnapshot = base.startSnapshot!!.copy(currentStageNumber = 6, selectedStageNumber = 3)),
            IntervalSamples.plan(IntervalSamples.USER_A),
        )
    }

    @Test(timeout = 60_000)
    fun `실제 controller는 등록 완료 전에는 성공하지 않고 첫 fix 없이 시작한다`() =
        runBlocking {
            val gate = CompletableDeferred<Unit>()
            registrationGate = gate
            val result = async(Dispatchers.Default) { controller.start(intervalRequest()) }
            registrationRequested.await()
            assertFalse(result.isCompleted)
            assertEquals(com.learnrun.core.domain.tracking.RunSessionState.PREPARING, store.active()!!.state)

            gate.complete(Unit)

            assertTrue(result.await() is DomainResult.Success)
            assertEquals(DomainResult.Success(Unit), controller.finish())
        }

    @Test(timeout = 60_000)
    fun `실제 controller의 위치 등록 실패는 START_FAILED 저장과 세션 정리로 끝난다`() =
        runBlocking {
            registrationError = SecurityException("registration denied")

            val result = controller.start(intervalRequest())

            assertEquals(
                DomainResult.Failure(DomainError.Validation(RunSessionControllerImpl.LOCATION_REGISTRATION_FAILED, "location")),
                result,
            )
            assertNull(store.active())
            val saved = runs.observePage(RunQuery()).first().single()
            assertEquals(com.learnrun.core.domain.model.run.TrackingEndReason.START_FAILED, saved.tracking.trackingEndReason)
            assertEquals(0.0, saved.tracking.distanceMeters, 0.0)
        }

    @Test(timeout = 60_000)
    fun `스테이지 상태 없는 인터벌도 실제 controller로 시작해 받은 목표와 단계와 구간을 저장한다`() =
        runBlocking {
            assertNull(stages.observe().first())
            val input = intervalRequest()
            val result = controller.start(input)
            assertTrue("$result", result is DomainResult.Success)
            val saved = runs.observe(result.getOrNull()!!).first()!!
            assertEquals(input.start.goalSnapshot, saved.goalSnapshot)
            assertEquals(input.start.startSnapshot, saved.start)
            assertEquals(RunKind.INTERVAL, saved.kind)
            assertTrue(requireNotNull(saved.tracking.intervals).isNotEmpty())
            assertNotNull(store.active())
            assertNull(stages.observe().first())
            assertEquals(DomainResult.Success(Unit), controller.finish())
        }

    @Test(timeout = 60_000)
    fun `실제 스레드에서 위치 등록이 늦어져도 제한 시간 안이면 시작한다`() =
        runBlocking {
            registrationDelayMillis = 100L

            val result = controller.start(intervalRequest())

            assertTrue("$result", result is DomainResult.Success)
            assertEquals(DomainResult.Success(Unit), controller.finish())
        }

    @Test(timeout = 60_000)
    fun `잘못된 인터벌 snapshot은 controller에서도 거절하고 run과 세션을 만들지 않는다`() =
        runBlocking {
            val input = intervalRequest()
            val invalid = input.start.startSnapshot!!.copy(weightKg = -1.0)
            assertEquals(
                invalid.validate(),
                controller.start(input.copy(start = input.start.copy(startSnapshot = invalid))),
            )
            assertTrue(runs.observePage(RunQuery()).first().isEmpty())
            assertNull(store.active())
        }

    @Test(timeout = 60_000)
    fun `스테이지 없는 유지와 도전은 controller에서도 STAGE_NOT_READY로 거절한다`() =
        runBlocking {
            for (kind in listOf(RunKind.MAINTENANCE, RunKind.CHALLENGE)) {
                val input = TrackingStarts.maintenance25Min(startedAt = clock.now()).copy(kind = kind)
                assertEquals(
                    DomainResult.Failure(DomainError.Validation("STAGE_NOT_READY")),
                    controller.start(RunStartRequest(input)),
                )
            }
            assertTrue(runs.observePage(RunQuery()).first().isEmpty())
            assertNull(store.active())
        }
}
