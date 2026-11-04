package com.learnrun.app.debug

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import com.learnrun.app.simulator.storage.SimulatorStorage
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.engagement.StreakEvaluator
import com.learnrun.core.data.network.FoundationApi
import com.learnrun.core.data.onboarding.OnboardingRepositoryImpl
import com.learnrun.core.data.onboarding.remote.OnboardingApi
import com.learnrun.core.data.repository.ConsentRepositoryImpl
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.stage.StageDataModule
import com.learnrun.core.data.stage.WeeklyProgressReaderImpl
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.ConsentDocumentStore
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.engagement.StreakResult
import com.learnrun.core.domain.engagement.StreakWeekState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.onboarding.FakeWeightRecordRepository
import com.learnrun.core.fixtures.stage.StageDebugClockActions
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class StageDebugSessionTest {
    private lateinit var directory: File
    private lateinit var context: DatabaseContext
    private val owner = Id(UUID.randomUUID())
    private val real = FixedClock(Instant.parse("2026-11-03T00:00:00Z"), ZoneId.of("UTC"))
    private val clock = StageDebugClockActions(real)
    private lateinit var databases: UserDatabaseProvider
    private lateinit var storage: SimulatorStorage
    private lateinit var session: StageDebugSession
    private lateinit var profiles: ProfileRepositoryImpl
    private lateinit var plans: ObserveTodayRunPlan
    private lateinit var onboarding: OnboardingRepositoryImpl
    private lateinit var evaluator: StreakEvaluator
    private var failRead = false
    private val namespaces = mutableSetOf<String>()

    @Before
    fun setUp() {
        // 긴 Robolectric 테스트 경로에서도 namespace DB와 WAL 파일을 실제로 열 수 있게 한다.
        directory = Files.createTempDirectory("stage-").toFile()
        context = DatabaseContext(RuntimeEnvironment.getApplication(), directory)
        storage = SimulatorStorage(context) { databases }
        databases = UserDatabaseProvider(context, storage)
        val ids = SeededIdGenerator(87)
        val outbox = OutboxWriter(ids)
        profiles = ProfileRepositoryImpl(databases, outbox, clock, ids)
        val consents = ConsentRepositoryImpl(databases, outbox, clock, ids, ConsentDocumentStore(noNetwork(FoundationApi::class.java)))
        val engine = StageRuleEngineImpl()
        evaluator = StreakEvaluator(WeeklyProgressReaderImpl(databases, clock), clock)
        // 앱처럼 판정 확정 트랜잭션에서 012 연속 기록을 바로 계산한다.
        val stages = StageRepositoryImpl(databases, outbox, clock, engine, ids, finalizedHooks = setOf(evaluator))
        val runs = RunRepositoryImpl(databases, outbox, clock, ids, RunCompletionNotifier(), consents)
        plans = ObserveTodayRunPlan(databases, clock, engine, outbox, StageDataModule.clockTicker(context, clock))
        onboarding = OnboardingRepositoryImpl(databases, outbox, noNetwork(OnboardingApi::class.java), clock, FakeWeightRecordRepository())
        val reader =
            object : TodayRunPlanReader {
                override fun observe() =
                    plans.observe().also {
                        storage.currentNamespace?.let(namespaces::add)
                        check(!failRead) { "조회 실패" }
                    }
            }
        val legacyStages = StageRepositoryImpl(databases, outbox, clock, null, ids, consents)
        session = StageDebugSession(storage, databases, clock, profiles, stages, legacyStages, runs, consents, outbox, onboarding, reader)
    }

    @After
    fun tearDown() =
        runBlocking<Unit> {
            storage.currentNamespace?.let(namespaces::add)
            session.end()
            if (storage.currentNamespace != null) storage.leave()
            databases.lock()
            context.deleteDatabase(UserDatabaseProvider.fileName(owner))
            namespaces.forEach { context.deleteDatabase(UserDatabaseProvider.fileName(owner, it)) }
            // seed가 중간에 실패해 테스트 공간을 되돌리면 currentNamespace로는 이름을 알 수 없다. 열 때 기록한 파일도 지운다.
            context.opened.toList().forEach(context::deleteDatabase)
            directory.delete()
        }

    // S15P31E104-424: 옛 001 샘플은 과거 주 안내가 없어 엔진 재계산이 Unavailable이었다. 모든 샘플이 테스트 공간에 들어가야 한다.
    @Test
    fun `엔진 기준 샘플과 판정이 정해진 옛 샘플 모두 테스트 공간에 넣는다`() =
        runBlocking {
            databases.open(owner)
            val failures = mutableListOf<String>()
            for (scenario in SampleScenario.entries) {
                val result = runCatching { withTimeout(30_000) { session.seed(scenario, 42) } }
                storage.currentNamespace?.let(namespaces::add)
                result.exceptionOrNull()?.let { failures += "${scenario.name}: ${it.message}" }
            }
            assertTrue(failures.joinToString(" | "), failures.isEmpty())
        }

    @Test
    fun `샘플과 온보딩을 격리 저장하고 월요일 평가 후 운영 프로필과 시계를 복원한다`() =
        runBlocking {
            withTimeout(30_000) {
                databases.open(owner)
                assertTrue(profiles.patch(ProfilePatch(birthYear = Patch.Set(1990))) is DomainResult.Success)
                val original = databases.require().userProfileDao().get(owner.toString())
                val originalOutbox = databases.require().outboxDao().listAll()
                session.seed(SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS, 42)
                namespaces += requireNotNull(storage.currentNamespace)
                assertTrue(storage.transmissionBlocked())
                assertTrue(onboarding.observeCompleted().first())
                val seeded = plans.observe().first()
                assertEquals(StageReadiness.READY, seeded.readiness)
                assertEquals(2, seeded.completedRuns)
                assertEquals(6, seeded.currentStageNumber)
                assertNotNull(databases.require().onboardingProgressDao().get(owner.toString()))
                session.nextMonday()
                val next = plans.observe().first()
                assertEquals(0, next.completedRuns)
                assertEquals(seeded.currentStageNumber, next.currentStageNumber)
                assertNotEquals(seeded.weekStart, next.weekStart)
                val instant = clock.now()
                session.changeZone(ZoneId.of("America/Los_Angeles"))
                assertEquals(instant, clock.now())
                session.end()
                assertFalse(storage.transmissionBlocked())
                assertEquals(original, databases.require().userProfileDao().get(owner.toString()))
                assertEquals(originalOutbox, databases.require().outboxDao().listAll())
                assertNull(databases.require().onboardingProgressDao().get(owner.toString()))
                assertEquals(real.now(), clock.now())
                assertEquals(real.zoneId(), clock.zoneId())
            }
        }

    @Test
    fun `로그인 없는 저장과 다른 테스트 공간 탈취를 거절하고 종료도 남의 공간을 유지한다`() =
        runBlocking {
            assertTrue(runCatching { session.seed(SampleScenario.STAGE_WEEK_3X_FRESH, 42) }.isFailure)
            assertFalse(storage.transmissionBlocked())
            assertEquals(real.now(), clock.now())
            databases.open(owner)
            storage.enter("existing-015", fresh = true)
            namespaces += "existing-015"
            val existing = databases.current.value
            assertTrue(runCatching { session.seed(SampleScenario.STAGE_WEEK_3X_FRESH, 42) }.isFailure)
            session.end()
            assertEquals(existing, databases.current.value)
            assertTrue(storage.transmissionBlocked())
            assertFalse(session.ready.value)
            assertEquals(real.now(), clock.now())
        }

    @Test
    fun `샘플 준비 중 실패하면 고정 시각과 테스트 공간을 복원한다`() =
        runBlocking {
            databases.open(owner)
            val original = databases.require().userProfileDao().get(owner.toString())
            failRead = true
            assertTrue(runCatching { session.seed(SampleScenario.STAGE_WEEK_3X_FRESH, 42) }.isFailure)
            assertNull(storage.currentNamespace)
            assertFalse(storage.transmissionBlocked())
            assertFalse(session.ready.value)
            assertEquals(original, databases.require().userProfileDao().get(owner.toString()))
            assertEquals(real.now(), clock.now())
        }

    // 012 T077: quickstart 연속 기록 행을 실기기에서 볼 샘플이 주입 직후(기준 월요일 2026-10-19 09:00 KST) 각 행 조건을 만족한다.
    @Test
    fun `연속 기록 샘플 3·3·2회는 이번 주 월요일에 연속 0주 최고 2주다`() =
        streakSample(SampleScenario.STAGE_STREAK_BROKEN_3_3_2) { _, result ->
            assertEquals(0, result.current)
            assertEquals(2, result.best)
            assertEquals(listOf(3, 3, 2, 0), result.weeks.map { it.completedCount })
            assertEquals(listOf(true, true, false, null), result.weeks.map { it.success })
        }

    @Test
    fun `연속 기록 샘플 4주 연속에 이번 주 2회는 연속 4주이고 주가 끝나면 0주 최고 4주다`() =
        streakSample(SampleScenario.STAGE_STREAK_4_WEEKS_THIS_WEEK_2) { sample, result ->
            assertEquals(4, result.current)
            assertEquals(4, result.best)
            assertEquals(2, result.weeks.last().completedCount)
            // quickstart 18: 일요일 23:50에 시작해 월요일에 끝난 run도 지난주 세 번째로 센다.
            val lastWeek = result.weeks.single { it.weekStart == BASELINE_WEEK.minusWeeks(1) }
            assertEquals(3, lastWeek.completedCount)
            val crossing = stored(sample.runs.filter { it.start.belongingWeek == lastWeek.weekStart }.maxBy { it.startedAt })
            assertEquals(LocalDate.parse("2026-10-18"), crossing.startedAt.atZone(SEOUL).toLocalDate())
            assertEquals(LocalDate.parse("2026-10-19"), crossing.endedAt!!.atZone(SEOUL).toLocalDate())
            assertEquals(StreakWeekState.EVALUATED, lastWeek.state)

            session.nextMonday()
            val next = evaluator.evaluate(databases.require(), owner)
            assertEquals(0, next.current)
            assertEquals(4, next.best)
        }

    @Test
    fun `연속 기록 샘플 이번 주 세 번째가 도전 미통과여도 연속 5주이고 다음 주에도 6이 되지 않는다`() =
        streakSample(SampleScenario.STAGE_STREAK_5TH_WEEK_DONE) { sample, result ->
            assertEquals(5, result.current)
            assertEquals(5, result.best)
            assertEquals(true, result.weeks.last().success)
            val state = requireNotNull(databases.require().streakDao().state(owner.toString()))
            assertEquals(3, state.thisWeekCompleted)
            assertNull(state.goalCardShownWeek)
            val challenge = stored(sample.runs.single { it.kind == RunKind.CHALLENGE })
            assertEquals(JudgementStatus.FAILED, challenge.judgement.status)
            assertEquals(true, challenge.judgement.stageRunRecognized)

            session.nextMonday()
            val next = evaluator.evaluate(databases.require(), owner)
            assertEquals(5, next.current)
            assertEquals(5, next.best)
        }

    @Test
    fun `연속 기록 샘플 3주 동안 기록이 없으면 연속 0주 최고 2주이고 다시 판정해도 같다`() =
        streakSample(SampleScenario.STAGE_STREAK_GAP_3_WEEKS) { _, result ->
            assertEquals(0, result.current)
            assertEquals(2, result.best)
            assertEquals(listOf(true, true, false, false, false, null), result.weeks.map { it.success })
            val again = evaluator.evaluate(databases.require(), owner)
            assertEquals(result.weeks, again.weeks)
            assertEquals(0, again.current)
        }

    @Test
    fun `연속 기록 샘플 사다리 교체 주가 끼어도 이전 주 결과와 최고 기록이 그대로다`() =
        streakSample(SampleScenario.STAGE_STREAK_LADDER_REPLACED) { _, result ->
            assertEquals(2, result.current)
            assertEquals(2, result.best)
            assertEquals(listOf(true, true, null), result.weeks.map { it.success })
            assertEquals(2, result.weeks.last().completedCount)
            assertEquals(
                1,
                databases
                    .require()
                    .stageDao()
                    .observeHistory(owner.toString())
                    .first()
                    .size,
            )
        }

    private fun streakSample(
        scenario: SampleScenario,
        check: suspend (sample: SampleBundle, result: StreakResult) -> Unit,
    ) = runBlocking {
        withTimeout(30_000) {
            databases.open(owner)
            session.seed(scenario, 42)
            namespaces += requireNotNull(storage.currentNamespace)
            // 주입과 같은 시계·seed·소유자라 같은 id의 표본이다.
            val sample = SampleRunGenerator.generate(scenario, 42, clock, owner)
            // 홈·011 화면이 열릴 때 판정을 다시 돌리는 것과 같다.
            val result = evaluator.evaluate(databases.require(), owner)
            assertEquals(BASELINE_WEEK, result.thisWeekStart)
            check(sample, result)
        }
    }

    private suspend fun stored(run: RunRecord): RunRecord =
        requireNotNull(databases.require().runDao().getAggregate(run.id.toString())).toDomain()

    private fun <T> noNetwork(type: Class<T>): T =
        checkNotNull(
            type.cast(
                Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ -> error("네트워크 호출 금지: ${method.name}") },
            ),
        )

    private companion object {
        val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
        val BASELINE_WEEK: LocalDate = LocalDate.parse("2026-10-19")
    }

    /** 운영 코드의 파일별 Room 열기·닫기·복원을 유지하고 테스트 파일 위치만 짧게 바꾼다. */
    private class DatabaseContext(
        base: Context,
        private val directory: File,
    ) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this

        /** 이 테스트에서 연 DB 파일 이름. 열자마자 기록해 seed가 실패해도 tearDown에서 지운다. */
        val opened: MutableSet<String> = ConcurrentHashMap.newKeySet()

        override fun getDatabasePath(name: String): File {
            opened += name
            return File(directory, name)
        }

        override fun openOrCreateDatabase(
            name: String,
            mode: Int,
            factory: SQLiteDatabase.CursorFactory?,
        ): SQLiteDatabase = openOrCreateDatabase(name, mode, factory, null)

        override fun openOrCreateDatabase(
            name: String,
            mode: Int,
            factory: SQLiteDatabase.CursorFactory?,
            errorHandler: DatabaseErrorHandler?,
        ): SQLiteDatabase =
            SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).absolutePath, factory, errorHandler).also { database ->
                if (mode and MODE_ENABLE_WRITE_AHEAD_LOGGING != 0) database.enableWriteAheadLogging()
            }

        override fun deleteDatabase(name: String): Boolean = SQLiteDatabase.deleteDatabase(getDatabasePath(name))
    }
}
