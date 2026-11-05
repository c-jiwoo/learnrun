package com.learnrun.app.simulator

import com.learnrun.app.simulator.SimulatorSession.State
import com.learnrun.app.simulator.server.ObservationEvent
import com.learnrun.app.simulator.server.ObservationPublisher
import com.learnrun.app.simulator.storage.ExecutionLogStore
import com.learnrun.app.simulator.storage.InitialDataSeeder
import com.learnrun.app.simulator.storage.SimulatorStorage
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.RecoveryPrompt
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSample
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.simulator.inputs.SwitchableTrackingInputs
import com.learnrun.core.simulator.scenario.CanonicalJson
import com.learnrun.core.simulator.scenario.Recovery
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import java.util.UUID

/**
 * T041·T042·T043: 세션 상태 전이, 실행 준비 때 저장 공간·초기 데이터·가상 입력 잠금, 시작 조건 불일치 거절, 끝나면 입력·저장 공간 정리, 실행 로그 보관.
 * 앱 controller는 시작·종료만 흉내 내고, 저장 공간·초기 데이터·004 시작 준비는 실제 Room 구현을 쓴다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class SimulatorSessionTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val account = Id(UUID.fromString("00000000-0041-4000-8000-000000000001"))
    private lateinit var databases: UserDatabaseProvider
    private lateinit var storage: SimulatorStorage
    private lateinit var logRoot: File
    private val controller = FakeController()
    private var elapsed = 0L

    private class FakeController : RunSessionController {
        val reader = FakeReader()
        val starts = mutableListOf<RunStartRequest>()
        var installedAtStart: Boolean? = null
        var clockAtStart: Instant? = null

        // 정하면 시작 요청을 기록만 하고 이 실패를 돌려준다.
        var startFailure: DomainResult.Failure? = null
        var finishes = 0

        override suspend fun start(request: RunStartRequest): DomainResult<RunId> {
            starts += request
            startFailure?.let { return it }
            installedAtStart = SwitchableTrackingInputs.current() != null
            clockAtStart = SwitchableTrackingInputs.current()?.clock?.now()
            reader.events.emit(RunEvent.Started(request.start.runId!!))
            return DomainResult.Success(request.start.runId!!)
        }

        override suspend fun pause() = DomainResult.Success(Unit)

        override suspend fun resume() = DomainResult.Success(Unit)

        override suspend fun finish(reason: FinishReason): DomainResult<Unit> {
            finishes++
            reader.events.emit(RunEvent.Finished(starts.lastOrNull()?.start?.runId ?: RECOVERED_RUN))
            return DomainResult.Success(Unit)
        }

        override suspend fun setMetronome(enabled: Boolean) = DomainResult.Success(Unit)

        // 006 복구 판단 흉내. checkRecovery가 prompt를 내고, 고르면 지운다.
        val prompt = MutableStateFlow<RecoveryPrompt?>(null)
        val decisions = mutableListOf<RecoveryDecision>()

        override suspend fun recover(decision: RecoveryDecision): DomainResult<Unit> {
            decisions += decision
            prompt.value = null
            return DomainResult.Success(Unit)
        }

        override fun observeRecovery(): Flow<RecoveryPrompt?> = prompt
    }

    private class FakeReader : RunSessionReader {
        override val snapshot = MutableStateFlow<RunSessionSnapshot?>(null)
        override val events = MutableSharedFlow<RunEvent>(extraBufferCapacity = 64)
        override val samples: SharedFlow<RunSample> = MutableSharedFlow()
    }

    private object NoVoice : VoiceGuidance {
        override fun request(req: GuidanceRequest) = GuidanceTicket(0)

        override val results: SharedFlow<GuidanceResult> = MutableSharedFlow()
    }

    private fun load(name: String): Scenario = (ScenarioResources.load(name) as ScenarioParseResult.Valid).scenario

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun session(
        scenario: Scenario,
        recovery: SimulatorRecovery? = null,
        checkpointAtMs: Long? = null,
        dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
        consumed: MutableList<RunId> = mutableListOf(),
    ): SimulatorSession {
        val clock = FixedClock(scenario.clock.startedAt.toInstant(), scenario.clock.zoneId)
        val ids = SeededIdGenerator(41)
        val outbox = OutboxWriter(ids)
        lateinit var provider: UserDatabaseProvider
        storage = SimulatorStorage(context) { provider }
        provider = UserDatabaseProvider(context, storage).also { databases = it }
        runBlocking { provider.open(account) }
        val stages = StageRepositoryImpl(provider, outbox, clock, StageRuleEngineImpl(), ids)
        val seeder = InitialDataSeeder(provider, outbox, ProfileRepositoryImpl(provider, outbox, clock, ids), stages)
        return SimulatorSession(
            storage,
            seeder,
            provider,
            stages,
            controller,
            controller.reader,
            NoVoice,
            ExecutionLogStore(logRoot),
            { elapsed },
            recovery,
            checkRecovery = {
                checkpointAtMs?.let {
                    controller.prompt.value =
                        RecoveryPrompt(
                            RECOVERED_RUN,
                            RunKind.MAINTENANCE,
                            1_000,
                            it,
                            1_500.0,
                            scenario.clock.startedAt
                                .toInstant()
                                .plusMillis(it),
                        )
                }
            },
            dispatcher = dispatcher,
            // 가짜 controller는 엔진이 없어 가상 대기를 걸지 않는다.
            engineWaiterMs = 0,
            suppressFinished = { consumed += it },
        )
    }

    @Before
    fun setUp() {
        logRoot = File(context.filesDir, "sim-test-${UUID.randomUUID()}")
        SwitchableTrackingInputs.clear()
    }

    @After
    fun tearDown() =
        runBlocking {
            SwitchableTrackingInputs.clear()
            if (::databases.isInitialized) databases.lock()
            logRoot.deleteRecursively()
            context.databaseList().filter { it.contains(account.toString()) }.forEach { context.deleteDatabase(it) }
        }

    private fun awaitState(
        session: SimulatorSession,
        state: State,
    ) {
        val deadline = System.currentTimeMillis() + 5_000
        while (session.status.value.state != state && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(session.status.value.message, state, session.status.value.state)
    }

    // 준비하면 테스트 공간에서 가상 입력을 잠근 채 앱 run을 시작하고, 중단하면 입력·저장 공간을 정리한다.
    // (Robolectric 임시 경로에 테스트 이름이 들어가 Windows 경로 길이를 넘지 않게 이름을 짧게 둔다.)
    @Test
    fun `준비부터 중단·정리까지`() {
        val scenario = load("normal-run")
        val session = session(scenario)
        assertEquals(State.DISABLED, session.status.value.state)
        session.enable()
        assertEquals(State.READY, session.status.value.state)

        runBlocking { session.start(scenario, speed = 60) }

        assertEquals(session.status.value.message, State.PLAYING, session.status.value.state)
        assertEquals(true, controller.installedAtStart)
        assertTrue(storage.transmissionBlocked())
        assertNotNull(session.stream.value)
        // 앱 run 시작 시각은 시나리오 시작 시각이다.
        assertEquals(scenario.clock.startedAt.toInstant(), controller.clockAtStart)

        // 실제 1초가 지나면 배속 60으로 가상 60초가 진행한다.
        elapsed += 1_000
        val deadline = System.currentTimeMillis() + 5_000
        while (session.status.value.virtualAtMs < 60_000 && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(60_000L, session.status.value.virtualAtMs)

        session.pause()
        assertEquals(State.PAUSED, session.status.value.state)
        elapsed += 10_000
        Thread.sleep(200)
        assertEquals(60_000L, session.status.value.virtualAtMs)
        session.resume()
        assertEquals(State.PLAYING, session.status.value.state)

        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
        assertNull(SwitchableTrackingInputs.current())
        assertTrue(!storage.transmissionBlocked())
        // 실행 로그는 남는다.
        val id = session.status.value.simulationId!!
        val lines = ExecutionLogStore(logRoot).lines(id)
        assertTrue(lines.any { it.contains("\"type\":\"input.batch\"") })
        val finished = lines.indexOfLast { it.contains("\"type\":\"execution.finished\"") }
        assertTrue(lines[finished].contains("STOPPED"))
        // 판정은 종료 뒤 한 번, 로그를 닫기 전에 남는다(T089).
        assertTrue(lines.last().contains("\"type\":\"execution.judged\"") && finished == lines.lastIndex - 1)
    }

    // 시작 조건이 다르면 앱 run과 입력을 시작하지 않고 FAILED다.
    @Test
    fun `시작 조건 불일치는 실패`() {
        val original = load("normal-run")
        val stage = original.initialData.getValue("stage").jsonObject
        val foundation = stage.getValue("foundation").jsonObject
        val state = foundation.getValue("stage").jsonObject
        val changed =
            original.initialData.put(
                "stage",
                stage.put("foundation", foundation.put("stage", state.put("currentStageNumber", JsonPrimitive(4)))),
            )
        val scenario =
            original.copy(
                initialData = changed,
                baseline = original.baseline.copy(initialDataHash = CanonicalJson.sha256(changed)),
            )
        val session = session(scenario)
        session.enable()

        runBlocking { session.start(scenario, speed = 1) }

        assertEquals(State.FAILED, session.status.value.state)
        assertTrue(
            session.status.value.message!!
                .contains("currentStageNumber"),
        )
        assertTrue(controller.starts.isEmpty())
        assertNull(SwitchableTrackingInputs.current())
        assertTrue(!storage.transmissionBlocked())
    }

    // S15P31E104-440: 테스트 공간 실행은 온보딩 완료로 시작하고, 끝나면 본 앱이 그 run의 결과 화면으로 가지 않게 종료 알림을 지운다.
    @Test
    fun `테스트 공간 온보딩·결과 화면`() {
        val scenario = load("normal-run")
        val consumed = mutableListOf<RunId>()
        val session = session(scenario, consumed = consumed)
        session.enable()
        runBlocking { session.start(scenario, speed = 60) }
        awaitState(session, State.PLAYING)
        // 테스트 공간의 계정 DB에 온보딩 완료가 들어 있다.
        val row = runBlocking { databases.require().onboardingProgressDao().get(databases.currentUserId().toString()) }
        assertTrue("namespace=${storage.currentNamespace} row=$row", row?.completedAt != null)

        elapsed += scenario.endAtMs / 60 + 1_000
        awaitState(session, State.COMPLETED)

        assertEquals(
            listOfNotNull(
                controller.starts
                    .lastOrNull()
                    ?.start
                    ?.runId,
            ),
            consumed,
        )
    }

    // 저장된 종료 명령으로 run이 끝나면 COMPLETED이고, 새 실행을 시작해도 이전 로그는 남는다.
    @Test
    fun `완료 뒤 다시 시작`() {
        val scenario = load("normal-run")
        val session = session(scenario)
        session.enable()
        runBlocking { session.start(scenario, speed = 60) }

        // 저장된 종료 명령이 controller.finish를 부르면 Finished로 끝난다.
        elapsed += scenario.endAtMs / 60 + 1_000
        awaitState(session, State.COMPLETED)
        assertNull(SwitchableTrackingInputs.current())

        val first = session.status.value.simulationId
        runBlocking { session.start(scenario, speed = 60) }
        assertEquals(State.PLAYING, session.status.value.state)
        assertTrue(first != session.status.value.simulationId)
        // 이전 실행 로그는 그대로 보관한다.
        assertTrue(first in ExecutionLogStore(logRoot).archived())
        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `구독 작업이 대기 중이어도 재시작 직후 종료 이벤트를 받는다`() {
        val scheduler = TestCoroutineScheduler()
        val session = session(load("normal-run"), dispatcher = StandardTestDispatcher(scheduler))
        session.enable()

        repeat(2) {
            runBlocking { session.start(load("normal-run"), speed = 60) }
            // 세션 작업을 아직 실행하지 않아도 controller에 명령하기 전에 구독은 준비돼야 한다.
            assertEquals(1, controller.reader.events.subscriptionCount.value)
            runBlocking { session.stop() }
            scheduler.runCurrent()
            assertEquals(State.STOPPED, session.status.value.state)
            assertNull(SwitchableTrackingInputs.current())
            assertTrue(!storage.transmissionBlocked())
            assertEquals(0, controller.reader.events.subscriptionCount.value)
        }
    }

    // T062·T063: 웹 정지 중 입력은 재개 때 시간이 가기 전에 적용하고, 내보내면 그 시각으로 새 revision에 들어간다.
    @Test
    fun `웹 조작과 내보내기`() {
        val scenario = load("normal-run")
        val source = Json.parseToJsonElement(ScenarioResources.text("normal-run")).jsonObject
        val session = session(scenario)
        session.enable()
        runBlocking { session.start(scenario, speed = 60, source = source) }
        elapsed += 1_000
        val deadline = System.currentTimeMillis() + 5_000
        while (session.status.value.virtualAtMs < 60_000 && System.currentTimeMillis() < deadline) Thread.sleep(20)
        val id = session.status.value.simulationId!!
        val commands = session.commands!!

        fun send(
            type: String,
            requestId: String,
            payload: String = "{}",
        ) = commands.handle(
            Json
                .parseToJsonElement(
                    """{"protocolVersion":"1.1.0","type":"$type","simulationId":"$id","requestId":"$requestId","payload":$payload}""",
                ).jsonObject,
        )

        assertEquals("APPLIED", send("playback.pause", "p").getValue("status").jsonPrimitive.content)
        assertEquals(State.PAUSED, session.status.value.state)
        assertEquals(
            "QUEUED",
            send("runner.override", "q", """{"field":"pace","value":300,"fault":false}""").getValue("status").jsonPrimitive.content,
        )
        elapsed += 10_000
        Thread.sleep(200)
        assertEquals(60_000L, session.status.value.virtualAtMs)

        send("playback.resume", "r")

        assertEquals(State.PLAYING, session.status.value.state)
        val applied =
            session.stream.value!!
                .payloads("command.result")
                .map { it.jsonObject }
                .single {
                    it
                        .getValue(
                            "requestId",
                        ).jsonPrimitive.content == "q" && it.getValue("status").jsonPrimitive.content == "APPLIED"
                }
        assertEquals(61_000L, applied.getValue("appliedAtMs").jsonPrimitive.long)

        val exported = runBlocking { session.export(id) }!!
        val revision = exported.getValue("scenario").jsonObject
        assertEquals(2, revision.getValue("revision").jsonPrimitive.int)
        val event =
            (revision.getValue("events") as JsonArray).map { it.jsonObject }.single {
                it.getValue("kind").jsonPrimitive.content ==
                    "RUNNER_OVERRIDE"
            }
        assertEquals(61_000L, event.getValue("atMs").jsonPrimitive.long)
        assertNull(runBlocking { session.export("other") })

        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
        // 끝난 뒤 입력 명령은 EXECUTION_ENDED다. 내보내기는 계속 된다.
        val late = send("runner.override", "late", """{"field":"pace","value":null,"fault":false}""")
        assertTrue(late.toString().contains("EXECUTION_ENDED"))
        assertNotNull(runBlocking { session.export(id) })
    }

    // T064: 끊긴 실행의 저장 공간을 다시 열고 재개 시각에 시간원을 둔 채 006 선택을 기다린다. 이어 가면 그 시각부터 공급한다.
    @Test
    fun `복구 이어 가기`() {
        val scenario = load("normal-run").copy(recovery = Recovery(600_000))
        val recovery = SimulatorRecovery(File(logRoot, "recovery"))
        recovery.mark(SimulatorRecovery.Marker("sim-crashed", scenario.scenarioId))
        val session = session(scenario, recovery, checkpointAtMs = 599_000)
        session.enable()

        runBlocking { session.recover(scenario, speed = 60) }

        assertEquals(session.status.value.message, State.RECOVERY_WAIT, session.status.value.state)
        assertEquals("sim-crashed", storage.currentNamespace)
        assertTrue(session.status.value.simulationId != "sim-crashed")
        assertEquals(
            scenario.clock.startedAt
                .toInstant()
                .plusMillis(600_000),
            SwitchableTrackingInputs.current()!!.clock.now(),
        )
        // 고르기 전에는 시간도 입력도 가지 않는다.
        elapsed += 1_000
        Thread.sleep(200)
        assertEquals(600_000L, session.status.value.virtualAtMs)
        assertTrue(controller.starts.isEmpty())

        runBlocking { session.decideRecovery(RecoveryDecision.RESUME) }

        assertEquals(listOf(RecoveryDecision.RESUME), controller.decisions)
        assertEquals(State.PLAYING, session.status.value.state)
        elapsed += 1_000
        val deadline = System.currentTimeMillis() + 5_000
        while (session.status.value.virtualAtMs < 660_000 && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(660_000L, session.status.value.virtualAtMs)
        val lines = ExecutionLogStore(logRoot).lines(session.status.value.simulationId!!)
        assertTrue(lines.first { it.contains("\"type\":\"input.batch\"") }.contains("\"virtualAtMs\":600000"))

        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
        assertNull(recovery.pending())
    }

    // 재개 시각이 checkpoint보다 앞서면 거절하고, 끝내기를 고르면 입력을 공급하지 않는다.
    @Test
    fun `복구 거절과 끝내기`() {
        val scenario = load("normal-run").copy(recovery = Recovery(600_000))
        val recovery = SimulatorRecovery(File(logRoot, "recovery"))
        recovery.mark(SimulatorRecovery.Marker("sim-crashed", scenario.scenarioId))
        val early = session(scenario, recovery, checkpointAtMs = 601_000)
        early.enable()
        runBlocking { early.recover(scenario, speed = 60) }
        assertEquals(State.FAILED, early.status.value.state)
        assertTrue(
            early.status.value.message!!
                .contains("checkpoint"),
        )
        assertNull(SwitchableTrackingInputs.current())
        assertNotNull(recovery.pending())

        controller.prompt.value = null
        val session = session(scenario, recovery, checkpointAtMs = 599_000)
        session.enable()
        runBlocking { session.recover(scenario, speed = 60) }
        runBlocking { session.decideRecovery(RecoveryDecision.FINISH) }

        assertEquals(State.STOPPED, session.status.value.state)
        assertNull(SwitchableTrackingInputs.current())
        assertTrue(ExecutionLogStore(logRoot).lines(session.status.value.simulationId!!).none { it.contains("\"type\":\"input.batch\"") })
        assertNull(recovery.pending())
    }

    // T083: 웹에서 시작한 실행은 테스트 저장 공간을 쓰고 snapshot에 origin=WEB이 남는다.
    @Test
    fun `웹 시작 실행은 origin이 WEB이다`() {
        val scenario = load("normal-run")
        val session = session(scenario)
        session.enable()

        runBlocking { session.start(scenario, speed = 60, origin = ObservationPublisher.ORIGIN_WEB) }

        assertEquals(session.status.value.message, State.PLAYING, session.status.value.state)
        assertTrue(storage.transmissionBlocked())
        val (snapshot, _) = session.stream.value!!.snapshot()
        assertEquals("WEB", snapshot.getValue("origin").jsonPrimitive.content)
        assertEquals("TEST", snapshot.getValue("storageMode").jsonPrimitive.content)
        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
    }

    // 본 앱 달리기가 진행 중이면 그 달리기의 DB를 닫지 않도록 저장 공간을 바꾸기 전에 멈춘다. 끝내면 다시 시작할 수 있다.
    @Test
    fun `본 앱 달리기 중에는 시작하지 않는다`() {
        val scenario = load("normal-run")
        val session = session(scenario)
        session.enable()
        controller.reader.snapshot.value = appRun()

        runBlocking { session.start(scenario, speed = 60) }

        assertEquals(State.FAILED, session.status.value.state)
        assertEquals(SimulatorSession.APP_RUN_ACTIVE, session.status.value.message)
        assertTrue(controller.starts.isEmpty())
        assertNull(storage.currentNamespace)
        assertNull(SwitchableTrackingInputs.current())

        runBlocking { session.finishAppRun() }
        assertEquals(1, controller.finishes)
        controller.reader.snapshot.value = null
        runBlocking { session.start(scenario, speed = 60) }
        assertEquals(session.status.value.message, State.PLAYING, session.status.value.state)
        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
    }

    // 화면에 보이지 않는데 엔진이 남아 시작이 거절되면 그 사실을 알리고 운영 저장 공간으로 돌아간다.
    @Test
    fun `엔진만 남은 달리기는 따로 알린다`() {
        val scenario = load("normal-run")
        val session = session(scenario)
        session.enable()
        controller.startFailure = DomainResult.Failure(DomainError.Validation(ValidationCodes.NOT_ALLOWED, "runSession"))

        runBlocking { session.start(scenario, speed = 60) }

        assertEquals(State.FAILED, session.status.value.state)
        assertEquals(SimulatorSession.APP_RUN_LEFT_OVER, session.status.value.message)
        assertNull(storage.currentNamespace)
        assertTrue(!storage.transmissionBlocked())
        assertNull(SwitchableTrackingInputs.current())
    }

    // 종료 명령 결과는 달리기가 끝나 로그를 닫은 뒤에 올 수 있다. 닫힌 로그에 쓰다 앱이 죽지 않고 로그도 그대로다.
    @Test
    fun `닫은 실행 로그에 온 이벤트는 버린다`() {
        val store = ExecutionLogStore(File(context.filesDir, "log-${UUID.randomUUID()}"))
        val writer = store.open("sim-closed")
        val event = ObservationEvent(1, 0, 0, "execution.finished", JsonObject(emptyMap()))
        writer.append(event)
        writer.close()

        writer.append(event.copy(sequence = 2, type = "run.event"))

        assertEquals(1, store.lines("sim-closed").size)
    }

    private fun appRun() =
        RunSessionSnapshot(
            runId = RECOVERED_RUN,
            kind = RunKind.ASSESSMENT,
            mode = RunMode.PHONE,
            state = RunSessionState.RUNNING,
            pauseKind = null,
            stopped = false,
            signalLost = false,
            elapsedMs = 12_000,
            movingMs = 12_000,
            distanceMeters = 0.0,
            currentPaceSecPerKm = null,
            averagePaceSecPerKm = null,
            paceState = null,
            targetPace = null,
            cadenceSpm = null,
            cadenceSource = null,
            heartRateBpm = null,
            remaining = null,
            goalCompleted = false,
            currentSplitIndex = 0,
            firstKilometer = false,
            metronome = MetronomeView(false, 170),
            policyView = null,
        )

    @Test
    fun `실행 로그는 같은 id로 덮어쓰지 않는다`() {
        val store = ExecutionLogStore(File(context.filesDir, "log-${UUID.randomUUID()}"))
        store.open("sim-a").close()

        assertTrue(runCatching { store.open("sim-a") }.exceptionOrNull() is java.io.IOException)
        assertTrue(runCatching { store.open("../escape") }.exceptionOrNull() is IllegalArgumentException)
    }

    private companion object {
        val RECOVERED_RUN: RunId = Id(UUID.fromString("00000000-0064-4000-8000-000000000001"))
    }

    private fun JsonObject.put(
        key: String,
        value: kotlinx.serialization.json.JsonElement,
    ): JsonObject = JsonObject(toMutableMap().also { it[key] = value })
}
