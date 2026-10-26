package com.learnrun.app.fatigue

import com.learnrun.core.domain.coach.CoachPhraseSources
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.FatiguePhrases
import com.learnrun.core.domain.interval.IntervalPolicy
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.NoPolicyInput
import com.learnrun.core.domain.tracking.PolicyDecision
import com.learnrun.core.domain.tracking.PolicyInput
import com.learnrun.core.domain.tracking.PolicyState
import com.learnrun.core.domain.tracking.RunPolicy
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunSessionStore
import com.learnrun.core.domain.tracking.StageRunPolicy
import com.learnrun.core.domain.tracking.StepReading
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import com.learnrun.core.fixtures.interval.IntervalSamples
import com.learnrun.core.fixtures.tracking.ReplayClock
import com.learnrun.core.fixtures.tracking.TrackingStarts
import com.learnrun.feature.fatigue.FatigueContextLoader
import com.learnrun.feature.fatigue.FatigueSession
import com.learnrun.feature.fatigue.FatigueSignalFeed
import com.learnrun.feature.interval.run.IntervalSegmentsTracker
import com.learnrun.feature.tracking.audio.MetronomeController
import com.learnrun.feature.tracking.audio.MetronomeSound
import com.learnrun.feature.tracking.audio.SpeakOutcome
import com.learnrun.feature.tracking.audio.VoiceGuidanceQueue
import com.learnrun.feature.tracking.audio.VoiceOutput
import com.learnrun.feature.tracking.engine.ActiveRunSessionHolder
import com.learnrun.feature.tracking.engine.RunContext
import com.learnrun.feature.tracking.engine.RunEngine
import com.learnrun.feature.tracking.engine.RunEngineRunner
import com.learnrun.feature.tracking.engine.RunSessions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.jupiter.api.Assertions.assertEquals

/** 실제 006 엔진·runner·읽기 창구·큐·메트로놈과 007 구간 읽기·008 세션을 연결한다.
 * OS 센서·소리 출력과 저장소만 fixture다. feature 사이 의존을 추가하지 않도록 app에 둔다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class FatigueIntegrationHarness(
    val test: TestScope,
    val interval: Boolean = false,
    val mode: RunMode = RunMode.PHONE,
) {
    val dispatcher = StandardTestDispatcher(test.testScheduler)
    val scope = CoroutineScope(dispatcher)
    val clock = ReplayClock()
    val holder = ActiveRunSessionHolder()
    val runs = InMemoryRunRepository(FatigueScenarios.OWNER, clock, SeededIdGenerator(8008))
    val profiles = InMemoryProfileRepository(FatigueScenarios.OWNER, clock, SeededIdGenerator(8008))
    val feed = FatigueSignalFeed()
    val segments = IntervalSegmentsTracker(holder, scope)
    var signalsBeforeFinish: List<FatigueSignal> = emptyList()
    val external = mutableListOf<FatigueSignal>()
    val emitted = mutableListOf<FatigueSignal>()
    val spoken = mutableListOf<String>()
    val requests = mutableListOf<GuidanceRequest>()
    val samples = mutableListOf<com.learnrun.core.domain.tracking.RunSample>()
    val metronomeStarts = mutableListOf<Int>()
    val queue =
        VoiceGuidanceQueue(
            phrases = CoachPhraseSources.registry(),
            output =
                object : VoiceOutput {
                    override suspend fun speak(
                        text: String,
                        onStarted: () -> Unit,
                    ): SpeakOutcome {
                        onStarted()
                        spoken += text
                        kotlinx.coroutines.delay(100)
                        return SpeakOutcome.DONE
                    }

                    override fun stop() = Unit
                },
            clock = clock,
            elapsedMs = { test.testScheduler.currentTime },
            scope = scope,
            sessionActive = { holder.snapshot.value != null },
            voiceEnabled = { true },
            awaitVoiceEnabled = { true },
            ruleVersion = TrackingRuleConfig.DEFAULT.version,
            firstKilometer = { holder.snapshot.value?.firstKilometer != false },
        )
    val voice =
        object : com.learnrun.core.domain.tracking.VoiceGuidance by queue {
            override fun request(req: GuidanceRequest): GuidanceTicket {
                requests += req
                return queue.request(req)
            }
        }
    val metronome =
        MetronomeController(
            object : MetronomeSound {
                override fun start(spm: Int): Boolean {
                    metronomeStarts += spm
                    return true
                }

                override fun stop() = Unit

                override fun setGain(gain: Float) = Unit
            },
            queue.speaking,
            scope,
            audioDispatcher = dispatcher,
        )
    val fatigue =
        FatigueSession(
            holder,
            segments,
            voice,
            metronome,
            runs,
            FatigueContextLoader(runs, profiles),
            feed,
            SeededIdGenerator(808),
            scope,
        )
    val fixes = MutableSharedFlow<LocationFix>()
    val steps = MutableSharedFlow<StepReading>()
    val watch = MutableSharedFlow<WatchLiveSample>()
    val plan = IntervalSamples.plan(IntervalSamples.USER_A)
    val request =
        TrackingStarts.stage(
            Goal(Axis.DURATION, durationMs = 7_200_000),
            if (interval) RunKind.INTERVAL else RunKind.MAINTENANCE,
            clock.now(),
            TrackingStarts.RUN_ID,
            false,
            TrackingStarts.TARGET_PACE,
            mode,
            emptyList(),
        )
    val context =
        RunContext(
            request.runId!!,
            request.kind,
            request.mode,
            request.goalSnapshot!!,
            request.startSnapshot!!,
            clock.now(),
            emptyList(),
        )
    val policy: RunPolicy =
        object : RunPolicy by (if (interval) IntervalPolicy else StageRunPolicy) {
            private val inner = if (interval) IntervalPolicy else StageRunPolicy

            override fun onExternalSignal(
                state: PolicyState,
                signal: FatigueSignal,
            ): PolicyDecision {
                external += signal
                return inner.onExternalSignal(state, signal)
            }
        }
    val engine =
        RunEngine(
            context,
            RunSessions.fresh(context, clock, clock, TrackingRuleConfig.DEFAULT),
            null,
            policy,
            if (interval) plan else NoPolicyInput,
            TrackingRuleConfig.DEFAULT,
            clock,
            clock,
            RepositorySessionStore(runs),
            voice,
            queue::drainVoiceLogs,
            holder,
            phoneCadenceAvailable = true,
        )
    val runner =
        RunEngineRunner(
            engine,
            object : LocationUpdates {
                override fun fixes(onRegistered: () -> Unit) =
                    flow {
                        onRegistered()
                        fixes.collect { emit(it) }
                    }

                override fun availability() = flowOf(LocationAvailability.AVAILABLE)
            },
            feed.events,
            clock,
            dispatcher,
            steps = steps,
            watch = watch,
        )
    private var distance = 0.0
    private var totalSteps = 0.0
    var second = 0L

    suspend fun start() {
        assertEquals(DomainResult.Success(context.runId), runs.start(request))
        holder.samples.onEach { samples += it }.launchIn(scope)
        feed.events.onEach { emitted += it }.launchIn(scope)
        fatigue.install()
        queue.start()
        test.runCurrent()
        engine.begin()
        runner.launch(scope)
        test.runCurrent()
    }

    suspend fun seconds(
        count: Int,
        pace: Double = 420.0,
        cadence: Double = 172.0,
        heartRate: Int? = null,
    ) {
        repeat(count) {
            second++
            clock.advanceTo(second * 1_000_000_000)
            distance += 1000.0 / pace
            totalSteps += cadence / 60.0
            steps.emit(StepReading(clock.elapsedRealtimeNanos(), totalSteps))
            heartRate?.let { watch.emit(WatchLiveSample(clock.elapsedRealtimeNanos(), cadence, it)) }
            fixes.emit(LocationFix(clock.elapsedRealtimeNanos(), 37.0 + distance / 111_195.0, 127.0, 30.0, 3.0, 1000.0 / pace))
            test.advanceTimeBy(1000)
            test.runCurrent()
        }
    }

    suspend fun finish(): RunRecord {
        signalsBeforeFinish =
            runs
                .observe(context.runId)
                .first()!!
                .tracking.fatigueSignals
        assertEquals(DomainResult.Success(Unit), engine.finish(FinishReason.USER))
        test.runCurrent()
        return runs.observe(context.runId).first()!!
    }

    fun close() {
        runner.cancel()
        scope.cancel()
    }

    private class RepositorySessionStore(
        val runs: RunRepository,
    ) : RunSessionStore {
        private val active = MutableStateFlow<RunSessionRecord?>(null)

        override suspend fun active() = active.value

        override fun observeActive() = active

        override suspend fun checkpoint(
            session: RunSessionRecord,
            patch: TrackingPatch?,
        ): DomainResult<Unit> {
            patch?.let {
                val saved = runs.appendTracking(session.runId, it)
                if (saved is DomainResult.Failure) return saved
            }
            active.value = session
            return DomainResult.Success(Unit)
        }

        override suspend fun finish(
            session: RunSessionRecord,
            result: TrackingResult,
            holdUpload: Boolean,
        ): DomainResult<Unit> {
            val saved = runs.finish(session.runId, result, holdUpload = holdUpload)
            if (saved is DomainResult.Success) active.value = null
            return saved
        }
    }
}
