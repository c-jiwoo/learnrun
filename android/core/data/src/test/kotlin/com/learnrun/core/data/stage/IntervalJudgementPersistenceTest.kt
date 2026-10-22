package com.learnrun.core.data.stage

import androidx.room.withTransaction
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.interval.IntervalSamples
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IntervalJudgementPersistenceTest {
    private lateinit var account: TestAccount
    private lateinit var sample: SampleBundle
    private lateinit var repository: StageRepositoryImpl
    private val clock = FixedClock(IntervalSamples.STARTED_AT.plusSeconds(7_200), IntervalSamples.ZONE)
    private val engine = StageRuleEngineImpl()
    private val ids = SeededIdGenerator(63)

    @Before
    fun setUp() {
        account = TestAccount.open()
        repository = StageRepositoryImpl(account.databases, OutboxWriter(ids), clock, engine, ids)
        sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 63, clock, account.userId)
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `현재 007 완료 표본은 전역 검증을 통과하고 완료와 미완료를 그대로 저장한다`() =
        runTest {
            seed()
            for (completed in listOf(false, true)) {
                val run = intervalRun(if (completed) IntervalSamples.completed(seed = 633) else IntervalSamples.unfinished(seed = 634))
                assertEquals(completed, run.tracking.completed)
                assertEquals(completed, run.tracking.intervalSummary?.completed)
                store(run)
                assertFinalizesOnce(run, completed, backgroundScope)
            }
        }

    @Test
    fun `007 완료값은 반대인 요약보다 우선하고 판정과 완료 수는 한 번만 저장한다`() =
        runTest {
            seed()
            for (completed in listOf(false, true)) {
                val base = intervalRun(if (completed) IntervalSamples.completed(seed = 633) else IntervalSamples.unfinished(seed = 634))
                val run =
                    base.copy(
                        tracking = base.tracking.copy(intervalSummary = base.tracking.intervalSummary!!.copy(completed = !completed)),
                    )
                assertEquals(completed, run.tracking.completed)
                store(run)
                assertFinalizesOnce(run, completed, backgroundScope)
            }
        }

    @Test
    fun `옛 인터벌은 007 요약의 완료와 미완료를 저장하고 tracking 완료값을 채우지 않는다`() =
        runTest {
            seed()
            for (completed in listOf(false, true)) {
                val base = intervalRun(if (completed) IntervalSamples.completed(seed = 633) else IntervalSamples.unfinished(seed = 634))
                val run = base.copy(tracking = base.tracking.copy(completed = null))
                assertEquals(completed, run.tracking.intervalSummary?.completed)
                store(run)
                assertFinalizesOnce(run, completed, backgroundScope)
                assertNull(stored(run.id).tracking.completed)
            }
        }

    @Test
    fun `완료값이 없으면 보류하고 나중에 요약이 오면 report 없이 한 번 확정한다`() =
        runTest {
            seed()
            for (hasSummary in listOf(false, true)) {
                val base = intervalRun(IntervalSamples.completed(seed = if (hasSummary) 631 else 632)).copy(report = null)
                val unknown =
                    base.copy(
                        tracking =
                            base.tracking.copy(
                                completed = null,
                                intervalSummary =
                                    base.tracking.intervalSummary
                                        ?.copy(completed = null)
                                        .takeIf { hasSummary },
                                durationGoalAchieved = true,
                            ),
                    )
                store(unknown)
                val before = snapshot(unknown.id)
                scan(backgroundScope)
                assertEquals(before, snapshot(unknown.id))
                assertEquals(Judgement.initial(), stored(unknown.id).judgement)

                val restored = unknown.copy(tracking = unknown.tracking.copy(intervalSummary = base.tracking.intervalSummary))
                store(restored)
                assertFinalizesOnce(restored, completed = true, backgroundScope)
                assertNull(stored(restored.id).tracking.completed)
            }
        }

    @Test
    fun `늦게 온 인터벌 요약은 시작한 주에만 더하고 현재 주 완료 수와 단계를 유지한다`() =
        runTest {
            seed()
            val base = intervalRun(IntervalSamples.completed())
            val run = base.copy(tracking = base.tracking.copy(completed = null))
            store(run)
            clock.advance(Duration.ofDays(7))
            val nextGuide =
                sample.weeklyRunGuides.single().let {
                    it.copy(weekStart = it.weekStart.plusWeeks(1), createdAt = clock.now(), updatedAt = clock.now())
                }
            val current = sample.stageState!!.copy(belongingWeek = nextGuide.weekStart)
            account.db.weeklyRunGuideDao().merge(nextGuide.toEntity())
            account.db.stageDao().upsertStage(current.toEntity())

            scan(backgroundScope)

            assertEquals(Judgement(JudgementStatus.NOT_APPLICABLE, clock.now(), false, true), stored(run.id).judgement)
            assertEquals(setOf(run.id), guide().recognizedRunIds)
            assertEquals(
                nextGuide,
                account.db
                    .weeklyRunGuideDao()
                    .get(account.userId.toString(), nextGuide.weekStart)!!
                    .toDomain(),
            )
            assertEquals(current, state())
            assertPreserved(run)
            val saved = snapshot(run.id)
            scan(backgroundScope)
            assertEquals(saved, snapshot(run.id))
        }

    @Test
    fun `엔진 없는 복원도 도전이 아닌 기록의 승급은 거절한다`() =
        runTest {
            seed()
            val interval = intervalRun(IntervalSamples.completed())
            val legacy = StageRepositoryImpl(account.databases, OutboxWriter(ids), clock, ruleEngine = null, ids)
            val supplied = StageDecision(Judgement(JudgementStatus.PASSED, clock.now(), true, true), stageState = null)
            assertTrue(supplied.judgement.validate() is DomainResult.Success)
            for (kind in listOf(RunKind.INTERVAL, RunKind.MAINTENANCE)) {
                val run =
                    if (kind == RunKind.INTERVAL) {
                        interval
                    } else {
                        interval.copy(kind = kind, tracking = interval.tracking.copy(intervals = null, intervalSummary = null))
                    }
                assertTrue(run.validate() is DomainResult.Success)
                store(run)
                val before = snapshot(run.id)
                assertTrue(legacy.finalizeJudgement(run.id, supplied) is DomainResult.Failure)
                assertEquals(before, snapshot(run.id))
            }
        }

    @Test
    fun `확정 시각 없는 판정은 주 전환과 함께 저장하지 않는다`() =
        runTest {
            seed()
            val run = intervalRun(IntervalSamples.completed())
            store(run)
            clock.advance(Duration.ofDays(7))
            val malformedEngine =
                object : StageRuleEngine by engine {
                    override fun applyJudgement(
                        state: StageState,
                        run: RunRecord,
                        context: JudgementContext,
                    ): StageDecision =
                        engine.applyJudgement(state, run, context).let {
                            it.copy(judgement = it.judgement.copy(finalizedAt = null))
                        }
                }
            val guarded = StageRepositoryImpl(account.databases, OutboxWriter(ids), clock, malformedEngine, ids)
            val before = snapshot(run.id)
            assertTrue(guarded.finalizeJudgement(run.id, StageDecision(Judgement.initial(), stageState = null)) is DomainResult.Failure)
            assertEquals(before, snapshot(run.id))
        }

    private suspend fun seed() =
        account.db.withTransaction {
            account.db.userProfileDao().upsert(sample.profile.toEntity(null, null))
            account.db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
            account.db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
            account.db.stageLadderDao().insert(sample.stageLadders.single().toEntity())
            account.db.weeklyRunGuideDao().merge(sample.weeklyRunGuides.single().toEntity())
            account.db.stageDao().upsertStage(sample.stageState!!.toEntity())
        }

    private fun intervalRun(source: RunRecord): RunRecord {
        val state = sample.stageState!!
        return source
            .copy(
                userId = account.userId,
                goalSnapshot =
                    source.goalSnapshot.copy(
                        ladderId = state.ladderId,
                        stageNumber = state.currentStageNumber,
                        goal = state.maintenanceGoal,
                    ),
                start =
                    source.start.copy(
                        ladderId = state.ladderId,
                        currentStageNumber = state.currentStageNumber,
                        selectedStageNumber = state.currentStageNumber,
                        targetPace = state.targetPace,
                    ),
                report = RunFixtures.fullIntervalRun().report!!.copy(calories = null, targetDistanceMeasurement = null, passed = true),
            ).also { assertTrue("유효한 현재 007 표본이어야 한다: ${it.validate()}", it.validate() is DomainResult.Success) }
    }

    private suspend fun assertFinalizesOnce(
        run: RunRecord,
        completed: Boolean,
        scope: CoroutineScope,
    ) {
        val beforeState = state()
        val beforeGuide = guide()
        scan(scope)
        assertEquals(Judgement(JudgementStatus.NOT_APPLICABLE, clock.now(), false, completed), stored(run.id).judgement)
        assertEquals(beforeState.copy(weeklyCompletedRuns = beforeGuide.completedRuns + if (completed) 1 else 0), state())
        assertEquals(beforeGuide.recognizedRunIds + if (completed) setOf(run.id) else emptySet(), guide().recognizedRunIds)
        val mutations = account.outbox().filter { it.kind == OutboxKind.RUN && it.entityId == run.id.toString() }
        assertEquals(listOf("judgement"), mutations.map { it.section })
        assertEquals(
            setOf("status", "finalizedAt", "promotionApplied", "stageRunRecognized"),
            Json.parseToJsonElement(mutations.single().payload).jsonObject.keys,
        )
        assertPreserved(run)

        val saved = snapshot(run.id)
        scan(scope)
        assertEquals(
            DomainResult.Success(Unit),
            repository.finalizeJudgement(run.id, StageDecision(Judgement.initial(), stageState = null)),
        )
        assertEquals(saved, snapshot(run.id))
    }

    private suspend fun scan(scope: CoroutineScope) {
        assertFalse(JudgementApplier(account.databases, engine, repository, clock, scope).scanOnce().retryRequired)
    }

    private suspend fun store(run: RunRecord) {
        // 현재 표본은 intervalRun에서 검증한다. 의도적으로 만든 옛 값은 복원 경로처럼 DAO에 직접 넣는다.
        account.db.runDao().upsertAggregate(run.toAggregate())
    }

    private suspend fun stored(id: Id) =
        account.db
            .runDao()
            .getAggregate(id.toString())!!
            .toDomain()

    private suspend fun state() =
        account.db
            .stageDao()
            .getStage(account.userId.toString())!!
            .toDomain()

    private suspend fun guide() =
        account.db
            .weeklyRunGuideDao()
            .get(account.userId.toString(), sample.weeklyRunGuides.single().weekStart)!!
            .toDomain()

    private suspend fun assertPreserved(run: RunRecord) {
        val actual = stored(run.id)
        assertEquals(run, actual.copy(judgement = run.judgement, syncState = run.syncState))
        val expected = run.toAggregate()
        val saved = account.db.runDao().getAggregate(run.id.toString())!!
        assertEquals(
            expected,
            saved.copy(
                run = saved.run.copy(judgement = expected.run.judgement, syncState = expected.run.syncState, sync = expected.run.sync),
            ),
        )
    }

    private suspend fun snapshot(id: Id): List<Any?> =
        listOf(
            account.db.runDao().getAggregate(id.toString()),
            state(),
            guide(),
            account.db.stageRuleCursorDao().get(account.userId.toString()),
            account.outbox(),
        )
}
