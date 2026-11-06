package com.learnrun.core.data.debug

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.ProfileRepositoryImpl
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.ClockTicker
import com.learnrun.core.data.stage.WeeklyRunGuideRepositoryImpl
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.port.RunQuery
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.fixtures.SampleRepositories
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

// debug 샘플 주입이 Room repository에서도 모든 시나리오를 넣을 수 있는지 본다.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoomFoundationSeedWriterTest {
    @Test
    fun `주중 목표 변경 샘플을 Room에 넣고 반복 조회해도 사다리 이력과 이전 기록을 보존한다`() =
        runTest {
            val account = TestAccount.open()
            try {
                val clock = FixedClock(Instant.parse("2026-10-21T03:00:00Z"), RunFixtures.SEOUL)
                val ids = SeededIdGenerator(75)
                val outbox = OutboxWriter(ids)
                val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_GOAL_CHANGE_IMMEDIATE, 11, clock, account.userId)
                val repositories = repositories(account, outbox, clock, ids)
                assertTrue("${bundle.validate()}", bundle.validate() is DomainResult.Success)

                val result = bundle.seedInto(repositories)

                assertTrue("$result", result is DomainResult.Success)
                val owner = account.userId.toString()
                val ladders =
                    account.db
                        .stageLadderDao()
                        .list(owner)
                        .map { it.toDomain() }
                        .associateBy { it.id }
                val history =
                    account.db
                        .stageDao()
                        .observeHistory(owner)
                        .first()
                        .map { it.toDomain() }
                val runs =
                    repositories.run
                        .observePage(RunQuery(limit = 100))
                        .first()
                        .associateBy { it.id }
                val guide = requireNotNull(account.db.weeklyRunGuideDao().get(owner, bundle.stageState!!.belongingWeek)).toDomain()
                val profile = requireNotNull(account.db.userProfileDao().get(owner)).toDomain()
                val reservations = repositories.stage.observeReservations().first()
                val measurements =
                    account.db
                        .stageDao()
                        .observeMeasurements(owner)
                        .first()
                val outboxBeforeRead = account.outbox()
                assertEquals(2, ladders.size)
                assertEquals(bundle.stageLadders.associateBy { it.id }, ladders)
                assertEquals(bundle.ladderReplacements, history)
                val old = ladders.values.single { it.source == LadderSource.FIRST_ASSESSMENT }
                val next = ladders.values.single { it.source == LadderSource.GOAL_CHANGE }
                val replacement = history.single()
                val challenge = runs.values.single { it.kind == RunKind.CHALLENGE }
                assertNotEquals(old.id, next.id)
                assertEquals(Axis.DURATION, old.axis)
                assertEquals(JourneyKind.EXTEND, old.kind)
                assertEquals(Axis.DISTANCE, profile.axis)
                assertEquals(JourneyKind.REDUCE, next.kind)
                assertEquals(AppliedProfileGoal.forJourney(requireNotNull(ProfileStageTarget.of(profile))), next.appliedProfileGoal)
                assertEquals(challenge.id, next.basisRunId)
                assertEquals(30L * 60_000, challenge.tracking.movingMs)
                assertEquals(4_350.0, challenge.tracking.distanceMeters, 0.0)
                assertEquals(LadderReplacementReason.GOAL_CHANGE, replacement.reason)
                assertEquals(old.id, replacement.previousLadderId)
                assertEquals(next.id, replacement.newLadderId)
                assertEquals(6, replacement.previousLastStageNumber)
                assertEquals(1, replacement.newStartStageNumber)
                assertEquals(old.journeyId, replacement.previousJourneyId)
                assertEquals(next.journeyId, replacement.newJourneyId)
                assertEquals(challenge.id, replacement.referenceRunId)
                assertNotNull(replacement.profileChangeId)
                assertEquals(next.profileChangeId, replacement.profileChangeId)
                assertNull(replacement.goalChangeReservationId)
                assertNull(next.goalChangeReservationId)
                assertTrue(
                    account.db
                        .goalChangeReservationDao()
                        .listAll(owner)
                        .isEmpty(),
                )
                assertEquals(bundle.runs.map { it.id }.toSet(), runs.keys)
                bundle.runs.forEach { original ->
                    val stored = runs.getValue(original.id)
                    assertEquals(original.start, stored.start)
                    assertEquals(original.goalSnapshot, stored.goalSnapshot)
                }
                assertEquals(bundle.weeklyRunGuides.single(), guide)
                assertEquals(WeekCalendar.weekOf(clock.now(), clock.zoneId()), guide.weekStart)
                assertEquals(Axis.DURATION, guide.axis)
                assertEquals(3, guide.weeklyFrequency)
                assertEquals(2, guide.completedRuns)
                assertEquals(listOf(RunSlotKind.MAINTENANCE, RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE), guide.slotKinds)

                val reader =
                    ObserveTodayRunPlan(
                        account.databases,
                        clock,
                        StageRuleEngineImpl(),
                        outbox,
                        ClockTicker(ApplicationProvider.getApplicationContext<Context>(), clock) { awaitCancellation() },
                    )
                val plan = reader().first()
                assertEquals(StageReadiness.READY, plan.readiness)
                assertEquals(Axis.DISTANCE, plan.axis)
                assertEquals(next.id, plan.ladderId)
                assertEquals(1, plan.currentStageNumber)
                val maintenance = requireNotNull(plan.maintenance)
                // 5km를 쉬지 않고 달린 기록이 없어 30분 4.35km의 VDOT 환산 34:43 ÷ 0.9 = 38:35다(FR-042).
                assertEquals(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 38L * 60_000 + 35_000), maintenance.goal)
                assertEquals(next.firstPaceRange, maintenance.paceRange)
                assertEquals(guide.weekStart, plan.weekStart)
                assertEquals(3, plan.weeklyFrequency)
                assertEquals(2, plan.completedRuns)
                assertEquals(RunSlotKind.CHALLENGE, plan.defaultKind)

                // 실제 Room 소비자가 재구독해도 이미 적용한 프로필 목표를 새 변경으로 해석하지 않는다.
                repeat(3) {
                    assertEquals(plan, reader().first())
                    assertEquals(
                        ladders,
                        account.db
                            .stageLadderDao()
                            .list(owner)
                            .map { it.toDomain() }
                            .associateBy { it.id },
                    )
                    assertEquals(
                        history,
                        account.db
                            .stageDao()
                            .observeHistory(owner)
                            .first()
                            .map { it.toDomain() },
                    )
                    assertEquals(bundle.stageState, repositories.stage.observe().first())
                    assertEquals(
                        runs,
                        repositories.run
                            .observePage(RunQuery(limit = 100))
                            .first()
                            .associateBy { it.id },
                    )
                    assertEquals(
                        guide,
                        account.db
                            .weeklyRunGuideDao()
                            .get(owner, guide.weekStart)!!
                            .toDomain(),
                    )
                    assertEquals(
                        profile,
                        account.db
                            .userProfileDao()
                            .get(owner)!!
                            .toDomain(),
                    )
                    assertEquals(reservations, repositories.stage.observeReservations().first())
                    assertEquals(
                        measurements,
                        account.db
                            .stageDao()
                            .observeMeasurements(owner)
                            .first(),
                    )
                    assertTrue(
                        account.db
                            .goalChangeReservationDao()
                            .listAll(owner)
                            .isEmpty(),
                    )
                    assertEquals(outboxBeforeRead, account.outbox())
                }
            } finally {
                account.close()
            }
        }

    @Test
    fun `새 주 샘플 주입 뒤 Room에 5단계 사다리와 0대3 안내가 남는다`() =
        runTest {
            val account = TestAccount.open()
            try {
                val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
                val ids = SeededIdGenerator(5)
                val outbox = OutboxWriter(ids)
                val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 11, clock, account.userId)
                val repositories = repositories(account, outbox, clock, ids)

                val result = bundle.seedInto(repositories)

                assertTrue("$result", result is DomainResult.Success)
                val state = requireNotNull(repositories.stage.observe().first())
                val ladder =
                    account.db
                        .stageLadderDao()
                        .get(state.ladderId.toString())!!
                        .toDomain()
                val guide = requireNotNull(WeeklyRunGuideRepositoryImpl(account.databases).observeWeeklyGuide(state.belongingWeek).first())
                assertEquals(bundle.stageLadders.single(), ladder)
                assertEquals(bundle.weeklyRunGuides.single(), guide)
                assertEquals(5, state.currentStageNumber)
                assertEquals(LadderCalculator().stepAt(ladder, 5)!!.maintenanceGoal, state.maintenanceGoal)
                assertEquals(WeekCalendar.weekOf(clock.now(), clock.zoneId()), guide.weekStart)
                assertEquals(0, state.weeklyCompletedRuns)
                assertEquals(0, guide.completedRuns)
                assertEquals(3, guide.weeklyFrequency)
                assertEquals(listOf(RunSlotKind.MAINTENANCE, RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE), guide.slotKinds)

                // 같은 기반 상태 재주입은 사다리를 중복 생성하거나 다른 계정으로 쓰지 않는다.
                val writer = RoomFoundationSeedWriter(account.databases, outbox)
                writer.putStage(
                    bundle.stageState,
                    bundle.ladderReservations,
                    bundle.ladderReplacements,
                    bundle.stageLadders,
                    bundle.weeklyRunGuides,
                )
                assertEquals(
                    1,
                    account.db
                        .stageLadderDao()
                        .list(account.userId.toString())
                        .size,
                )
                assertEquals(
                    guide,
                    account.db
                        .weeklyRunGuideDao()
                        .get(account.userId.toString(), guide.weekStart)!!
                        .toDomain(),
                )
                assertNull(account.db.weeklyRunGuideDao().get(Id(java.util.UUID.randomUUID()).toString(), guide.weekStart))
            } finally {
                account.close()
            }
        }

    @Test
    fun `안내 저장에 실패하면 같은 트랜잭션의 사다리와 stage도 되돌린다`() =
        runTest {
            val account = TestAccount.open()
            try {
                val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
                val ids = SeededIdGenerator(5)
                val outbox = OutboxWriter(ids)
                val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 11, clock, account.userId)
                val repositories = repositories(account, outbox, clock, ids)
                bundle.measurements.forEach { repositories.stage.saveAssessment(it) }
                val before = account.outbox()
                account.failOn("weekly_run_guides")

                val failure =
                    runCatching {
                        RoomFoundationSeedWriter(account.databases, outbox).putStage(
                            bundle.stageState,
                            bundle.ladderReservations,
                            bundle.ladderReplacements,
                            bundle.stageLadders,
                            bundle.weeklyRunGuides,
                        )
                    }.exceptionOrNull()

                assertNotNull(failure)
                assertNull(repositories.stage.observe().first())
                assertTrue(
                    repositories.stage
                        .observeReservations()
                        .first()
                        .isEmpty(),
                )
                assertTrue(
                    account.db
                        .stageLadderDao()
                        .list(account.userId.toString())
                        .isEmpty(),
                )
                assertNull(account.db.weeklyRunGuideDao().get(account.userId.toString(), bundle.weeklyRunGuides.single().weekStart))
                assertEquals(before, account.outbox())
            } finally {
                account.close()
            }
        }

    @Test
    fun `다른 계정의 사다리와 주간 안내는 열린 Room에 넣지 않는다`() =
        runTest {
            val account = TestAccount.open()
            try {
                val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
                val otherOwner = Id(java.util.UUID.randomUUID())
                assertNotEquals(account.userId, otherOwner)
                val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 11, clock, otherOwner)
                val writer = RoomFoundationSeedWriter(account.databases, OutboxWriter(SeededIdGenerator(5)))
                val failure =
                    runCatching {
                        writer.putStage(null, emptyList(), emptyList(), bundle.stageLadders, bundle.weeklyRunGuides)
                    }.exceptionOrNull()
                assertNotNull(failure)
                assertTrue(
                    account.db
                        .stageLadderDao()
                        .list(otherOwner.toString())
                        .isEmpty(),
                )
                assertNull(account.db.weeklyRunGuideDao().get(otherOwner.toString(), bundle.weeklyRunGuides.single().weekStart))
                assertTrue(account.outbox().isEmpty())
            } finally {
                account.close()
            }
        }

    private fun repositories(
        account: TestAccount,
        outbox: OutboxWriter,
        clock: Clock,
        ids: IdGenerator,
    ): SampleRepositories {
        val consents = account.consents(outbox, clock, ids)
        return SampleRepositories(
            profile = ProfileRepositoryImpl(account.databases, outbox, clock, ids),
            stage = StageRepositoryImpl(account.databases, outbox, clock, ruleEngine = null),
            run = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), consents),
            consent = consents,
            foundation = RoomFoundationSeedWriter(account.databases, outbox),
        )
    }

    @Test
    fun `모든 샘플 시나리오를 Room에 넣고 outbox를 남긴다`() =
        runTest {
            for (scenario in SampleScenario.entries) {
                val account = TestAccount.open()
                try {
                    val clock = FixedClock(RunFixtures.START, RunFixtures.SEOUL)
                    val ids = SeededIdGenerator(5)
                    val outbox = OutboxWriter(ids)
                    val bundle = SampleRunGenerator.generate(scenario, seed = 11, clock = clock, owner = account.userId)
                    val consents = account.consents(outbox, clock, ids)
                    val repositories =
                        SampleRepositories(
                            profile = ProfileRepositoryImpl(account.databases, outbox, clock, ids),
                            stage = StageRepositoryImpl(account.databases, outbox, clock, ruleEngine = null),
                            run = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), consents),
                            consent = consents,
                            foundation = RoomFoundationSeedWriter(account.databases, outbox),
                        )

                    val result = bundle.seedInto(repositories)

                    assertTrue("$scenario: $result", result is DomainResult.Success)
                    val stored = repositories.run.observePage(RunQuery(limit = 100)).first()
                    assertEquals("$scenario", bundle.runs.map { it.id }.toSet(), stored.map { it.id }.toSet())
                    assertEquals("$scenario", bundle.stageState, repositories.stage.observe().first())
                    assertTrue("$scenario", account.outbox().isNotEmpty())
                } finally {
                    account.close()
                }
            }
        }
}
