package com.learnrun.app.simulator

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.learnrun.app.simulator.storage.ExecutionLogStore
import com.learnrun.app.simulator.storage.InitialDataSeeder
import com.learnrun.app.simulator.storage.SimulatorStorage
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.stage.StageRuleEngineImpl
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
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.simulator.inputs.SwitchableTrackingInputs
import com.learnrun.core.simulator.scenario.CanonicalJson
import com.learnrun.core.simulator.scenario.ScenarioParseResult
import com.learnrun.core.simulator.scenario.ScenarioResources
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * T076(FR-008·SC-002 앱 부분): 같은 시나리오를 1x·10x·60x로 재생해도 실행 로그의 공급 입력이 같다.
 *
 * 실제 기기의 SystemClock·코루틴 지연 위에서 세션·입력 다리·관찰 로그를 그대로 돌린다. 실제 시간 진행은 배속마다 묶음 크기가 달라
 * 가상 시각 처리 순서가 흔들리면 여기서 드러난다. 앱 엔진(006)은 시작·종료만 흉내 낸다. 공급 입력만 비교하므로 엔진 결과는 보지 않는다.
 * 1x로 30분을 기다릴 수 없어 처음 가상 60초의 input.batch만 비교한다.
 */
@RunWith(AndroidJUnit4::class)
class AppReplayInputDigestTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val account = Id(UUID.fromString("00000000-0076-4000-8000-000000000001"))
    private val logRoot = File(context.filesDir, "sim-replay-${UUID.randomUUID()}")
    private lateinit var databases: UserDatabaseProvider

    private class Reader : RunSessionReader {
        override val snapshot: StateFlow<RunSessionSnapshot?> = MutableStateFlow(null)
        override val events = MutableSharedFlow<RunEvent>(extraBufferCapacity = 64)
        override val samples: SharedFlow<RunSample> = MutableSharedFlow()
    }

    private class Controller(
        val reader: Reader,
    ) : RunSessionController {
        private var runId: RunId? = null

        override suspend fun start(request: RunStartRequest): DomainResult<RunId> {
            runId = request.start.runId
            reader.events.emit(RunEvent.Started(runId!!))
            return DomainResult.Success(runId!!)
        }

        override suspend fun pause() = DomainResult.Success(Unit)

        override suspend fun resume() = DomainResult.Success(Unit)

        override suspend fun finish(reason: FinishReason): DomainResult<Unit> {
            reader.events.emit(RunEvent.Finished(runId!!))
            return DomainResult.Success(Unit)
        }

        override suspend fun setMetronome(enabled: Boolean) = DomainResult.Success(Unit)

        override suspend fun recover(decision: RecoveryDecision) = DomainResult.Success(Unit)

        override fun observeRecovery(): Flow<RecoveryPrompt?> = flowOf(null)
    }

    private object NoVoice : VoiceGuidance {
        override fun request(req: GuidanceRequest) = GuidanceTicket(0)

        override val results: SharedFlow<GuidanceResult> = MutableSharedFlow()
    }

    @After
    fun tearDown() =
        runBlocking {
            SwitchableTrackingInputs.clear()
            if (::databases.isInitialized) databases.lock()
            logRoot.deleteRecursively()
            context.databaseList().filter { it.contains(account.toString()) }.forEach { context.deleteDatabase(it) }
        }

    // 배속마다 새 세션으로 처음 가상 60초를 재생하고 그 구간 input.batch를 정규화 JSON으로 모은다.
    private fun suppliedInputs(speed: Int): JsonArray {
        val scenario = (ScenarioResources.load("normal-run") as ScenarioParseResult.Valid).scenario
        val clock = FixedClock(scenario.clock.startedAt.toInstant(), scenario.clock.zoneId)
        val ids = SeededIdGenerator(76)
        val outbox = OutboxWriter(ids)
        lateinit var provider: UserDatabaseProvider
        val storage = SimulatorStorage(context) { provider }
        provider = UserDatabaseProvider(context, storage).also { databases = it }
        runBlocking { provider.open(account) }
        val stages = StageRepositoryImpl(provider, outbox, clock, StageRuleEngineImpl(), ids)
        val seeder = InitialDataSeeder(provider, outbox, ProfileRepositoryImpl(provider, outbox, clock, ids), stages)
        val reader = Reader()
        val session = SimulatorSession(storage, seeder, provider, stages, Controller(reader), reader, NoVoice, ExecutionLogStore(logRoot))
        session.enable()

        // assert가 실패해도 재생 코루틴이 DB lock·로그 삭제 뒤까지 돌지 않게 세션을 항상 멈춘다.
        try {
            runBlocking { session.start(scenario, speed) }
            assertEquals(session.status.value.message, SimulatorSession.State.PLAYING, session.status.value.state)
            val deadline = System.currentTimeMillis() + WINDOW_MS / speed + 30_000
            while (session.status.value.virtualAtMs < WINDOW_MS && System.currentTimeMillis() < deadline) Thread.sleep(100)
            assertTrue("${speed}x가 가상 ${WINDOW_MS}ms에 닿지 못했다", session.status.value.virtualAtMs >= WINDOW_MS)
        } finally {
            runBlocking { session.stop() }
            val stopDeadline = System.currentTimeMillis() + 10_000
            while (session.status.value.state != SimulatorSession.State.STOPPED &&
                System.currentTimeMillis() < stopDeadline
            ) {
                Thread.sleep(50)
            }
            runBlocking { provider.lock() }
        }

        val batches =
            ExecutionLogStore(logRoot)
                .lines(session.status.value.simulationId!!)
                .map { Json.parseToJsonElement(it).jsonObject }
                .filter { it.getValue("type").jsonPrimitive.content == "input.batch" }
                .filter { it.getValue("virtualAtMs").jsonPrimitive.long <= WINDOW_MS }
        assertEquals("${speed}x 입력 시각 수", WINDOW_MS / 1_000 + 1, batches.size.toLong())
        return JsonArray(batches.map { it.getValue("payload") })
    }

    @Test
    fun suppliedInputsMatchAcrossSpeeds() {
        val x60 = suppliedInputs(60)
        val x10 = suppliedInputs(10)
        val x1 = suppliedInputs(1)

        assertEquals("10x와 60x 공급 입력이 다르다", CanonicalJson.sha256(x60), CanonicalJson.sha256(x10))
        assertEquals("1x와 60x 공급 입력이 다르다", CanonicalJson.sha256(x60), CanonicalJson.sha256(x1))
    }

    private companion object {
        const val WINDOW_MS = 60_000L
    }
}
