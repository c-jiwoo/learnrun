package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.engagement.XpAwardStore
import com.learnrun.core.data.engagement.XpAwardWriter
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.RunFinalizedHook
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.AssessmentRunSpec
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

// S15P31E104-495: 측정 결과를 저장한 트랜잭션 안에서 012 hook을 불러 첫 측정 XP(012 FR-001·FR-002, T021)를 남긴다.
// 004 판정 확정은 측정 결과 저장보다 먼저 끝나 그때는 measurement=null이라 XP가 생기지 않는다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AssessmentXpAwardTest {
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(95)
    private val calls = mutableListOf<Pair<RunRecord, MeasurementResult?>>()
    private val recorder = RunFinalizedHook { _: LearnRunDatabase, run, measurement -> calls += run to measurement }
    private lateinit var account: TestAccount
    private lateinit var repository: AssessmentRepositoryImpl

    @Before
    fun setUp() {
        account = TestAccount.open()
        runBlocking {
            account.db.userProfileDao().upsert(
                UserProfile
                    .initial(account.userId)
                    .copy(axis = Axis.DURATION, goal = Goal(Axis.DURATION, durationMs = 30 * MIN), weeklyFrequency = 3)
                    .toEntity(null, null),
            )
        }
        val outbox = OutboxWriter(ids)
        val stages = StageRepositoryImpl(account.databases, outbox, clock, StageRuleEngineImpl())
        val xp = XpAwardWriter(XpAwardStore(), ids, clock)
        repository =
            AssessmentRepositoryImpl(
                account.databases,
                outbox,
                ids,
                stages,
                DefaultJourneyRules(),
                finalizedHooks = setOf(xp, recorder),
            )
    }

    @After
    fun tearDown() = account.close()

    private suspend fun insertRun(
        spec: AssessmentRunSpec,
        seed: Long,
    ): RunRecord {
        val run = AssessmentFixtures.run(spec, seed, clock, account.userId)
        account.db.runDao().upsertAggregate(run.toAggregate())
        return run
    }

    @Test
    fun `첫 유효 측정을 저장하면 측정 결과와 함께 XP 10 임시 행이 생기고 다시 저장해도 늘지 않는다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec, seed = 1)

            assertTrue(repository.saveValid(run.id, perceivedExertion = 3) is DomainResult.Success)
            assertTrue(repository.saveValid(run.id, perceivedExertion = 3) is DomainResult.Success)

            val row = account.db.xpAwardDao().byRun(account.userId.toString(), run.id.toString())
            assertNotNull(row)
            assertEquals(10, row!!.amount)
            assertEquals(1, calls.size)
            assertEquals(run.id, calls.single().first.id)
            assertEquals(run.id, calls.single().second?.runId)
        }

    @Test
    fun `무효 측정을 저장해도 측정 결과를 넘겨 hook을 한 번 부른다`() =
        runTest {
            val run = insertRun(AssessmentFixtures.US3_INVALID.first().spec, seed = 2)

            assertTrue(repository.saveInvalid(run.id) is DomainResult.Success)
            assertTrue(repository.saveInvalid(run.id) is DomainResult.Success)

            assertEquals(1, calls.size)
            val measurement = calls.single().second
            assertNotNull(measurement)
            assertEquals(false, measurement!!.valid)
        }

    private companion object {
        const val MIN = 60_000L
    }
}
