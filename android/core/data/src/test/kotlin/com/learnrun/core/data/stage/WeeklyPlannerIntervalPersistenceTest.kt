package com.learnrun.core.data.stage

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeeklyPlannerIntervalPersistenceTest {
    private lateinit var account: TestAccount
    private lateinit var sample: SampleBundle
    private val clock = FixedClock(RunFixtures.START.plusSeconds(7_200), RunFixtures.SEOUL)
    private val engine = StageRuleEngineImpl()
    private val ids = SeededIdGenerator(61)
    private val slots = listOf(RunSlotKind.MAINTENANCE, RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE)

    @Before
    fun setUp() {
        account = TestAccount.open()
        sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 61, clock, account.userId)
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `인터벌 선택과 취소는 저장된 기본 배치를 바꾸지 않고 완료 수만 다음 종류를 정한다`() =
        runTest {
            account.db.withTransaction {
                account.db.userProfileDao().upsert(sample.profile.toEntity(null, null))
                account.db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
                account.db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
                sample.stageLadders.forEach { account.db.stageLadderDao().insert(it.toEntity()) }
                sample.weeklyRunGuides.forEach { account.db.weeklyRunGuideDao().merge(it.toEntity()) }
                account.db.stageDao().upsertStage(checkNotNull(sample.stageState).toEntity())
            }
            val initialGuide = sample.weeklyRunGuides.single()
            val week = initialGuide.weekStart
            val guides = WeeklyRunGuideRepositoryImpl(account.databases)
            val nextKind = NextRunKindReaderImpl(account.databases)
            val repository = StageRepositoryImpl(account.databases, OutboxWriter(ids), clock, engine, ids)
            val reader = todayReader()

            reader.observe().test {
                for (completed in 0..4) {
                    val plan = awaitItem()
                    val expectedKind = if (completed == 2) RunSlotKind.CHALLENGE else RunSlotKind.MAINTENANCE
                    assertEquals(StageReadiness.READY, plan.readiness)
                    assertEquals(5, plan.currentStageNumber)
                    assertEquals(3, plan.weeklyFrequency)
                    assertEquals(completed, plan.completedRuns)
                    assertEquals(completed + 1, plan.nextSlotIndex)
                    assertEquals(expectedKind, plan.defaultKind)
                    assertEquals(RunSelection(expectedKind), plan.defaultSelection)
                    assertEquals(expectedKind.name, nextKind.nextDefaultKind(week)?.name)
                    val guide = checkNotNull(guides.observe(week).first())
                    assertEquals(slots, guide.slotKinds)
                    assertEquals(3, guide.weeklyFrequency)
                    assertEquals(completed, guide.completedRuns)
                    assertEquals((1..completed).map { RunFixtures.runId(610 + it) }.toSet(), guide.recognizedRunIds)
                    val state = account.db.stageDao().getStage(account.userId.toString())

                    // T062의 선택 해석 없이 시작 전 로컬 의도만 바꾼다. 도전 기본 회차도 유지로 바꾼 뒤 인터벌을 고른다.
                    var selection = checkNotNull(plan.defaultSelection)
                    for (kind in listOf(RunSlotKind.MAINTENANCE, RunSlotKind.INTERVAL, RunSlotKind.MAINTENANCE)) {
                        selection = selection.copy(kind = kind)
                        assertEquals(kind, selection.kind)
                        assertEquals(plan, reader.observe().first())
                        assertEquals(plan, todayReader().observe().first().copy(version = plan.version))
                        assertEquals(guide, guides.observe(week).first())
                        assertEquals(state, account.db.stageDao().getStage(account.userId.toString()))
                        assertEquals(expectedKind.name, nextKind.nextDefaultKind(week)?.name)
                    }
                    if (completed == 4) break

                    val base = RunFixtures.fullIntervalRun(RunFixtures.runId(611 + completed))
                    val maintenance = checkNotNull(plan.maintenance)
                    val run =
                        base.copy(
                            userId = account.userId,
                            start =
                                base.start.copy(
                                    axis = maintenance.axis,
                                    targetDistanceMeters = maintenance.targetDistanceMeters,
                                    ladderId = maintenance.ladderId,
                                    currentStageNumber = maintenance.currentStageNumber,
                                    selectedStageNumber = maintenance.selectedStageNumber,
                                    targetPace = maintenance.paceRange,
                                ),
                            goalSnapshot =
                                base.goalSnapshot.copy(
                                    goal = maintenance.goal,
                                    ladderId = maintenance.ladderId,
                                    stageNumber = maintenance.selectedStageNumber,
                                ),
                            tracking = base.tracking.copy(completed = true),
                            report = null,
                            judgement = Judgement.initial(),
                        )
                    account.db.runDao().upsertAggregate(run.toAggregate())
                    assertTrue(
                        repository.finalizeJudgement(run.id, StageDecision(Judgement.initial(), stageState = null)) is DomainResult.Success,
                    )
                    assertEquals(
                        Judgement(JudgementStatus.NOT_APPLICABLE, clock.now(), false, true),
                        account.db
                            .runDao()
                            .getAggregate(run.id.toString())!!
                            .toDomain()
                            .judgement,
                    )
                }
                cancelAndIgnoreRemainingEvents()
            }
        }

    private fun todayReader() =
        ObserveTodayRunPlan(
            account.databases,
            clock,
            engine,
            OutboxWriter(ids),
            ClockTicker(ApplicationProvider.getApplicationContext<Context>(), clock) { awaitCancellation() },
        )
}
