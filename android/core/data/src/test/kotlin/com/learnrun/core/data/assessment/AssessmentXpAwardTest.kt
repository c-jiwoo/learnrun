package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.engagement.XpAwardStore
import com.learnrun.core.data.engagement.XpAwardWriter
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.RunFinalizedHook
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.JourneyGoalUnreachableException
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.JourneyRules
import com.learnrun.core.domain.stage.ProfileStageTarget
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
    private lateinit var outbox: OutboxWriter
    private lateinit var stages: StageRepositoryImpl
    private lateinit var xp: XpAwardWriter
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
        outbox = OutboxWriter(ids)
        stages = StageRepositoryImpl(account.databases, outbox, clock, StageRuleEngineImpl())
        xp = XpAwardWriter(XpAwardStore(), ids, clock)
        repository = repository(DefaultJourneyRules())
    }

    private fun repository(rules: JourneyRules) =
        AssessmentRepositoryImpl(
            account.databases,
            outbox,
            ids,
            stages,
            rules,
            reassessmentJourneys = stages,
            finalizedHooks = setOf(xp, recorder),
            profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids),
        )

    // 첫 측정을 저장하고 첫 여정을 시작해 재측정할 수 있는 상태로 만든다. 첫 측정 hook 호출은 지운다.
    private suspend fun startFirstJourney() {
        val first = repository.saveValid(insertRun(AssessmentFixtures.USER_12MIN.spec, seed = 1).id, perceivedExertion = 3).getOrNull()!!
        assertEquals(DomainResult.Success(Unit), repository.start(first.id))
        calls.clear()
    }

    private suspend fun assertSingleCall(
        run: RunRecord,
        type: MeasurementType,
        expectedXp: Int? = 10,
    ) {
        assertEquals(1, calls.size)
        assertEquals(run.id, calls.single().first.id)
        val measurement = calls.single().second
        assertNotNull(measurement)
        assertEquals(run.id, measurement!!.runId)
        assertEquals(type, measurement.type)
        val award = account.db.xpAwardDao().byRun(account.userId.toString(), run.id.toString())
        assertEquals(expectedXp, award?.amount)
    }

    @After
    fun tearDown() = account.close()

    private suspend fun insertRun(
        spec: AssessmentRunSpec,
        seed: Long,
        weeksLater: Long = 0,
    ): RunRecord {
        val base = AssessmentFixtures.run(spec, seed, clock, account.userId)
        val days = weeksLater * 7
        val localDate = base.start.localDate.plusDays(days)
        val week = base.start.belongingWeek.plusDays(days)
        val run = base.copy(start = base.start.copy(localDate = localDate, belongingWeek = week))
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

    // S15P31E104-580: 측정 XP는 하루(run 시작 지역 날짜) 1회다. 무효 측정을 반복해도 그날 두 번째부터는 XP가 없다.
    @Test
    fun `같은 날 두 번째 측정은 XP를 만들지 않고 다른 날 측정은 다시 받는다`() =
        runTest {
            val first = insertRun(AssessmentFixtures.US3_INVALID.first().spec, seed = 11)
            val second = insertRun(AssessmentFixtures.US3_INVALID.first().spec, seed = 12)
            val nextWeek = insertRun(AssessmentFixtures.US3_INVALID.first().spec, seed = 13, weeksLater = 1)

            assertTrue(repository.saveInvalid(first.id) is DomainResult.Success)
            assertTrue(repository.saveInvalid(second.id) is DomainResult.Success)
            assertTrue(repository.saveInvalid(nextWeek.id) is DomainResult.Success)

            val user = account.userId.toString()
            val awards = account.db.xpAwardDao()
            assertEquals(first.start.localDate, second.start.localDate)
            assertEquals(10, awards.byRun(user, first.id.toString())?.amount)
            assertEquals(null, awards.byRun(user, second.id.toString()))
            assertEquals(10, awards.byRun(user, nextWeek.id.toString())?.amount)
        }

    // S15P31E104-588: 결과 화면 "+10 XP"는 실제 적립과 맞아야 한다. 유효 측정 XP는 체감 강도 저장 때 생기므로 저장 전에도 미리 맞춘다.
    @Test
    fun `결과 화면 값은 같은 날 다른 측정이 XP를 받았으면 이 측정에 XP가 없다고 알린다`() =
        runTest {
            val invalid = insertRun(AssessmentFixtures.US3_INVALID.first().spec, seed = 21)
            val sameDay = insertRun(AssessmentFixtures.USER_12MIN.spec, seed = 22)
            val nextWeek = insertRun(AssessmentFixtures.USER_12MIN.spec, seed = 23, weeksLater = 1)

            assertEquals(true, repository.evaluate(sameDay.id).getOrNull()?.earnsXp)
            assertTrue(repository.saveInvalid(invalid.id) is DomainResult.Success)

            // 무효 측정은 그 run 행으로, 같은 날 유효 측정은 저장 전·후 모두 하루 1회 규칙으로 본다.
            assertEquals(true, repository.evaluate(invalid.id).getOrNull()?.earnsXp)
            assertEquals(false, repository.evaluate(sameDay.id).getOrNull()?.earnsXp)
            assertTrue(repository.saveValid(sameDay.id, perceivedExertion = 3) is DomainResult.Success)
            assertEquals(false, repository.evaluate(sameDay.id).getOrNull()?.earnsXp)
            assertEquals(true, repository.evaluate(nextWeek.id).getOrNull()?.earnsXp)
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

    @Test
    fun `004가 첫 여정을 풀지 못해 측정만 남겨도 hook을 한 번 부른다`() =
        runTest {
            // 004가 중간 목표로도 30단계 안에 닿는 여정을 풀지 못하는 경우를 규칙 대역으로 만든다.
            val unsolvable =
                object : JourneyRules by DefaultJourneyRules() {
                    override fun firstJourney(
                        measurement: MeasurementResult,
                        target: ProfileStageTarget,
                    ): JourneyPreview = throw JourneyGoalUnreachableException("unreachable")
                }
            val repository = repository(unsolvable)
            val run = insertRun(AssessmentFixtures.USER_12MIN.spec, seed = 3)
            val unavailable = DomainResult.Failure(AssessmentRepositoryImpl.JOURNEY_UNAVAILABLE)

            assertEquals(unavailable, repository.saveValid(run.id, perceivedExertion = 3))
            assertEquals(unavailable, repository.saveValid(run.id, perceivedExertion = 3))

            assertSingleCall(run, MeasurementType.FIRST)
        }

    @Test
    fun `재측정 수준이 1단계 이상이면 측정 결과만 남기고 hook을 한 번 부른다`() =
        runTest {
            startFirstJourney()
            val run = insertRun(AssessmentFixtures.REASSESS_ABOVE_FIRST.spec, seed = 4)

            assertEquals(DomainResult.Success(null), repository.saveValid(run.id, perceivedExertion = 3))
            assertEquals(DomainResult.Success(null), repository.saveValid(run.id, perceivedExertion = 3))

            // 첫 측정과 같은 날 재측정이라 측정 XP 하루 1회 규칙으로 XP는 없다(S15P31E104-580).
            assertSingleCall(run, MeasurementType.REASSESSMENT, expectedXp = null)
        }

    @Test
    fun `다른 날 유효 재측정은 측정 XP 10을 받는다`() =
        runTest {
            startFirstJourney()
            val run = insertRun(AssessmentFixtures.REASSESS_ABOVE_FIRST.spec, seed = 6, weeksLater = 1)

            assertEquals(DomainResult.Success(null), repository.saveValid(run.id, perceivedExertion = 3))

            assertSingleCall(run, MeasurementType.REASSESSMENT)
        }

    @Test
    fun `재측정 수준이 1단계보다 낮아 새 여정을 제안해도 hook을 한 번 부른다`() =
        runTest {
            startFirstJourney()
            val run = insertRun(AssessmentFixtures.REASSESS_BELOW_FIRST.spec, seed = 5)

            val proposal = repository.saveValid(run.id, perceivedExertion = 3).getOrNull()
            assertNotNull(proposal)
            assertEquals(DomainResult.Success(proposal), repository.saveValid(run.id, perceivedExertion = 3))

            // 첫 측정과 같은 날 재측정이라 측정 XP 하루 1회 규칙으로 XP는 없다(S15P31E104-580).
            assertSingleCall(run, MeasurementType.REASSESSMENT, expectedXp = null)
        }

    private companion object {
        const val MIN = 60_000L
    }
}
