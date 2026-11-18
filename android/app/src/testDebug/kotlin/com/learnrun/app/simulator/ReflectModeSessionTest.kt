package com.learnrun.app.simulator

import com.learnrun.app.simulator.SimulatorSession.RunOptions
import com.learnrun.app.simulator.SimulatorSession.StartState
import com.learnrun.app.simulator.SimulatorSession.State
import com.learnrun.app.simulator.SimulatorSession.StorageMode
import com.learnrun.app.simulator.judge.ComparisonMode
import com.learnrun.app.simulator.judge.ComparisonReason
import com.learnrun.app.simulator.judge.JudgementStatus
import com.learnrun.app.simulator.storage.ExecutionLogStore
import com.learnrun.app.simulator.storage.InitialDataSeeder
import com.learnrun.app.simulator.storage.OperationalBackup
import com.learnrun.app.simulator.storage.SimulatorStorage
import com.learnrun.app.simulator.storage.StageLadderJson
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.stage.StageDataModule
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.report.PendingReportFinalizer
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.RecoveryPrompt
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSample
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunStartRequest
import com.learnrun.core.domain.tracking.VoiceGuidance
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryConsentRepository
import com.learnrun.core.fixtures.fake.InMemoryRunRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.simulator.inputs.SwitchableTrackingInputs
import com.learnrun.core.simulator.scenario.Recovery
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
import java.time.LocalDate
import java.util.UUID

/**
 * T100·T113: 반영 모드는 테스트 저장 공간 없이 운영 계정 DB에 기록하고, 시작 직전에 백업한다(data-model 8절, research §13~15).
 * (Robolectric 임시 경로에 테스트 이름이 들어가 Windows 경로 길이를 넘지 않게 이름을 짧게 둔다.)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class ReflectModeSessionTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val account = Id(UUID.fromString("00000000-0100-4000-8000-000000000001"))
    private lateinit var databases: UserDatabaseProvider
    private lateinit var storage: SimulatorStorage
    private lateinit var stages: StageRepositoryImpl
    private lateinit var seeder: InitialDataSeeder
    private lateinit var profiles: ProfileRepositoryImpl
    private lateinit var backup: OperationalBackup
    private lateinit var root: File
    private val controller = FakeController()
    private var serverFlavor = false

    // 2026-10-29 17:30 KST에 시작한다. 기기는 켠 지 1시간 됐다.
    private val now = Instant.parse("2026-10-29T08:30:00Z")
    private val elapsedNanos = 3_600_000_000_000L

    private class FakeController : RunSessionController {
        val reader = FakeReader()
        val starts = mutableListOf<RunStartRequest>()
        var clockAtStart: Instant? = null
        var startFailure: DomainResult.Failure? = null
        val prompt = MutableStateFlow<RecoveryPrompt?>(null)

        override suspend fun start(request: RunStartRequest): DomainResult<RunId> {
            starts += request
            startFailure?.let { return it }
            clockAtStart = SwitchableTrackingInputs.current()?.clock?.now()
            reader.events.emit(RunEvent.Started(request.start.runId!!))
            return DomainResult.Success(request.start.runId!!)
        }

        override suspend fun pause() = DomainResult.Success(Unit)

        override suspend fun resume() = DomainResult.Success(Unit)

        override suspend fun finish(reason: FinishReason): DomainResult<Unit> {
            reader.events.emit(RunEvent.Finished(starts.lastOrNull()?.start?.runId ?: RunId(UUID.randomUUID())))
            return DomainResult.Success(Unit)
        }

        override suspend fun setMetronome(enabled: Boolean) = DomainResult.Success(Unit)

        override suspend fun recover(decision: RecoveryDecision): DomainResult<Unit> {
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

    private object NoPlan : TodayRunPlanReader {
        override fun observe(): Flow<TodayRunPlan> = emptyFlow()
    }

    private fun load(name: String): Scenario = (ScenarioResources.load(name) as ScenarioParseResult.Valid).scenario

    private fun session(
        recovery: SimulatorRecovery? = null,
        // 오늘 계획을 계정 DB에서 실제로 계산한다. 기록 도전·목표 페이스 맞춤 테스트가 쓴다.
        realPlans: Boolean = false,
        // 판정·결과 확정 대기용 종료 기록 저장소. 없으면 기다리지 않는다.
        runs: RunRepository? = null,
        finalizer: PendingReportFinalizer? = null,
        latestConsentAt: Instant? = null,
        checkpointAt: () -> Instant? = { null },
    ): SimulatorSession {
        val clock = FixedClock(now, java.time.ZoneId.of("Asia/Seoul"))
        val ids = SeededIdGenerator(100)
        val outbox = OutboxWriter(ids)
        lateinit var provider: UserDatabaseProvider
        storage = SimulatorStorage(context) { provider }
        provider = UserDatabaseProvider(context, storage).also { databases = it }
        runBlocking { provider.openNow(account) }
        // 측정 시작 조건은 동의 snapshot이 있어야 만든다(앱에서는 ConsentRepositoryImpl).
        val consents = InMemoryConsentRepository(account, clock, ids, emptyMap())
        stages = StageRepositoryImpl(provider, outbox, clock, StageRuleEngineImpl(), ids, consents = consents)
        profiles = ProfileRepositoryImpl(provider, outbox, clock, ids)
        seeder = InitialDataSeeder(provider, outbox, profiles, stages)
        backup =
            OperationalBackup(
                databaseFile = { context.getDatabasePath(UserDatabaseProvider.fileName(it)) },
                root = File(root, "backups"),
                databases = provider,
                extras = emptySet(),
                schemaVersion = { 17 },
                appVersion = "0.1.0",
                busy = { null },
            )
        return SimulatorSession(
            storage,
            seeder,
            provider,
            stages,
            controller,
            controller.reader,
            NoVoice,
            ExecutionLogStore(File(root, "logs")),
            { 0L },
            recovery,
            checkRecovery = {
                checkpointAt()?.let {
                    controller.prompt.value = RecoveryPrompt(RunId(UUID.randomUUID()), RunKind.MAINTENANCE, 1_000, 599_000, 1_500.0, it)
                }
            },
            runs = runs,
            finalizer = finalizer,
            reflect =
                SimulatorSession.ReflectSupport(
                    backup = backup,
                    serverFlavor = serverFlavor,
                    now = { now },
                    elapsedRealtimeNanos = { elapsedNanos },
                    bootCount = { 9 },
                    latestConsentAt = { latestConsentAt },
                    profiles = profiles,
                    plans =
                        if (realPlans) {
                            ObserveTodayRunPlan(provider, clock, StageRuleEngineImpl(), outbox, StageDataModule.clockTicker(context, clock))
                                .also { plans = it }
                        } else {
                            NoPlan
                        },
                ),
        ).also { it.enable() }
    }

    private var plans: TodayRunPlanReader = NoPlan

    @Before
    fun setUp() {
        root = File(context.filesDir, "reflect-${UUID.randomUUID()}")
        SwitchableTrackingInputs.clear()
    }

    @After
    fun tearDown() =
        runBlocking {
            SwitchableTrackingInputs.clear()
            if (::databases.isInitialized) databases.lock()
            root.deleteRecursively()
            context.databaseList().filter { it.contains(account.toString()) }.forEach { context.deleteDatabase(it) }
        }

    private fun reflect(
        startState: StartState = StartState.SCENARIO,
        acknowledged: Boolean = false,
        overwrite: Boolean = false,
        challenge: Boolean = false,
        matchPace: Boolean = false,
    ) = RunOptions(
        StorageMode.REFLECT,
        startState,
        serverTransferAcknowledged = acknowledged,
        overwriteBackup = overwrite,
        challenge = challenge,
        matchTargetPace = matchPace,
    )

    private fun awaitState(
        session: SimulatorSession,
        state: State,
    ) {
        val deadline = System.currentTimeMillis() + 5_000
        while (session.status.value.state != state && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(session.status.value.message, state, session.status.value.state)
    }

    private fun count(table: String): Int =
        runBlocking { databases.require() }
            .openHelper.readableDatabase
            .query("SELECT COUNT(*) FROM $table")
            .use {
                it.moveToFirst()
                it.getInt(0)
            }

    private fun ids(
        table: String,
        column: String = "id",
    ): Set<String> =
        runBlocking { databases.require() }
            .openHelper.readableDatabase
            .query("SELECT $column FROM $table")
            .use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) } }

    // T131: 동의 직후 실행하면 가상 시작은 동의 1초 뒤다. 서버가 동의보다 먼저 시작한 run의 AI 리포트를 거절하지 않게 한다.
    @Test
    fun `동의가 T 빼기 시나리오 길이보다 늦으면 가상 시작은 동의 1초 뒤다`() {
        val scenario = load("normal-run")
        val consent = now.minusSeconds(30)
        val session = session(SimulatorRecovery(File(root, "recovery")), latestConsentAt = consent)

        runBlocking { session.start(scenario, speed = 60, options = reflect()) }

        assertEquals(session.status.value.message, State.PLAYING, session.status.value.state)
        assertEquals(consent.plusSeconds(1), controller.clockAtStart)
        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
    }

    @Test
    fun `반영 시작`() {
        val scenario = load("normal-run")
        val recovery = SimulatorRecovery(File(root, "recovery"))
        val session = session(recovery)

        runBlocking { session.start(scenario, speed = 60, options = reflect()) }

        assertEquals(session.status.value.message, State.PLAYING, session.status.value.state)
        assertEquals(StorageMode.REFLECT, session.status.value.storageMode)
        // 테스트 저장 공간에 들어가지 않고 전송도 막지 않는다.
        assertNull(storage.currentNamespace)
        assertTrue(!storage.transmissionBlocked())
        // 가상 시계는 시작 실제 시각에 끝나도록 옮겨져 앱 run도 그 시각에 시작한다.
        val shiftedStart = now.minusMillis(scenario.endAtMs)
        assertEquals(shiftedStart, controller.clockAtStart)
        // 기록 날짜도 오늘(KST)이다.
        assertEquals(
            LocalDate.of(2026, 10, 29),
            controller.starts
                .single()
                .start.startSnapshot!!
                .localDate,
        )
        assertEquals(OperationalBackup.State.AVAILABLE, backup.info(account)?.state)
        // 시나리오 초기 상태가 운영 DB에 복원됐다.
        assertEquals(1, count("measurement_results"))
        // 복구 표식에 저장 공간과 옮긴 시계가 남는다.
        val marker = recovery.pending()!!
        assertEquals(StorageMode.REFLECT, marker.storageMode)
        assertEquals(StartState.SCENARIO, marker.startState)
        assertEquals(shiftedStart, marker.clock!!.startedAt.toInstant())

        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
        // 백업은 시드보다 먼저라 되돌리면 복원한 측정도 사라진다.
        assertTrue(runBlocking { backup.restore(account) } is OperationalBackup.Outcome.Done)
        assertEquals(0, count("measurement_results"))
    }

    @Test
    fun `덮어쓰기 확인 없으면 거절`() {
        val scenario = load("normal-run")
        val session = session()
        runBlocking { backup.create(account, "earlier", overwrite = false) }

        runBlocking { session.start(scenario, speed = 60, options = reflect()) }

        assertEquals(State.FAILED, session.status.value.state)
        assertTrue(
            session.status.value.message!!,
            session.status.value.message!!
                .contains("덮어쓸"),
        )
        assertTrue(controller.starts.isEmpty())
        assertEquals("earlier", backup.info(account)?.simulationId)
        assertEquals(0, count("measurement_results"))
    }

    @Test
    fun `server 빌드 전송 확인`() {
        serverFlavor = true
        val scenario = load("first-assessment")
        val session = session()

        runBlocking { session.start(scenario, speed = 60, options = reflect()) }
        assertEquals(State.FAILED, session.status.value.state)
        assertNull(backup.info(account))

        runBlocking { session.start(scenario, speed = 60, options = reflect(acknowledged = true)) }
        assertEquals(session.status.value.message, State.PLAYING, session.status.value.state)
        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
    }

    // 시나리오의 스테이지는 서버 규칙을 거친 값이 아니라 서버가 사다리를 거절한다. server 빌드는 백업 전에 멈춘다.
    @Test
    fun `server 빌드는 스테이지 시나리오 거절`() {
        serverFlavor = true
        val session = session()

        runBlocking { session.start(load("normal-run"), speed = 60, options = reflect(acknowledged = true)) }

        assertEquals(State.FAILED, session.status.value.state)
        assertTrue(
            session.status.value.message!!,
            session.status.value.message!!
                .contains("지금 계정 상태"),
        )
        assertNull(backup.info(account))
        assertTrue(controller.starts.isEmpty())
    }

    @Test
    fun `백업 뒤 실패는 되돌리지 않음`() {
        val scenario = load("normal-run")
        val session = session()
        controller.startFailure = DomainResult.Failure(DomainError.Unavailable())

        runBlocking { session.start(scenario, speed = 60, options = reflect()) }

        assertEquals(State.FAILED, session.status.value.state)
        assertEquals(OperationalBackup.State.AVAILABLE, backup.info(account)?.state)
        assertEquals(1, count("measurement_results"))
    }

    @Test
    fun `두 번 반영하면 새 ID로 쌓임`() {
        val scenario = load("normal-run")
        val session = session()

        runBlocking { session.start(scenario, speed = 60, options = reflect()) }
        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
        runBlocking { session.start(scenario, speed = 60, options = reflect(overwrite = true)) }
        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)

        assertEquals(2, ids("measurement_results").size)
        assertEquals(2, ids("stage_ladders").size)
        val runs = controller.starts.map { it.start.runId }
        assertEquals(2, runs.toSet().size)
        // 시작 조건의 사다리는 그 실행에서 복원한 사다리다.
        val ladders = controller.starts.map { it.start.startSnapshot!!.ladderId }
        assertNotEquals(ladders[0], ladders[1])
        val stage = runBlocking { stages.observe().first() }!!
        assertEquals(ladders[1], stage.ladderId)
        assertTrue(stage.assessmentId.toString() in ids("measurement_results"))
        // 여정도 실행마다 새 ID로 쌓이고, 앞선 반영의 여정은 끝나 진행 중인 여정은 지금 상태가 가리키는 하나다.
        assertEquals(2, ids("journeys").size)
        assertEquals(setOf(stage.journeyId.toString()), ids("journeys WHERE ended_at IS NULL"))
    }

    // 스테이지가 있는 계정의 주간 횟수가 시나리오와 다르면 시나리오 초기 상태를 만들 수 없다. 백업·계정 변경 없이 이유를 보이고 멈춘다.
    @Test
    fun `주간 횟수가 다르면 바꾸기 전에 멈춤`() {
        val scenario = load("normal-run")
        val session = session()
        // 계정: 스테이지가 있고 주 2회다.
        assertTrue(runBlocking { seeder.restore(scenario.withWeeklyFrequency(2)) } is DomainResult.Success)
        val before = runBlocking { profiles.observe().first() }

        runBlocking { session.start(scenario, speed = 60, options = reflect()) }

        assertEquals(State.FAILED, session.status.value.state)
        assertTrue(
            session.status.value.message!!,
            session.status.value.message!!
                .contains("주 2회인데 시나리오는 주 3회"),
        )
        assertNull(backup.info(account))
        assertTrue(controller.starts.isEmpty())
        assertEquals(before, runBlocking { profiles.observe().first() })
        assertEquals(1, count("measurement_results"))
    }

    private fun Scenario.withWeeklyFrequency(value: Int): Scenario {
        val profile = initialData.getValue("profile").jsonObject
        val inner = profile.getValue("profile").jsonObject
        val fields = JsonObject(inner.getValue("fields").jsonObject + ("weeklyFrequency" to JsonPrimitive(value)))
        return copy(
            initialData =
                JsonObject(initialData + ("profile" to JsonObject(profile + ("profile" to JsonObject(inner + ("fields" to fields)))))),
        )
    }

    @Test
    fun `지금 계정 상태로 첫 측정`() {
        val scenario = load("first-assessment")
        val session = session()
        // 측정 전 계정: 프로필만 있다.
        assertTrue(runBlocking { seeder.restore(scenario) } is DomainResult.Success)

        runBlocking { session.start(scenario, speed = 60, options = reflect(StartState.CURRENT_ACCOUNT)) }

        assertEquals(session.status.value.message, State.PLAYING, session.status.value.state)
        val start = controller.starts.single().start
        assertEquals(RunKind.ASSESSMENT, start.kind)
        assertEquals(now.minusMillis(scenario.endAtMs), controller.clockAtStart)
        assertEquals(LocalDate.of(2026, 10, 29), start.startSnapshot!!.localDate)
        val comparison = session.status.value.comparison as ComparisonMode.Disabled
        assertTrue(ComparisonReason.CurrentAccount in comparison.reasons)

        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
        assertEquals(
            JudgementStatus.NOT_COMPARED,
            session.status.value.judgement
                ?.status,
        )
    }

    @Test
    fun `지금 계정 상태는 반영 모드만`() {
        val session = session()

        runBlocking {
            session.start(load("first-assessment"), speed = 60, options = RunOptions(StorageMode.TEST, StartState.CURRENT_ACCOUNT))
        }

        assertEquals(State.FAILED, session.status.value.state)
        assertTrue(controller.starts.isEmpty())
    }

    // T121: 기록 유지 시나리오를 지금 계정 상태에서 기록 도전으로 달리면 004 도전 경로(바로 다음 단계 목표)로 시작한다(FR-036·037).
    @Test
    fun `기록 도전`() {
        val scenario = load("normal-run")
        val session = session(realPlans = true)
        // 스테이지가 있는 계정을 만든다. 시나리오 초기 상태를 그대로 넣는다.
        assertTrue(runBlocking { seeder.restore(scenario) } is DomainResult.Success)
        val plan = runBlocking { plans.observe().first() }
        val challenge = plan.challenge as ChallengeAvailability.Available

        runBlocking {
            session.start(
                scenario,
                speed = 60,
                options = reflect(StartState.CURRENT_ACCOUNT, challenge = true, matchPace = true),
            )
        }

        assertEquals(session.status.value.message, State.PLAYING, session.status.value.state)
        val start = controller.starts.single().start
        assertEquals(RunKind.CHALLENGE, start.kind)
        assertEquals(RunSlotKind.CHALLENGE, start.selection!!.kind)
        assertEquals(challenge.targetStage, start.startSnapshot!!.challengeStageNumber)
        assertEquals(plan.currentStageNumber!! + 1, challenge.targetStage)
        // 러너 평소 페이스는 도전 목표 페이스 범위 가운데다. 화면 상태와 실행 로그에 남는다.
        val pace = (challenge.paceRange.fastSecPerKm + challenge.paceRange.slowSecPerKm) / 2
        assertEquals(RunKind.CHALLENGE, session.status.value.runKind)
        assertEquals(pace, session.status.value.matchedPaceSecPerKm!!, 0.0)
        val choice = startChoice(session)
        assertEquals("CHALLENGE", choice["kind"]!!.jsonPrimitive.content)
        assertEquals(pace, choice["basePaceSecPerKm"]!!.jsonPrimitive.double, 0.0)

        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
    }

    @Test
    fun `유지 페이스 맞춤`() {
        val seeded = load("normal-run")
        val session = session(realPlans = true)
        assertTrue(runBlocking { seeder.restore(seeded) } is DomainResult.Success)
        val maintenance = runBlocking { plans.observe().first() }.maintenance!!
        // normal-run 러너는 시나리오 스테이지 목표 페이스로 달린다. 다른 페이스로 바꿔 두고 맞추는지 본다.
        val scenario = seeded.copy(runner = seeded.runner.copy(basePaceSecPerKm = 600.0))

        runBlocking { session.start(scenario, speed = 60, options = reflect(StartState.CURRENT_ACCOUNT, matchPace = true)) }

        assertEquals(session.status.value.message, State.PLAYING, session.status.value.state)
        assertEquals(
            RunKind.MAINTENANCE,
            controller.starts
                .single()
                .start.kind,
        )
        val pace = (maintenance.paceRange.fastSecPerKm + maintenance.paceRange.slowSecPerKm) / 2
        assertNotEquals(600.0, pace, 0.0)
        assertEquals(pace, session.status.value.matchedPaceSecPerKm!!, 0.0)
        assertEquals(pace, startChoice(session)["basePaceSecPerKm"]!!.jsonPrimitive.double, 0.0)

        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
    }

    // 도전을 준비할 수 없는 계정은 백업도 만들지 않고 멈춘다.
    @Test
    fun `도전 불가`() {
        val session = session(realPlans = true)
        // 측정 전 계정: 프로필만 있고 스테이지가 없다.
        assertTrue(runBlocking { seeder.restore(load("first-assessment")) } is DomainResult.Success)

        runBlocking { session.start(load("normal-run"), speed = 60, options = reflect(StartState.CURRENT_ACCOUNT, challenge = true)) }

        assertEquals(State.FAILED, session.status.value.state)
        assertTrue(
            session.status.value.message!!
                .contains("CHALLENGE"),
        )
        assertTrue(controller.starts.isEmpty())
        assertNull(backup.info(account))
    }

    @Test
    fun `도전 대상 밖`() {
        val session = session(realPlans = true)
        val cases =
            listOf(
                // 테스트 저장 공간·시나리오 초기 상태는 시나리오 값을 그대로 쓴다.
                load("normal-run") to RunOptions(StorageMode.TEST, challenge = true),
                load("normal-run") to reflect(StartState.SCENARIO, challenge = true),
                load("normal-run") to reflect(StartState.SCENARIO, matchPace = true),
                // 측정은 종류를 바꾸거나 페이스를 맞추지 않는다.
                load("first-assessment") to reflect(StartState.CURRENT_ACCOUNT, matchPace = true),
                load("first-assessment") to reflect(StartState.CURRENT_ACCOUNT, challenge = true),
            )
        for ((scenario, options) in cases) {
            runBlocking { session.start(scenario, speed = 60, options = options) }
            assertEquals("${scenario.name} $options", State.FAILED, session.status.value.state)
        }
        assertTrue(controller.starts.isEmpty())
        assertNull(backup.info(account))
    }

    /**
     * 목표 30분·범위 6:00~6:30/km인 계정. normal-run 여정(17단계, 30분까지)의 [stage]단계에 두고 범위만 바꾼다.
     * 17단계면 기록 유지 목표가 30분이고, 16단계면 기록 도전 목표가 30분이다.
     */
    private fun account30(stage: Int): Scenario {
        val base = load("normal-run")
        val range = JsonObject(mapOf("fastSecPerKm" to JsonPrimitive(360.0), "slowSecPerKm" to JsonPrimitive(390.0)))
        val stageJson = base.initialData.getValue("stage").jsonObject
        val ladderJson =
            JsonObject(
                stageJson
                    .getValue("ladders")
                    .jsonArray
                    .single()
                    .jsonObject + ("firstPaceRange" to range),
            )
        val ladder = (StageLadderJson.decode(ladderJson, account, now) as DomainResult.Success).value
        val step = LadderCalculator().stepAt(ladder, stage)!!

        fun goal(ms: Long?) =
            ms?.let { JsonObject(mapOf("axis" to JsonPrimitive("DURATION"), "durationMs" to JsonPrimitive(it))) } ?: JsonNull
        val foundation = stageJson.getValue("foundation").jsonObject
        val state =
            JsonObject(
                foundation.getValue("stage").jsonObject +
                    mapOf(
                        "currentStageNumber" to JsonPrimitive(stage),
                        "maintenanceGoal" to goal(step.maintenanceGoal.durationMs),
                        "challengeGoal" to goal(step.challengeGoal?.durationMs),
                        "targetPace" to range,
                    ),
            )
        val stageData =
            JsonObject(
                mapOf(
                    "foundation" to JsonObject(foundation + ("stage" to state)),
                    "ladders" to JsonArray(listOf(ladderJson)),
                ),
            )
        return base.copy(initialData = JsonObject(base.initialData + ("stage" to stageData)))
    }

    private fun source(name: String): JsonObject = Json.parseToJsonElement(ScenarioResources.text(name)).jsonObject

    // T128: 결과별 시나리오는 지금 계정 상태에서 이번 러닝 목표·범위에 비율을 적용한다(FR-039). 10분 목표 12분 시나리오가 30분 목표면 36분이다.
    @Test
    fun `결과 비율 맞춤`() {
        val session = session(realPlans = true)
        assertTrue(runBlocking { seeder.restore(account30(17)) } is DomainResult.Success)
        val maintenance = runBlocking { plans.observe().first() }.maintenance!!
        assertEquals(1_800_000L, maintenance.goal.durationMs)
        assertEquals(360.0, maintenance.paceRange.fastSecPerKm, 0.0)

        val scenario = load("result-pass")
        runBlocking { session.start(scenario, speed = 60, source = source("result-pass"), options = reflect(StartState.CURRENT_ACCOUNT)) }

        assertEquals(session.status.value.message, State.PLAYING, session.status.value.state)
        assertEquals(
            RunKind.MAINTENANCE,
            controller.starts
                .single()
                .start.kind,
        )
        // 종료 시각은 30분 × 1.2, 러너 평소 페이스는 범위 가운데 6:15/km다. 화면 상태에 남는다.
        val status = session.status.value
        assertEquals(2_160_000L, status.endAtMs)
        assertEquals(375.0, status.matchedPaceSecPerKm!!, 0.0)
        assertEquals(1_800_000L, status.outcome!!.goalDurationMs)
        assertEquals(2_160_000L, status.outcome!!.endAtMs)
        // 가상 시계는 옮긴 종료 시각에 맞춰 지금 끝나도록 옮겨진다.
        assertEquals(now.minusMillis(2_160_000), controller.clockAtStart)
        // 실행 로그에 이번 러닝 목표·범위와 다시 정한 값이 남는다.
        val choice = startChoice(session)
        assertEquals("MAINTENANCE", choice["kind"]!!.jsonPrimitive.content)
        assertEquals(375.0, choice["basePaceSecPerKm"]!!.jsonPrimitive.double, 0.0)
        val logged = choice.getValue("outcome").jsonObject
        assertEquals(1_800_000L, logged.getValue("goalDurationMs").jsonPrimitive.long)
        assertEquals(2_160_000L, logged.getValue("endAtMs").jsonPrimitive.long)
        assertEquals(390.0, logged.getValue("slowSecPerKm").jsonPrimitive.double, 0.0)
        // 내보낸 시나리오도 옮긴 종료 명령을 쓴다.
        val exported = runBlocking { session.export(status.simulationId!!) }!!.getValue("scenario").jsonObject
        assertEquals(2_160_000L, exported.getValue("endAtMs").jsonPrimitive.long)
        val finish =
            exported.getValue("events").jsonArray.single {
                it.jsonObject
                    .getValue("payload")
                    .jsonObject["action"]
                    ?.jsonPrimitive
                    ?.content == "FINISH"
            }
        assertEquals(
            2_160_000L,
            finish.jsonObject
                .getValue("atMs")
                .jsonPrimitive.long,
        )

        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
    }

    // 목표 페이스에 맞춤을 켜도 outcome 페이스가 우선한다. 오버페이스는 범위 가운데(6:15)가 아니라 빠른 쪽 경계 × 0.9(5:24)다.
    @Test
    fun `결과 비율이 페이스 맞춤보다 우선`() {
        val session = session(realPlans = true)
        assertTrue(runBlocking { seeder.restore(account30(17)) } is DomainResult.Success)

        runBlocking { session.start(load("result-overpace"), speed = 60, options = reflect(StartState.CURRENT_ACCOUNT, matchPace = true)) }

        assertEquals(session.status.value.message, State.PLAYING, session.status.value.state)
        assertEquals(324.0, session.status.value.matchedPaceSecPerKm!!, 0.0)
        assertEquals(324.0, startChoice(session)["basePaceSecPerKm"]!!.jsonPrimitive.double, 0.0)
        assertEquals(2_160_000L, session.status.value.endAtMs)

        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
    }

    // 기록 도전 시나리오는 FR-036 도전 경로로 바로 다음 단계 목표를 받고, 그 목표에 비율을 적용한다.
    @Test
    fun `결과 비율 기록 도전`() {
        val session = session(realPlans = true)
        assertTrue(runBlocking { seeder.restore(account30(16)) } is DomainResult.Success)
        val challenge = runBlocking { plans.observe().first() }.challenge as ChallengeAvailability.Available
        assertEquals(1_800_000L, challenge.goal.durationMs)

        runBlocking { session.start(load("result-challenge-fail"), speed = 60, options = reflect(StartState.CURRENT_ACCOUNT)) }

        assertEquals(session.status.value.message, State.PLAYING, session.status.value.state)
        val start = controller.starts.single().start
        assertEquals(RunKind.CHALLENGE, start.kind)
        assertEquals(17, start.startSnapshot!!.challengeStageNumber)
        // 도전 목표 30분 × 0.8.
        assertEquals(1_440_000L, session.status.value.endAtMs)
        assertEquals("CHALLENGE", startChoice(session)["kind"]!!.jsonPrimitive.content)

        runBlocking { session.stop() }
        awaitState(session, State.STOPPED)
    }

    // 시나리오 초기 상태로 반영하면 비율을 다시 적용하지 않고, 앱이 준비한 시작 조건이 10종 모두 시나리오와 같다.
    @Test
    fun `결과별 시나리오 초기 상태 반영`() {
        val session = session()
        for (name in ScenarioResources.OUTCOMES) {
            val scenario = load(name)
            runBlocking { session.start(scenario, speed = 60, options = reflect(overwrite = true)) }

            assertEquals("$name: ${session.status.value.message}", State.PLAYING, session.status.value.state)
            assertEquals(name, scenario.endAtMs, session.status.value.endAtMs)
            assertNull(name, session.status.value.outcome)

            runBlocking { session.stop() }
            awaitState(session, State.STOPPED)
        }
    }

    private fun startChoice(session: SimulatorSession): JsonObject =
        ExecutionLogStore(File(root, "logs"))
            .lines(session.status.value.simulationId!!)
            .map { Json.parseToJsonElement(it).jsonObject }
            .single {
                it["type"]!!.jsonPrimitive.content == "run.event" &&
                    it["payload"]!!.jsonObject["type"]!!.jsonPrimitive.content == "StartChoice"
            }.getValue("payload")
            .jsonObject

    // T125: 실행이 끝나면 009 결과 확정(GAP 저장)이 끝날 때까지 가상 입력을 걷지 않는다(FR-038).
    @Test
    fun `결과 확정 대기`() {
        val scenario = load("normal-run")
        val record = MutableStateFlow<RunRecord?>(null)
        val runs =
            object : RunRepository by InMemoryRunRepository(
                account,
                FixedClock(now, java.time.ZoneId.of("Asia/Seoul")),
                SeededIdGenerator(200),
            ) {
                override fun observe(id: RunId): Flow<RunRecord?> = record
            }
        // 결과 화면이 열려 있지 않아도 세션이 확정을 시작한다. 그때 가상 입력이 아직 설치돼 있어야 DEM을 건너뛴다.
        val finalized = mutableListOf<Pair<RunId, Boolean>>()
        val finalizer = PendingReportFinalizer { id -> finalized += id to (SwitchableTrackingInputs.current() != null) }
        val session = session(runs = runs, finalizer = finalizer)
        runBlocking { session.start(scenario, speed = 60, options = reflect()) }
        val runId =
            controller.starts
                .single()
                .start.runId!!
        val stored = (SimulatorStart.record(scenario, runId, account) as DomainResult.Success).value
        record.value = stored

        runBlocking { session.stop() }
        // GAP를 저장하기 전에는 실행을 닫지 않아 가상 입력이 남아 있다.
        Thread.sleep(300)
        assertNotNull(SwitchableTrackingInputs.current())
        assertEquals(State.PLAYING, session.status.value.state)
        assertEquals(listOf(runId to true), finalized)

        record.value = stored.copy(supplementedGroups = setOf(TrackingSupplementGroup.GAP))
        awaitState(session, State.STOPPED)
        assertNull(SwitchableTrackingInputs.current())
    }

    // T113: 반영 실행이 강제 종료로 끊기면 운영 DB에서 그대로 복구 선택을 기다리고, 시계는 표식의 옮긴 시계를 쓴다.
    @Test
    fun `반영 복구`() {
        val scenario = load("normal-run").copy(recovery = Recovery(600_000))
        val recovery = SimulatorRecovery(File(root, "recovery"))
        val first = session(recovery)
        runBlocking { first.start(scenario, speed = 60, options = reflect()) }
        val marker = recovery.pending()!!
        val shiftedStart = marker.clock!!.startedAt.toInstant()
        // 강제 종료를 흉내 낸다. 세션은 정리하지 않고 새 세션이 표식을 읽는다.
        SwitchableTrackingInputs.clear()
        runBlocking { databases.lock() }

        val session = session(recovery) { shiftedStart.plusMillis(599_000) }
        runBlocking { session.recover(scenario, speed = 60) }

        assertEquals(session.status.value.message, State.RECOVERY_WAIT, session.status.value.state)
        assertEquals(StorageMode.REFLECT, session.status.value.storageMode)
        assertNull(storage.currentNamespace)
        assertEquals(shiftedStart.plusMillis(600_000), SwitchableTrackingInputs.current()!!.clock.now())
        assertEquals(OperationalBackup.State.AVAILABLE, backup.info(account)?.state)

        runBlocking { session.decideRecovery(RecoveryDecision.FINISH) }
        assertEquals(State.STOPPED, session.status.value.state)
    }
}
