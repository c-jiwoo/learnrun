package com.learnrun.core.data.assessment

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.engagement.room.StreakStateEntity
import com.learnrun.core.data.engagement.room.XpAwardEntity
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.engagement.XpAwardSource
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.fixtures.assessment.AssessmentFixtures
import com.learnrun.core.fixtures.assessment.AssessmentRunSpec
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate

// T108: 재측정 "새 여정 시작"은 지금 여정을 끝내고 단계 1인 새 여정을 만들 뿐, 이전 run·스테이지 사다리·측정 이력과
// 012 XP·연속 기록은 그대로 둔다(FR-020). 단계 번호는 이어 붙이지 않고 1부터 다시 시작한다(1.6.0).
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReassessmentPreservesHistoryTest {
    private val clock = FixedClock(Instant.parse("2026-10-20T03:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(108)
    private lateinit var account: TestAccount
    private lateinit var stages: StageRepositoryImpl
    private lateinit var repository: AssessmentRepositoryImpl
    private lateinit var firstRun: RunRecord

    @Before
    fun setUp() {
        account = TestAccount.open()
        runBlocking {
            account.db.userProfileDao().upsert(
                UserProfile
                    .initial(account.userId)
                    .copy(axis = Axis.DURATION, goal = Goal(Axis.DURATION, durationMs = 30 * 60_000L), weeklyFrequency = 3)
                    .toEntity(null, null),
            )
        }
        val outbox = OutboxWriter(ids)
        stages = StageRepositoryImpl(account.databases, outbox, clock, StageRuleEngineImpl())
        repository =
            AssessmentRepositoryImpl(
                account.databases,
                outbox,
                ids,
                stages,
                DefaultJourneyRules(),
                reassessmentJourneys = stages,
                profiles = ProfileRepositoryImpl(account.databases, outbox, clock, ids),
            )
        runBlocking {
            firstRun = insertRun(AssessmentFixtures.USER_12MIN.spec, seed = 1)
            val first = repository.saveValid(firstRun.id, perceivedExertion = 3).getOrNull()!!
            assertEquals(DomainResult.Success(Unit), repository.start(first.id))
            seedEngagement()
        }
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `새 여정을 시작해도 이전 기록·사다리·측정 이력과 XP·연속 기록은 그대로다`() =
        runTest {
            val owner = account.userId.toString()
            val before = stages.observe().first()!!
            val measurementsBefore =
                account.db
                    .stageDao()
                    .observeMeasurements(owner)
                    .first()
                    .map { it.id }
            val xpBefore =
                account.db
                    .xpAwardDao()
                    .observeTotal(owner)
                    .first()
            val streakBefore = account.db.streakDao().state(owner)

            val proposal =
                repository
                    .saveValid(
                        insertRun(AssessmentFixtures.REASSESS_BELOW_FIRST.spec, seed = 2).id,
                        perceivedExertion = 3,
                    ).getOrNull()!!
            assertEquals(DomainResult.Success(Unit), repository.start(proposal.id))

            val after = stages.observe().first()!!
            assertEquals(1, after.currentStageNumber)
            // 이전 run과 사다리, 측정 이력은 지우지 않는다. 재측정 결과 하나만 더해진다.
            assertNotNull(account.db.runDao().getAggregate(firstRun.id.toString()))
            assertNotNull(account.db.stageLadderDao().get(before.ladderId.toString()))
            assertEquals(
                measurementsBefore + proposal.measurementId.toString(),
                account.db
                    .stageDao()
                    .observeMeasurements(owner)
                    .first()
                    .map { it.id },
            )
            // 지금 여정은 재측정으로 끝나고 교체 이력이 남는다.
            val ended = account.db.journeyDao().getJourney(requireNotNull(before.journeyId).toString())!!
            assertEquals(JourneyEndReason.REASSESSMENT, ended.endReason)
            val history =
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
            assertEquals(LadderReplacementReason.REASSESSMENT, history.last().reason)
            // 012 XP·연속 기록은 건드리지 않는다.
            assertEquals(
                xpBefore,
                account.db
                    .xpAwardDao()
                    .observeTotal(owner)
                    .first(),
            )
            assertEquals(streakBefore, account.db.streakDao().state(owner))
        }

    private suspend fun insertRun(
        spec: AssessmentRunSpec,
        seed: Long,
    ): RunRecord {
        val run = AssessmentFixtures.run(spec, seed, clock, account.userId)
        account.db.runDao().upsertAggregate(run.toAggregate())
        return run
    }

    // 첫 측정 run의 XP와 2주 연속 기록을 미리 넣어 둔다.
    private suspend fun seedEngagement() {
        val owner = account.userId.toString()
        account.db.xpAwardDao().upsert(
            XpAwardEntity(
                id = "xp-1",
                userId = owner,
                runId = firstRun.id.toString(),
                runKind = RunKind.ASSESSMENT,
                lines = "[]",
                amount = 20,
                belongingWeek = LocalDate.parse("2026-10-12"),
                ruleVersion = "test",
                earnedAt = Instant.parse("2026-10-13T00:00:00Z"),
                source = XpAwardSource.CONFIRMED,
                revision = null,
                updatedAt = null,
            ),
        )
        account.db.streakDao().upsertState(
            StreakStateEntity(
                userId = owner,
                currentStreak = 2,
                bestStreak = 3,
                lastEvaluatedWeek = LocalDate.parse("2026-10-12"),
                lastSuccessWeek = LocalDate.parse("2026-10-12"),
                thisWeekStart = LocalDate.parse("2026-10-19"),
                thisWeekCompleted = 1,
                thisWeekFrequency = 3,
                goalCardShownWeek = null,
                computedAt = Instant.parse("2026-10-19T00:00:00Z"),
                bestPending = false,
            ),
        )
    }
}
