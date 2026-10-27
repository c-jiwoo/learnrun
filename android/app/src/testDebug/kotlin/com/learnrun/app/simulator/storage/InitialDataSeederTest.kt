package com.learnrun.app.simulator.storage

import com.learnrun.app.simulator.SimulatorStart
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.simulator.scenario.CanonicalJson
import com.learnrun.core.simulator.scenario.Scenario
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

// T080: 빈 테스트 DB에 initialData(profile·foundation·ladders)를 복원하면 실제 004 시작 준비가 시나리오 시작 조건과 같은 값을 만든다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class InitialDataSeederTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val account = Id(UUID.fromString("00000000-0080-4000-8000-000000000001"))
    private lateinit var databases: UserDatabaseProvider
    private lateinit var stages: StageRepositoryImpl
    private lateinit var seeder: InitialDataSeeder

    private fun load(name: String): Scenario = (ScenarioResources.load(name) as ScenarioParseResult.Valid).scenario

    private fun setUp(scenario: Scenario) =
        runBlocking {
            val clock = FixedClock(scenario.clock.startedAt.toInstant(), scenario.clock.zoneId)
            val ids = SeededIdGenerator(80)
            val outbox = OutboxWriter(ids)
            stages = StageRepositoryImpl(databases, outbox, clock, StageRuleEngineImpl(), ids)
            seeder = InitialDataSeeder(databases, outbox, ProfileRepositoryImpl(databases, outbox, clock, ids), stages)
        }

    @Before
    fun openDatabase() =
        runBlocking {
            context.deleteDatabase(UserDatabaseProvider.fileName(account))
            databases = UserDatabaseProvider(context)
            databases.open(account)
            Unit
        }

    @After
    fun closeDatabase() = runBlocking { databases.delete(account) }

    private fun scenarioRecord(scenario: Scenario): RunRecord =
        (SimulatorStart.record(scenario, Id(UUID.randomUUID()), account) as DomainResult.Success).value

    private fun prepare(scenario: Scenario): Pair<RunRecord, DomainResult<RunStartSnapshot>> =
        runBlocking {
            val record = scenarioRecord(scenario)
            record to stages.prepareStart(SimulatorStart.startRequest(scenario, record, Id(UUID.randomUUID())))
        }

    @Test
    fun `빈 DB에서는 스테이지 달리기를 준비할 수 없다`() {
        val scenario = load("normal-run")
        setUp(scenario)

        val (_, prepared) = prepare(scenario)

        assertTrue("$prepared", prepared is DomainResult.Failure)
    }

    @Test
    fun `복원하면 실제 004 준비가 시나리오 시작 조건과 같은 목표·페이스·단계를 만든다`() {
        val scenario = load("normal-run")
        setUp(scenario)

        assertEquals(DomainResult.Success(Unit), runBlocking { seeder.restore(scenario) })
        val (record, prepared) = prepare(scenario)

        assertTrue("$prepared", prepared is DomainResult.Success)
        val snapshot = (prepared as DomainResult.Success).value
        assertEquals(emptyList<String>(), SimulatorStart.startMismatches(record, snapshot))
        // 복원한 상태는 테스트 계정 소유다.
        assertEquals(3, runBlocking { stages.observe().first() }?.currentStageNumber)
    }

    @Test
    fun `복원한 스테이지가 시나리오 시작 조건과 다르면 다른 항목을 알려 준다`() {
        val original = load("normal-run")
        // 저장된 단계를 4로 바꾸면 004가 27분 목표·4단계로 준비한다.
        val stage = original.initialData.getValue("stage").jsonObject
        val foundation = stage.getValue("foundation").jsonObject
        val state = foundation.getValue("stage").jsonObject
        val changed =
            original.initialData.with(
                "stage",
                stage.with("foundation", foundation.with("stage", state.with("currentStageNumber", JsonPrimitive(4)))),
            )
        val scenario =
            original.copy(
                initialData = changed,
                baseline = original.baseline.copy(initialDataHash = CanonicalJson.sha256(changed)),
            )
        setUp(scenario)

        assertEquals(DomainResult.Success(Unit), runBlocking { seeder.restore(scenario) })
        val (record, prepared) = prepare(scenario)

        val mismatches = SimulatorStart.startMismatches(record, (prepared as DomainResult.Success).value)
        assertTrue("$mismatches", mismatches.containsAll(listOf("currentStageNumber", "selectedStageNumber", "goal")))
    }

    @Test
    fun `인터벌은 명시적 선택 없이 제공한 시작 조건을 그대로 쓴다`() {
        val scenario = load("interval-run")
        setUp(scenario)

        assertEquals(DomainResult.Success(Unit), runBlocking { seeder.restore(scenario) })
        val (record, prepared) = prepare(scenario)

        assertEquals(emptyList<String>(), SimulatorStart.startMismatches(record, (prepared as DomainResult.Success).value))
    }

    @Test
    fun `사다리 값이 004 규칙을 어기면 복원을 거절한다`() {
        val original = load("normal-run")
        val stage = original.initialData.getValue("stage").jsonObject
        val ladder =
            stage
                .getValue("ladders")
                .jsonArray
                .first()
                .jsonObject
        val broken =
            original.initialData.with(
                "stage",
                stage.with("ladders", JsonArray(listOf(ladder.with("firstStageNumber", JsonPrimitive(2))))),
            )
        val scenario = original.copy(initialData = broken)
        setUp(scenario)

        val result = runBlocking { seeder.restore(scenario) }

        assertTrue("$result", result is DomainResult.Failure)
    }

    private fun JsonObject.with(
        key: String,
        value: kotlinx.serialization.json.JsonElement,
    ): JsonObject = JsonObject(toMutableMap().also { it[key] = value })
}
