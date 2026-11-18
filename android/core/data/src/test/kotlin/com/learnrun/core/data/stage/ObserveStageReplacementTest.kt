package com.learnrun.core.data.stage

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.StageRuleCursorEntity
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.port.StartDecision
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.time.LocalDate

/**
 * T134: 오늘의 러닝 조회는 출발 준비와 같은 `StagePreparation`으로 목표 변경 여정을 적용한다(FR-042, stage-interfaces §2).
 * 재측정 교체 예약 미리보기(`pendingReplacement`)와 재선택 안내(`reselectionRequired`)는 2.0.0에서 없앴다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ObserveStageReplacementTest {
    private lateinit var account: TestAccount
    private lateinit var sample: SampleBundle
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(74)
    private val outbox = OutboxWriter(ids)
    private val engine = StageRuleEngineImpl()
    private val week = LocalDate.of(2026, 10, 19)
    private val owner get() = account.userId.toString()

    @Before
    fun setUp() {
        account = TestAccount.open()
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `같은 주 프로필 변경은 조회에서 목표 변경 여정을 한 번 적용하고 주간 안내와 달리기는 보존한다`() =
        runTest {
            seed()
            val before = account.journeyRows()
            saveProfile(sample.profile.copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0)))
            val plan = reader()().first()
            assertEquals(Axis.DISTANCE, plan.axis)
            assertEquals(1, plan.currentStageNumber)
            assertNotEquals(sample.stageState!!.ladderId, plan.ladderId)
            // 이번 주 완료 수는 새 여정에서도 그대로다(FR-034).
            assertEquals(sample.stageState!!.weeklyCompletedRuns, plan.completedRuns)
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(plan.ladderId.toString())!!
                    .toDomain()
            assertEquals(LadderSource.GOAL_CHANGE, ladder.source)
            val state =
                account.db
                    .stageDao()
                    .getStage(owner)!!
                    .toDomain()
            assertEquals(ladder.journeyId, state.journeyId)
            assertEquals(
                JourneyEndReason.GOAL_CHANGE,
                account.db
                    .journeyDao()
                    .getJourney(sample.stageState!!.journeyId.toString())!!
                    .toDomain()
                    .endReason,
            )
            val after = account.journeyRows()
            for (table in listOf("runs", "weekly_run_guides", "weekly_run_guide_runs")) {
                assertEquals(table, before.getValue(table), after.getValue(table))
            }
            // 다시 조회해도 여정·이력·outbox를 더 만들지 않는다.
            assertEquals(plan.copy(version = 0), reader()().first().copy(version = 0))
            assertEquals(after, account.journeyRows())
        }

    @Test
    fun `주간 빈도만 바꾸면 여정과 이번 주 안내를 그대로 둔다`() =
        runTest {
            seed()
            val before = account.journeyRows()
            saveProfile(sample.profile.copy(weeklyFrequency = 5))
            val plan = reader()().first()
            assertEquals(sample.stageState!!.ladderId, plan.ladderId)
            assertEquals(sample.stageState!!.currentStageNumber, plan.currentStageNumber)
            assertEquals(sample.weeklyRunGuides.single().weeklyFrequency, plan.weeklyFrequency)
            val after = account.journeyRows()
            for (table in listOf("stage_ladders", "journeys", "ladder_replacement_history", "weekly_run_guides", "outbox")) {
                assertEquals(table, before.getValue(table), after.getValue(table))
            }
        }

    @Test
    fun `기존 축 목표 예약은 만기 월요일 조회에서 여정으로 적용하고 이전 주 안내는 보존한다`() =
        runTest {
            seed()
            val change =
                GoalChangeReservation.create(
                    ids.newId(),
                    account.userId,
                    GoalChangeValue.GoalValue(sample.profile.goal!!),
                    GoalChangeValue.GoalValue(Goal(Axis.DURATION, durationMs = 2_400_000, distanceMeters = 6_000.0)),
                    clock.now().minusSeconds(3_600),
                    clock.zoneId(),
                )
            assertEquals(week.plusWeeks(1), change.effectiveOn)
            account.db.goalChangeReservationDao().upsert(change.toEntity())
            val thisWeek = reader()().first()
            assertEquals(sample.stageState!!.ladderId, thisWeek.ladderId)
            val guide = account.db.weeklyRunGuideDao().get(owner, week)

            clock.advance(Duration.ofDays(7))
            val monday = reader()().first()
            assertNotEquals(sample.stageState!!.ladderId, monday.ladderId)
            assertEquals(1, monday.currentStageNumber)
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(monday.ladderId.toString())!!
                    .toDomain()
            assertEquals(change.id, ladder.goalChangeReservationId)
            assertEquals(2_400_000L, ladder.fixedDurationMs)
            assertEquals(
                GoalChangeStatus.APPLIED,
                account.db
                    .goalChangeReservationDao()
                    .get(change.id.toString())!!
                    .status,
            )
            assertEquals(guide, account.db.weeklyRunGuideDao().get(owner, week))
        }

    @Test
    fun `남은 재측정 교체 예약은 조회에서 적용하지 않고 취소로 정리한다`() =
        runTest {
            seed()
            val reserved =
                sample.ladderReservations.single().copy(
                    id = ids.newId(),
                    boundary = ReservationBoundary.NEXT_STAGE_RUN,
                    status = LadderReservationStatus.RESERVED,
                    selectedAt = clock.now(),
                    appliedLadderId = null,
                    startStageNumber = null,
                    appliedAt = null,
                    appliedWeek = null,
                    appliedJourneyId = null,
                    journeyKind = null,
                )
            account.db.stageDao().upsertReservations(listOf(reserved.toEntity()))
            val plan = reader()().first()
            assertEquals(sample.stageState!!.ladderId, plan.ladderId)
            assertEquals(sample.stageState!!.currentStageNumber, plan.currentStageNumber)
            assertEquals(
                LadderReservationStatus.CANCELLED,
                account.db
                    .stageDao()
                    .getReservation(reserved.id.toString())!!
                    .toDomain()
                    .status,
            )
            assertEquals(
                1,
                account.db
                    .stageLadderDao()
                    .list(owner)
                    .size,
            )
            assertTrue(
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .isEmpty(),
            )
        }

    @Test
    fun `목표 변경 조회의 outbox 오류는 여정 사다리 이력과 주간 평가를 모두 롤백한다`() =
        runTest {
            seed()
            saveProfile(sample.profile.copy(axis = Axis.DISTANCE, goal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0)))
            clock.advance(Duration.ofDays(7))
            val before = account.journeyRows()
            account.failOn("outbox")
            reader()().test { assertTrue(awaitError() is android.database.sqlite.SQLiteException) }
            assertEquals(before, account.journeyRows())
            account.clearFailures("outbox")
            assertEquals(1, reader()().first().currentStageNumber)
        }

    @Test
    fun `잘못된 준비 결과는 잠금 계획이나 일부 저장값을 남기지 않는다`() =
        runTest {
            seed()
            val invalid =
                object : StageRuleEngine by engine {
                    override fun prepare(
                        state: StageState?,
                        reservations: List<LadderReservation>,
                        clock: Clock,
                        weekly: WeeklyPreparationContext,
                    ): StartDecision =
                        engine.prepare(state, reservations, clock, weekly).let {
                            it.copy(stageState = it.stageState!!.copy(weeklyCompletedRuns = -1))
                        }
                }
            val before = account.journeyRows()
            reader(invalid)().test { assertTrue(awaitError() is IllegalStateException) }
            assertEquals(before, account.journeyRows())
        }

    private fun reader(rules: StageRuleEngine = engine) =
        ObserveTodayRunPlan(
            account.databases,
            clock,
            rules,
            outbox,
            ClockTicker(ApplicationProvider.getApplicationContext<Context>(), clock) { awaitCancellation() },
        )

    private suspend fun saveProfile(profile: UserProfile) = account.db.userProfileDao().upsert(profile.toEntity(null, null))

    private suspend fun seed() {
        sample = SampleRunGenerator.generate(SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS, 74, clock, account.userId)
        account.seedJourneySample(sample)
        account.db.stageRuleCursorDao().upsert(StageRuleCursorEntity(owner, clock.now(), week, clock.zoneId()))
    }
}
