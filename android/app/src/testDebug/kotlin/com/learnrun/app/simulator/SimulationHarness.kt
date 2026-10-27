package com.learnrun.app.simulator

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.ProfileViewDto
import com.learnrun.core.data.network.dto.TrackingDto
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.data.network.dto.toDto
import com.learnrun.core.domain.coach.CoachPhraseSources
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.interval.IntervalPolicy
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.VoiceLog
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.TrackingPatch
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.LocationAvailability
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.domain.tracking.LocationUpdates
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunPolicyKey
import com.learnrun.core.domain.tracking.RunSample
import com.learnrun.core.domain.tracking.RunSessionRecord
import com.learnrun.core.domain.tracking.RunSessionStore
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.domain.tracking.StageRunPolicy
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.core.fixtures.fake.InMemoryProfileRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.fatigue.FakeIntervalSegmentsReader
import com.learnrun.core.fixtures.fatigue.FakeMetronomeRequests
import com.learnrun.core.simulator.input.DomainInputs
import com.learnrun.core.simulator.input.InputChannel
import com.learnrun.core.simulator.input.InputEnvelope
import com.learnrun.core.simulator.input.InputGenerator
import com.learnrun.core.simulator.scenario.EventPayload
import com.learnrun.core.simulator.scenario.RunAction
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.time.VirtualTimeline
import com.learnrun.core.simulator.time.VirtualTimeline.Phase
import com.learnrun.feature.fatigue.FatigueContextLoader
import com.learnrun.feature.fatigue.FatigueSession
import com.learnrun.feature.fatigue.FatigueSignalFeed
import com.learnrun.feature.tracking.audio.SpeakOutcome
import com.learnrun.feature.tracking.audio.VoiceGuidanceQueue
import com.learnrun.feature.tracking.audio.VoiceOutput
import com.learnrun.feature.tracking.engine.ActiveRunSessionHolder
import com.learnrun.feature.tracking.engine.RunContext
import com.learnrun.feature.tracking.engine.RunEngine
import com.learnrun.feature.tracking.engine.RunEngineRunner
import com.learnrun.feature.tracking.engine.RunSessions
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.serialization.json.JsonObject
import java.time.Duration

/**
 * 015 엔진 결합 JVM harness(T032). 한 TestCoroutineScheduler 위에 [VirtualTimeline]·[InputGenerator]·실제 [RunEngine]·[RunEngineRunner]의 tick
 * 타이머·실제 [VoiceGuidanceQueue](고정 완료 지연 가짜 출력)를 붙인다.
 *
 * 같은 가상 시각은 저장된 이벤트·명령 → 입력 채널(위치, 걸음, 기압, 워치, 배터리, 날씨) → 엔진 tick/wake → 파생 처리 순서로 처리하고,
 * deadline 하나를 처리할 때마다 dispatcher를 비워 깨운 코루틴이 다음 deadline 전에 끝나게 한다(research 3절).
 * 실제 앱처럼 controller로 001 기록을 만들지 않고 시작 조건으로 엔진을 바로 만든다. 세션 저장은 메모리에 남긴다.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SimulationHarness(
    val scenario: Scenario,
    private val voiceCompletionMs: Long = DEFAULT_VOICE_COMPLETION_MS,
    private val config: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
) {
    private val dispatcher = StandardTestDispatcher()
    val scope = TestScope(dispatcher)
    val timeline = VirtualTimeline(scenario.clock, initialSpeed = scenario.initialSpeed, settle = { scope.runCurrent() })

    val runId: Id = SimulatorStart.deterministicRunId(scenario)
    val context: RunContext =
        when (val record = SimulatorStart.record(scenario, runId, USER_ID)) {
            is DomainResult.Success -> RunContext.of(record.value).copy(weather = SimulatorStart.weather(scenario))
            is DomainResult.Failure -> error("시나리오 시작 조건을 읽지 못했다: ${record.error}")
        }

    val generator = InputGenerator(scenario, watchEnabled = context.mode == RunMode.PHONE_WATCH)
    private val inputs = DomainInputs(scenario.clock)

    val store = MemorySessionStore()
    val holder = ActiveRunSessionHolder()
    private val spoken = mutableListOf<VoiceLog>()
    private val queue =
        VoiceGuidanceQueue(
            phrases = CoachPhraseSources.registry(),
            output = FixedDelayOutput(timeline.waiter, voiceCompletionMs),
            clock = timeline.clock,
            elapsedMs = { timeline.monotonic.elapsedRealtimeNanos() / NANOS_PER_MS },
            scope = scope.backgroundScope,
            sessionActive = { holder.snapshot.value != null },
            voiceEnabled = { true },
            awaitVoiceEnabled = { true },
            ruleVersion = config.version,
            firstKilometer = { holder.snapshot.value?.firstKilometer == true },
            waiter = timeline.waiter,
        )
    private val voice = RecordingGuidance(queue) { timeline.nowMs }

    // 008 피로 판정. 앱처럼 엔진 세션 이벤트·샘플을 구독하고, 신호는 feed로 엔진에 돌려준다. 001 저장은 메모리 저장소다.
    private val ids = SeededIdGenerator(scenario.seed)
    private val runs = InMemoryRunRepository(USER_ID, timeline.clock, ids)
    private val profiles = InMemoryProfileRepository(USER_ID, timeline.clock, ids)
    private val fatigueFeed = FatigueSignalFeed()
    private val fatigue =
        FatigueSession(
            reader = holder,
            segments = FakeIntervalSegmentsReader(),
            voice = voice,
            metronome = FakeMetronomeRequests(),
            runs = runs,
            contexts = FatigueContextLoader(runs, profiles),
            feed = fatigueFeed,
            ids = SeededIdGenerator(scenario.seed),
            scope = scope.backgroundScope,
        )
    val fatigueSignals = mutableListOf<Pair<Long, FatigueSignal>>()

    val engine: RunEngine
    private val runner: RunEngineRunner

    // 관찰 결과. 모두 가상 시각과 함께 남긴다.
    // 생성기가 만든 입력 전부(시나리오 inputDigest 기준)와 엔진에 실제로 넣은 입력. 종료 뒤 입력은 만들기만 하고 넣지 않는다.
    val generatedInputs = mutableListOf<InputEnvelope>()
    val suppliedInputs = mutableListOf<InputEnvelope>()
    val samples = mutableListOf<RunSample>()
    val events = mutableListOf<Pair<Long, RunEvent>>()
    val coaching: List<Pair<Long, GuidanceRequest>> get() = voice.requests
    val voiceLogs: List<VoiceLog> get() = spoken.toList()

    init {
        val policy = policyFor(context)
        val policyInput =
            when (val input = SimulatorStart.policyInput(scenario, context.kind)) {
                is DomainResult.Success -> input.value
                is DomainResult.Failure -> error("시나리오 정책 입력을 읽지 못했다: ${input.error}")
            }
        val policyState = policy.encodeState(policy.initialState(policyInput, context.start))
        engine =
            RunEngine(
                context = context,
                session = RunSessions.fresh(context, timeline.clock, timeline.monotonic, config, policyState),
                restored = null,
                policy = policy,
                policyInput = policyInput,
                config = config,
                clock = timeline.clock,
                monotonic = timeline.monotonic,
                store = store,
                voice = voice,
                drainVoiceLogs = { queue.drainVoiceLogs().also { spoken += it } },
                holder = holder,
                awaitVoiceStarted = { queue.awaitStarted(VOICE_WAIT_MS) },
                phoneCadenceAvailable = true,
            )
        runner =
            RunEngineRunner(
                engine = engine,
                locations = NoLocations,
                fatigueSignals = fatigueFeed.events,
                monotonic = timeline.monotonic,
                dispatcher = dispatcher,
                waiter = timeline.waiter,
            )
        holder.samples.onEach { samples += it }.launchIn(scope.backgroundScope)
        holder.events.onEach { events += timeline.nowMs to it }.launchIn(scope.backgroundScope)
        fatigueFeed.events.onEach { fatigueSignals += timeline.nowMs to it }.launchIn(scope.backgroundScope)
    }

    /** 종료 명령까지 재생한다. 끝나지 않으면 [limitMs]에서 멈춘다. */
    fun run(limitMs: Long = scenario.endAtMs + FINISH_GRACE_MS): SimulationHarness {
        start()
        advanceUntil(limitMs)
        return this
    }

    /** [limitMs]까지의 deadline을 차례로 처리한다. 끝났거나 일시정지했으면 멈춘다. */
    fun advanceUntil(limitMs: Long) {
        while (!engine.finished && !timeline.paused) {
            val next = timeline.nextDeadlineMs() ?: break
            if (next > limitMs) break
            timeline.advanceTo(next)
        }
        scope.runCurrent()
    }

    /** 엔진을 시작하고 입력·명령 일정을 잡는다. [run] 대신 직접 진행할 때 쓴다. */
    fun start() {
        scope.launch { seedRepositories() }
        scope.runCurrent()
        fatigue.install()
        queue.start()
        // 앱 controller는 위치 등록을 확인한 뒤 begin한다. harness의 가상 위치는 등록을 기다릴 필요가 없어 먼저 begin하고 runner를 띄운다.
        // 그래야 runner가 PREPARING 대기(실제 시간 delay)에 들어가지 않는다.
        scope.launch { engine.begin() }
        scope.runCurrent()
        runner.launch(scope.backgroundScope)
        scope.runCurrent()
        // 저장된 달리기 명령은 생성기보다 먼저 같은 시각 이벤트 단계에 넣어 둔다.
        scenario.events.forEach { event ->
            val command = event.payload as? EventPayload.RunCommand ?: return@forEach
            timeline.schedule(event.atMs, Phase.EVENT) { scope.launch { command(command.action) } }
        }
        scheduleInputTick(0)
    }

    // 008이 읽는 진행 중 run과 프로필(경력·출생 연도). 프로필은 initialData.profile(001 ProfileView)을 001 decoder로 읽는다.
    private suspend fun seedRepositories() {
        val record = (SimulatorStart.record(scenario, runId, USER_ID) as DomainResult.Success).value
        check(runs.restore(record) is DomainResult.Success) { "진행 중 run을 저장하지 못했다" }
        val json = scenario.initialData["profile"] as? JsonObject ?: return
        val view = NetworkJson.json.decodeFromJsonElement(ProfileViewDto.serializer(), json)
        val profile = (view.toDomain(accountHint = null, currentYear = scenario.clock.startedAt.year) as DomainResult.Success).value.profile
        profiles.patch(ProfilePatch(experience = Patch.Set(profile.experience), birthYear = Patch.Set(profile.birthYear)))
    }

    private fun scheduleInputTick(atMs: Long) {
        timeline.schedule(atMs, Phase.EVENT) {
            val tick = generator.step() ?: return@schedule
            generatedInputs += tick.envelopes
            timeline.schedule(atMs, Phase.INPUT) { supply(tick.envelopes) }
            generator.nextTickMs()?.let(::scheduleInputTick)
        }
    }

    private suspend fun command(action: RunAction) {
        if (engine.finished) return
        when (action) {
            RunAction.PAUSE -> engine.pause(PauseKind.MANUAL)
            RunAction.RESUME -> engine.resume()
            RunAction.FINISH -> engine.finish(FinishReason.USER)
        }
    }

    // 생성기가 위치, 걸음, 기압, 워치, 배터리, 날씨 순서로 만든 입력을 그대로 넣는다. null 값(누락)은 엔진에 보내지 않는다.
    private fun supply(envelopes: List<InputEnvelope>) {
        if (engine.finished) return
        envelopes.forEach { envelope ->
            suppliedInputs += envelope
            when (envelope.channel) {
                InputChannel.LOCATION -> inputs.location(envelope)?.let(engine::onLocation)
                InputChannel.STEPS -> inputs.steps(envelope)?.let(engine::onSteps)
                InputChannel.PRESSURE -> inputs.pressure(envelope)?.let(engine::onPressure)
                InputChannel.WATCH -> inputs.watch(envelope)?.let(engine::onWatch)
                InputChannel.PHONE_BATTERY -> inputs.battery(envelope)?.let { scope.launch { engine.onBatteryLevel(it) } }
                InputChannel.WATCH_BATTERY -> Unit
                InputChannel.WIND -> inputs.weather(envelope)?.let(engine::onWeather)
            }
        }
    }

    /** 비교용 결과. 실제 실행 시각은 없고 가상 경과 ms만 쓴다. */
    fun result(): SimulationResult =
        SimulationResult(
            inputDigest = InputGenerator.digest(generatedInputs),
            samples = samples.toList(),
            events = events.toList(),
            fatigue = fatigueSignals.map { (at, signal) -> FatigueEvent(at, signal.kind.name, signal.causes, signal.endedAt != null) },
            coaching =
                coaching.map { (at, request) ->
                    CoachingDecision(at, request.phraseKey, request.source.name, request.args.toSortedMap())
                },
            voiceLogs = voiceLogs.map { SpokenLog(Duration.between(context.startedAt, it.at).toMillis(), it.phraseKey, it.text) },
            finished =
                store.finished.lastOrNull()?.let {
                    NetworkJson.json.encodeToString(TrackingDto.serializer(), it.toDto())
                },
        )

    private fun policyFor(context: RunContext) =
        when (context.policy) {
            RunPolicyKey.STAGE -> StageRunPolicy
            RunPolicyKey.INTERVAL -> IntervalPolicy
            RunPolicyKey.ASSESSMENT -> error("측정 정책(003)은 기본 시나리오에 없다")
        }

    /** 세션 행과 중간 저장·종료 확정을 메모리에 남긴다. */
    class MemorySessionStore : RunSessionStore {
        val checkpoints = mutableListOf<RunSessionRecord>()
        val finished = mutableListOf<Tracking>()
        private val active = MutableStateFlow<RunSessionRecord?>(null)

        override suspend fun active(): RunSessionRecord? = active.value

        override fun observeActive(): Flow<RunSessionRecord?> = active

        override suspend fun checkpoint(
            session: RunSessionRecord,
            patch: TrackingPatch?,
        ): DomainResult<Unit> {
            checkpoints += session
            active.value = session
            return DomainResult.Success(Unit)
        }

        override suspend fun finish(
            session: RunSessionRecord,
            result: TrackingResult,
            holdUpload: Boolean,
        ): DomainResult<Unit> {
            val valid = result.tracking.validate()
            if (valid is DomainResult.Failure) return valid
            finished += result.tracking
            active.value = null
            return DomainResult.Success(Unit)
        }
    }

    /** 실제 큐에 넘기며 코칭 요청을 가상 시각과 함께 남긴다. 실제 발화 로그와는 따로다. */
    private class RecordingGuidance(
        private val delegate: VoiceGuidanceQueue,
        private val nowMs: () -> Long,
    ) : VoiceGuidance {
        val requests = mutableListOf<Pair<Long, GuidanceRequest>>()

        override fun request(req: GuidanceRequest): GuidanceTicket {
            requests += nowMs() to req
            return delegate.request(req)
        }

        override val results: SharedFlow<GuidanceResult> get() = delegate.results
    }

    /** 실제 TTS 대신 정해진 가상 시간 뒤에 끝나는 출력. 실제 음성 지연은 비교하지 않는다. */
    private class FixedDelayOutput(
        private val waiter: RunWaiter,
        private val completionMs: Long,
    ) : VoiceOutput {
        override suspend fun speak(
            text: String,
            onStarted: () -> Unit,
        ): SpeakOutcome {
            onStarted()
            waiter.delay(completionMs)
            return SpeakOutcome.DONE
        }

        override fun stop() = Unit
    }

    private object NoLocations : LocationUpdates {
        override fun fixes(onRegistered: () -> Unit): Flow<LocationFix> = emptyFlow()

        override fun availability(): Flow<LocationAvailability> = emptyFlow()
    }

    companion object {
        val USER_ID = Id(java.util.UUID.fromString("00000000-0015-4000-8000-000000000001"))
        const val DEFAULT_VOICE_COMPLETION_MS = 1_500L
        const val FINISH_GRACE_MS = 120_000L
        private const val VOICE_WAIT_MS = 3_000L
        private const val NANOS_PER_MS = 1_000_000L
    }
}

data class CoachingDecision(
    val atMs: Long,
    val phraseKey: String,
    val source: String,
    val args: Map<String, String>,
)

data class SpokenLog(
    val atMs: Long,
    val phraseKey: String,
    val text: String,
)

/** 008이 연 신호와 닫은 신호. 열고 닫을 때마다 한 줄이다. */
data class FatigueEvent(
    val atMs: Long,
    val kind: String,
    val causes: List<String>,
    val closed: Boolean,
)

data class SimulationResult(
    val inputDigest: String,
    val fatigue: List<FatigueEvent>,
    val samples: List<RunSample>,
    val events: List<Pair<Long, RunEvent>>,
    val coaching: List<CoachingDecision>,
    val voiceLogs: List<SpokenLog>,
    /** 001 TrackingDto JSON. 종료 확정이 없으면 null이다. */
    val finished: String?,
)
