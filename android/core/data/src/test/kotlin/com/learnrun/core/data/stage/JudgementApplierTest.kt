package com.learnrun.core.data.stage

import android.content.Context
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import java.time.Instant
import java.time.LocalDate

/** T038: T042 감시기를 설치하기 전에 실제 Room의 T043 판정 저장 경계를 검증한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class JudgementApplierTest {
    private lateinit var account: TestAccount
    private lateinit var clock: FixedClock
    private lateinit var repository: StageRepositoryImpl
    private lateinit var sample: SampleBundle
    private val engine = StageRuleEngineImpl()
    private val calculator = LadderCalculator()
    private val ids = SeededIdGenerator(38)
    private val week = LocalDate.of(2026, 10, 19)

    @Before
    fun setUp() {
        account = TestAccount.open()
        clock = FixedClock(RunFixtures.START.plusSeconds(7_200), RunFixtures.SEOUL)
        repository = StageRepositoryImpl(account.databases, OutboxWriter(ids), clock, engine, ids)
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `120분 승급을 Room에 저장하면 오늘 계획은 최고 단계이며 유지 출발은 가능하다`() =
        runTest {
            assertMaximumPromotion(firstStage = 1, firstDurationMs = 7_140_000, expectedStage = 2, expectedDurationMs = 7_200_000)
        }

    @Test
    fun `30번째 단계 승급을 Room에 저장하면 가상 도전 없이 유지 출발을 제공한다`() =
        runTest {
            assertMaximumPromotion(firstStage = 1, firstDurationMs = 720_000, expectedStage = 30, expectedDurationMs = 4_200_000)
        }

    @Test
    fun `이어 붙인 사다리의 30번째 승급도 절대 번호 60에서 도전만 닫는다`() =
        runTest {
            assertMaximumPromotion(firstStage = 31, firstDurationMs = 720_000, expectedStage = 60, expectedDurationMs = 4_200_000)
        }

    private suspend fun assertMaximumPromotion(
        firstStage: Int,
        firstDurationMs: Long,
        expectedStage: Int,
        expectedDurationMs: Long,
    ) {
        seed()
        val ladder =
            calculator.create(
                source = if (firstStage == 1) LadderSource.FIRST_ASSESSMENT else LadderSource.REASSESSMENT,
                axis = Axis.DURATION,
                targetDistanceMeters = null,
                firstGoal = Goal(Axis.DURATION, durationMs = firstDurationMs),
                firstPace = sample.stageLadders.single().firstPaceRange,
                firstStageNumber = firstStage,
                basis =
                    LadderBasis(
                        account.userId,
                        ladderReservationId = ids.newId(),
                        basisMeasurementId = sample.stageState!!.assessmentId,
                    ),
                clock = clock,
                appliedProfileGoal = AppliedProfileGoal.from(checkNotNull(sample.profile.axis), sample.profile.goal),
            )
        assertEquals(expectedStage, ladder.maxStageNumber)
        val previousStep = calculator.stepAt(ladder, expectedStage - 1)!!
        val current =
            sample.stageState!!.copy(
                ladderId = ladder.id,
                firstStageNumber = firstStage,
                firstStageGoal = ladder.firstStageGoal,
                currentStageNumber = previousStep.stageNumber,
                maintenanceGoal = previousStep.maintenanceGoal,
                challengeGoal = previousStep.challengeGoal,
                targetPace = previousStep.paceRange,
                weeklyCompletedRuns = 1,
            )
        val previous = atDurationGoal(stageRun(300, RunKind.MAINTENANCE, current, ladder))
        val challenge = atDurationGoal(stageRun(301, current = current, ladder = ladder))
        val priorGuide = sample.weeklyRunGuides.single().copy(recognizedRunIds = setOf(previous.id))
        account.db.withTransaction {
            account.db.stageLadderDao().insert(ladder.toEntity())
            account.db.stageDao().upsertStage(current.toEntity())
            account.db.weeklyRunGuideDao().merge(priorGuide.toEntity())
            store(previous.copy(judgement = Judgement(JudgementStatus.NOT_APPLICABLE, clock.now(), false, true)))
            store(challenge)
        }
        val reader =
            ObserveTodayRunPlan(
                account.databases,
                clock,
                engine,
                OutboxWriter(ids),
                ClockTicker(ApplicationProvider.getApplicationContext<Context>(), clock) { awaitCancellation() },
            )
        reader.observe().test {
            val before = awaitItem()
            assertEquals(StageReadiness.READY, before.readiness)
            assertEquals(expectedStage - 1, before.currentStageNumber)
            assertEquals(expectedStage, (before.challenge as ChallengeAvailability.Available).targetStage)
            val result = engine.applyJudgement(current, challenge, JudgementContext(ladder, priorGuide, clock.now()))
            assertSuccess(repository.finalizeJudgement(challenge.id, result))

            val after = awaitItem()
            val promoted = state()!!
            assertEquals(expectedStage, promoted.currentStageNumber)
            assertEquals(firstStage, promoted.firstStageNumber)
            assertNull(promoted.challengeGoal)
            assertEquals(expectedDurationMs, promoted.maintenanceGoal.durationMs)
            assertEquals(Judgement(JudgementStatus.PASSED, clock.now(), true, true), stored(challenge.id).judgement)
            assertUnchangedRunData(challenge, stored(challenge.id))
            assertEquals(StageReadiness.READY, after.readiness)
            assertEquals(expectedStage, after.currentStageNumber)
            assertEquals(firstStage..expectedStage, after.selectableStages)
            assertEquals(2, after.completedRuns)
            assertEquals(3, after.nextSlotIndex)
            assertEquals(ChallengeAvailability.AwaitingNextGoal(longBreak = false), after.challenge)
            assertEquals(RunSlotKind.MAINTENANCE, after.defaultKind)
            assertEquals(RunSelection(RunSlotKind.MAINTENANCE), after.defaultSelection)
            assertTrue(after.version > before.version)
            assertNull(calculator.stepAt(ladder, expectedStage + 1))
            assertEquals(RunSlotKind.CHALLENGE, guide(week)!!.slotKinds.last())

            val maintenance = ResolveRunSelection()(after, RunSelection(RunSlotKind.MAINTENANCE)).getOrNull()!!
            assertEquals(promoted.maintenanceGoal, maintenance.goal)
            assertNull(maintenance.challengeGoal)
            assertNull(maintenance.challengeStageNumber)
            val unavailable = DomainResult.Failure(DomainError.Validation("CHALLENGE_UNAVAILABLE"))
            assertEquals(unavailable, ResolveRunSelection()(after, RunSelection(RunSlotKind.CHALLENGE)))
            val request = RepositoryFixtures.maintenanceStart(null, clock.now()).copy(selection = RunSelection(RunSlotKind.MAINTENANCE))
            val prepared = repository.prepareStart(request).getOrNull()!!
            assertEquals(expectedStage, prepared.selectedStageNumber)
            assertEquals(promoted.maintenanceGoal, prepared.preparedGoalSnapshot!!.goal)
            assertNull(prepared.challengeGoal)
            assertNull(prepared.challengeStageNumber)
            assertEquals(
                unavailable,
                repository.prepareStart(request.copy(kind = RunKind.CHALLENGE, selection = RunSelection(RunSlotKind.CHALLENGE))),
            )

            val unchanged = snapshot(challenge.id)
            assertSuccess(repository.finalizeJudgement(challenge.id, result))
            assertEquals(unchanged, snapshot(challenge.id))
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun atDurationGoal(run: RunRecord): RunRecord {
        val durationMs = checkNotNull(run.goalSnapshot.goal?.durationMs)
        return run.copy(
            tracking =
                run.tracking.copy(
                    endedAt = run.startedAt.plusMillis(durationMs),
                    elapsedMs = durationMs,
                    movingMs = durationMs,
                    maxContinuousMovingMs = durationMs,
                ),
        )
    }

    @Test
    fun `report 도착은 판정 승급 guide와 기존 outbox를 함께 저장하고 진행 중 목표는 보존한다`() =
        runTest {
            seed()
            val previous = stageRun(101, kind = RunKind.MAINTENANCE)
            store(previous.copy(judgement = Judgement(JudgementStatus.NOT_APPLICABLE, clock.now().minusSeconds(60), false, true)))
            val initialGuide = sample.weeklyRunGuides.single().copy(recognizedRunIds = setOf(previous.id))
            account.db.weeklyRunGuideDao().merge(initialGuide.toEntity())
            account.db.stageDao().upsertStage(sample.stageState!!.copy(weeklyCompletedRuns = 1).toEntity())
            val ongoing = stageRun(102).copy(tracking = Tracking.empty(), report = null)
            store(ongoing)
            val pending = stageRun(103).copy(report = null)
            store(pending)
            val stale = decision(pending, guide = initialGuide)
            val arrived = pending.copy(report = passedReport())
            store(arrived)
            val immutableOngoing = account.db.runDao().getAggregate(ongoing.id.toString())

            assertSuccess(repository.finalizeJudgement(arrived.id, stale))

            val saved = stored(arrived.id)
            assertEquals(Judgement(JudgementStatus.PASSED, clock.now(), true, true), saved.judgement)
            assertUnchangedRunData(arrived, saved)
            assertStage(6, completedRuns = 2)
            val guide = guide(week)
            assertEquals(setOf(previous.id, arrived.id), guide?.recognizedRunIds)
            assertEquals(initialGuide.copy(recognizedRunIds = guide!!.recognizedRunIds, updatedAt = clock.now()), guide)
            assertEquals(immutableOngoing, account.db.runDao().getAggregate(ongoing.id.toString()))

            val rows = account.outbox()
            assertEquals(2, rows.size)
            val runMutation = rows.single { it.kind == OutboxKind.RUN }
            assertEquals(arrived.id.toString(), runMutation.entityId)
            assertEquals("judgement", runMutation.section)
            val payload = Json.parseToJsonElement(runMutation.payload).jsonObject
            assertEquals("PASSED", payload.getValue("status").jsonPrimitive.content)
            assertEquals("true", payload.getValue("promotionApplied").jsonPrimitive.content)
            assertEquals("true", payload.getValue("stageRunRecognized").jsonPrimitive.content)
            assertEquals(setOf(OutboxKind.RUN, OutboxKind.FOUNDATION), rows.map { it.kind }.toSet())
            assertTrue(rows.all { it.userId == account.userId.toString() })
            assertTrue(rows.single { it.kind == OutboxKind.FOUNDATION }.payload.contains(state()!!.ladderId.toString()))
        }

    @Test
    fun `판정 저장 뒤 관찰한 오늘 계획은 승급 목표와 다음 기본 도전을 내보낸다`() =
        runTest {
            seed()
            val priorId = RunFixtures.runId(110)
            account.db.weeklyRunGuideDao().addRecognizedRuns(account.userId.toString(), week, setOf(priorId.toString()))
            account.db.stageDao().upsertStage(sample.stageState!!.copy(weeklyCompletedRuns = 1).toEntity())
            val run = stageRun(111)
            store(run)
            val reader =
                ObserveTodayRunPlan(
                    account.databases,
                    clock,
                    engine,
                    OutboxWriter(ids),
                    ClockTicker(ApplicationProvider.getApplicationContext<Context>(), clock) { awaitCancellation() },
                )
            reader.observe().test {
                val before = awaitItem()
                assertEquals(StageReadiness.READY, before.readiness)
                assertEquals(5, before.currentStageNumber)
                assertEquals(1, before.completedRuns)
                assertSuccess(repository.finalizeJudgement(run.id, decision(run)))
                val after = awaitItem()
                assertEquals(6, after.currentStageNumber)
                assertEquals(2, after.completedRuns)
                assertEquals(3, after.weeklyFrequency)
                assertEquals(3, after.nextSlotIndex)
                assertEquals(RunSlotKind.CHALLENGE, after.defaultKind)
                assertEquals(step(6).maintenanceGoal, after.maintenance?.goal)
                assertEquals(step(6).paceRange, after.maintenance?.paceRange)
                assertEquals(
                    ChallengeAvailability.Available(7, step(7).maintenanceGoal, step(7).paceRange),
                    after.challenge,
                )
                assertTrue(after.version > before.version)
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun `이미 최종 판정이면 다른 결과를 받아도 revision guide와 outbox에 쓰지 않는다`() =
        runTest {
            seed()
            val pending = stageRun(120)
            val original = pending.copy(judgement = Judgement(JudgementStatus.FAILED, clock.now().minusSeconds(30), false, true))
            store(original)
            val before = snapshot(original.id)
            for (table in listOf("runs", "stage_states", "weekly_run_guides", "weekly_run_guide_runs", "outbox")) {
                account.failOn(table)
                account.failOn(table, "UPDATE")
            }
            assertSuccess(repository.finalizeJudgement(original.id, decision(pending)))
            assertEquals(before, snapshot(original.id))
        }

    @Test
    fun `같은 run의 동시 판정은 한 번만 세고 한 번만 승급한다`() =
        runTest {
            seed()
            val run = stageRun(130)
            store(run)
            val stale = decision(run)
            val gate = CompletableDeferred<Unit>()
            val calls =
                List(2) {
                    async(Dispatchers.Default) {
                        gate.await()
                        repository.finalizeJudgement(run.id, stale)
                    }
                }
            gate.complete(Unit)
            calls.awaitAll().forEach(::assertSuccess)
            assertStage(6, completedRuns = 1)
            assertEquals(setOf(run.id), guide(week)?.recognizedRunIds)
            assertTrue(stored(run.id).judgement.promotionApplied)
            assertEquals(1, account.outbox().count { it.kind == OutboxKind.RUN })
            assertEquals(1, account.outbox().count { it.kind == OutboxKind.FOUNDATION })
            val before = snapshot(run.id)
            clock.advance(Duration.ofMinutes(1))
            assertSuccess(repository.finalizeJudgement(run.id, stale))
            assertEquals(before, snapshot(run.id))
        }

    @Test
    fun `같은 대상을 달린 서로 다른 run은 동시 도착해도 둘 다 세고 승급은 한 번이다`() =
        runTest {
            seed()
            val runs = listOf(stageRun(140), stageRun(141))
            runs.forEach { store(it) }
            val decisions = runs.map { decision(it) }
            val gate = CompletableDeferred<Unit>()
            val calls =
                runs.zip(decisions).map { (run, result) ->
                    async(Dispatchers.Default) {
                        gate.await()
                        repository.finalizeJudgement(run.id, result)
                    }
                }
            gate.complete(Unit)
            calls.awaitAll().forEach(::assertSuccess)
            assertStage(6, completedRuns = 2)
            assertEquals(runs.map { it.id }.toSet(), guide(week)?.recognizedRunIds)
            val judgements = runs.map { stored(it.id).judgement }
            assertEquals(1, judgements.count { it.promotionApplied })
            assertTrue(judgements.all { it.status == JudgementStatus.PASSED && it.stageRunRecognized == true })
            assertEquals(2, account.outbox().count { it.kind == OutboxKind.RUN })
        }

    @Test
    fun `오래된 6단계 판정이 7단계 승급과 합쳐진 guide를 덮어쓰지 않는다`() =
        runTest {
            seed()
            val old = stageRun(150)
            store(old)
            val stale = decision(old)
            val higherState = atStage(6)
            account.db.stageDao().upsertStage(higherState.toEntity())
            val newer = stageRun(151, current = higherState)
            store(newer)
            assertSuccess(repository.finalizeJudgement(newer.id, decision(newer, current = higherState)))
            assertSuccess(repository.finalizeJudgement(old.id, stale))
            assertStage(7, completedRuns = 2)
            assertEquals(setOf(old.id, newer.id), guide(week)?.recognizedRunIds)
            assertFalse(stored(old.id).judgement.promotionApplied)
            assertTrue(stored(newer.id).judgement.promotionApplied)
            assertUnchangedRunData(old, stored(old.id))
        }

    @Test
    fun `높은 단계 도전 통과는 Room에 그 대상 단계까지 승급해 저장한다`() =
        runTest {
            seed()
            val run = stageRun(160, challengeTarget = 8)
            store(run)
            assertSuccess(repository.finalizeJudgement(run.id, decision(run)))
            assertStage(8, completedRuns = 1)
            assertTrue(stored(run.id).judgement.promotionApplied)
            assertEquals(clock.now(), state()?.reachedAt)
            assertUnchangedRunData(run, stored(run.id))
        }

    @Test
    fun `먼저 반영된 낮은 대상 승급 뒤에도 더 높은 대상의 늦은 통과는 그 대상까지 올린다`() =
        runTest {
            seed()
            // 둘 다 5단계에서 출발했다. 6단계 통과가 먼저 반영돼도 8단계 도전은 판정 시점 현재(6)보다 높다.
            val lower = stageRun(170)
            val higher = stageRun(171, challengeTarget = 8)
            store(lower)
            store(higher)
            assertSuccess(repository.finalizeJudgement(lower.id, decision(lower)))
            assertStage(6, completedRuns = 1)
            assertSuccess(repository.finalizeJudgement(higher.id, decision(higher)))
            assertStage(8, completedRuns = 2)
            assertTrue(stored(lower.id).judgement.promotionApplied)
            assertTrue(stored(higher.id).judgement.promotionApplied)
        }

    @Test
    fun `이미 도전 대상 이상으로 오른 뒤 도착한 통과는 단계를 바꾸지 않는다`() =
        runTest {
            seed()
            val higher = stageRun(180, challengeTarget = 8)
            val lower = stageRun(181, challengeTarget = 7)
            store(higher)
            store(lower)
            assertSuccess(repository.finalizeJudgement(higher.id, decision(higher)))
            val reached = state()?.reachedAt
            assertSuccess(repository.finalizeJudgement(lower.id, decision(lower)))
            assertStage(8, completedRuns = 2)
            assertEquals(reached, state()?.reachedAt)
            assertFalse(stored(lower.id).judgement.promotionApplied)
            assertEquals(JudgementStatus.PASSED, stored(lower.id).judgement.status)
        }

    @Test
    fun `계산 후 도착한 인정 run을 잃지 않고 최신 guide로 완료 수를 갱신한다`() =
        runTest {
            seed()
            val run = stageRun(160)
            store(run)
            val stale = decision(run)
            val merged = RunFixtures.runId(161)
            account.db.weeklyRunGuideDao().addRecognizedRuns(account.userId.toString(), week, setOf(merged.toString()))
            assertSuccess(repository.finalizeJudgement(run.id, stale))
            assertEquals(setOf(merged, run.id), guide(week)?.recognizedRunIds)
            assertStage(6, completedRuns = 2)
        }

    @Test
    fun `판정 시각은 미리 계산한 값 대신 주입한 Clock을 쓴다`() =
        runTest {
            seed()
            val run = stageRun(170)
            store(run)
            val stale = decision(run)
            clock.advance(Duration.ofMinutes(5))
            assertSuccess(repository.finalizeJudgement(run.id, stale))
            assertEquals(clock.now(), stored(run.id).judgement.finalizedAt)
            assertEquals(clock.now(), state()?.reachedAt)
        }

    @Test
    fun `report 없는 도전과 진행 중 기록은 판정 outbox도 쓰지 않고 남겨 둔다`() =
        runTest {
            seed()
            val waiting = stageRun(180).copy(report = null)
            val ongoing = stageRun(181).copy(tracking = Tracking.empty())
            for (run in listOf(waiting, ongoing)) {
                store(run)
                val before = snapshot(run.id)
                repository.finalizeJudgement(run.id, decision(run))
                assertEquals(before, snapshot(run.id))
                assertEquals(Judgement.initial(), stored(run.id).judgement)
            }
        }

    @Test
    fun `미리 계산한 통과보다 저장된 report와 tracking의 최종 값을 우선한다`() =
        runTest {
            seed()
            val run = stageRun(182)
            val stale = decision(run)
            val failed = run.copy(report = run.report!!.copy(passed = false))
            store(failed)
            assertSuccess(repository.finalizeJudgement(failed.id, stale))
            assertEquals(Judgement(JudgementStatus.FAILED, clock.now(), false, true), stored(failed.id).judgement)
            assertUnchangedRunData(failed, stored(failed.id))
            assertStage(5, completedRuns = 1)
            assertEquals(setOf(failed.id), guide(week)?.recognizedRunIds)

            val incomplete = stageRun(183).let { it.copy(tracking = it.tracking.copy(completed = false)) }
            store(incomplete)
            assertSuccess(repository.finalizeJudgement(incomplete.id, decision(stageRun(183))))
            assertEquals(Judgement(JudgementStatus.FAILED, clock.now(), false, false), stored(incomplete.id).judgement)
            assertUnchangedRunData(incomplete, stored(incomplete.id))
            assertStage(5, completedRuns = 1)
            assertEquals(setOf(failed.id), guide(week)?.recognizedRunIds)
        }

    @Test
    fun `현재 주 guide가 없으면 판정 시 주간 평가와 인정 기록을 함께 저장한다`() =
        runTest {
            seed()
            clock.advance(Duration.ofDays(7))
            val run = stageRun(190)
            store(run)
            assertSuccess(repository.finalizeJudgement(run.id, decision(run, guide = null)))
            val newWeek = week.plusWeeks(1)
            assertEquals(newWeek, state()?.belongingWeek)
            assertStage(6, completedRuns = 1)
            assertEquals(setOf(run.id), guide(newWeek)?.recognizedRunIds)
            assertEquals(3, guide(newWeek)?.weeklyFrequency)
            assertEquals(emptySet<Id>(), guide(week)?.recognizedRunIds)
            assertEquals(
                newWeek,
                account.db
                    .stageRuleCursorDao()
                    .get(account.userId.toString())
                    ?.lastEvaluatedWeek,
            )
        }

    @Test
    fun `지난주에 시작해 월요일에 끝난 도전은 지난주 빈도를 지키고 현재 주 캐시는 비운다`() =
        runTest {
            seed()
            account.db.userProfileDao().upsert(sample.profile.copy(weeklyFrequency = 5).toEntity(null, null))
            val sunday =
                week
                    .plusDays(6)
                    .atTime(23, 50)
                    .atZone(clock.zoneId())
                    .toInstant()
            val run =
                stageRun(200, startedAt = sunday).let {
                    it.copy(
                        tracking =
                            it.tracking.copy(
                                endedAt = sunday.plusSeconds(1_800),
                                elapsedMs = 1_800_000,
                                movingMs = 1_800_000,
                                maxContinuousMovingMs = 1_800_000,
                            ),
                    )
                }
            store(run)
            val stale = decision(run)
            clock.advance(Duration.ofDays(7))
            assertSuccess(repository.finalizeJudgement(run.id, stale))
            assertEquals(setOf(run.id), guide(week)?.recognizedRunIds)
            assertEquals(3, guide(week)?.weeklyFrequency)
            assertEquals(WeeklyPlanner().slotKinds(3), guide(week)?.slotKinds)
            assertEquals(week.plusWeeks(1), state()?.belongingWeek)
            assertStage(6, completedRuns = 0)
            assertEquals(5, guide(week.plusWeeks(1))?.weeklyFrequency)
            assertEquals(emptySet<Id>(), guide(week.plusWeeks(1))?.recognizedRunIds)
            assertEquals(clock.now(), stored(run.id).judgement.finalizedAt)
            assertUnchangedRunData(run, stored(run.id))
        }

    @Test
    fun `교체 전 사다리의 늦은 통과는 현재 사다리 목표를 보존하고 소속 주에만 센다`() =
        runTest {
            seed()
            val old = stageRun(210)
            store(old)
            val stale = decision(old)
            val replacement =
                calculator.create(
                    source = LadderSource.REASSESSMENT,
                    axis = sample.stageState!!.axis,
                    targetDistanceMeters = null,
                    firstGoal = step(7).maintenanceGoal,
                    firstPace = sample.stageLadders.single().firstPaceRange,
                    firstStageNumber = 9,
                    basis =
                        LadderBasis(
                            account.userId,
                            ladderReservationId = ids.newId(),
                            basisMeasurementId = sample.stageState!!.assessmentId,
                        ),
                    clock = clock,
                )
            account.db.stageLadderDao().insert(replacement.toEntity())
            val first = calculator.stepAt(replacement, 9)!!
            val current =
                sample.stageState!!.copy(
                    ladderId = replacement.id,
                    firstStageNumber = 9,
                    firstStageGoal = first.maintenanceGoal,
                    currentStageNumber = 9,
                    maintenanceGoal = first.maintenanceGoal,
                    challengeGoal = first.challengeGoal,
                    targetPace = first.paceRange,
                )
            account.db.stageDao().upsertStage(current.toEntity())
            assertSuccess(repository.finalizeJudgement(old.id, stale))
            assertEquals(current.copy(weeklyCompletedRuns = 1), state())
            assertEquals(Judgement(JudgementStatus.PASSED, clock.now(), false, true), stored(old.id).judgement)
            assertEquals(setOf(old.id), guide(week)?.recognizedRunIds)
            assertUnchangedRunData(old, stored(old.id))
            assertEquals(
                replacement,
                account.db
                    .stageLadderDao()
                    .get(replacement.id.toString())
                    ?.toDomain(),
            )
        }

    @Test
    fun `과거 주의 낮은 대상 기록은 현재 목표와 이번 주 완료 캐시를 바꾸지 않는다`() =
        runTest {
            seed()
            val old = stageRun(220)
            store(old)
            val stale = decision(old)
            clock.advance(Duration.ofDays(7))
            val current = atStage(8).copy(belongingWeek = week.plusWeeks(1), weeklyCompletedRuns = 1)
            account.db.stageDao().upsertStage(current.toEntity())
            val currentGuide =
                sample.weeklyRunGuides.single().copy(
                    weekStart = week.plusWeeks(1),
                    recognizedRunIds = setOf(RunFixtures.runId(221)),
                )
            account.db.weeklyRunGuideDao().merge(currentGuide.toEntity())
            assertSuccess(repository.finalizeJudgement(old.id, stale))
            assertEquals(current, state())
            assertEquals(currentGuide, guide(week.plusWeeks(1)))
            assertEquals(setOf(old.id), guide(week)?.recognizedRunIds)
            assertFalse(stored(old.id).judgement.promotionApplied)
            assertUnchangedRunData(old, stored(old.id))
        }

    @Test
    fun `과거 guide 누락은 현재 프로필 빈도를 빌리지 않고 재시도할 수 있게 남긴다`() =
        runTest {
            seed()
            val run = stageRun(230, startedAt = clock.now().minus(Duration.ofDays(7)))
            store(run)
            val stale = decision(run, guide = null)
            val before = snapshot(run.id)
            repository.finalizeJudgement(run.id, stale)
            assertEquals(before, snapshot(run.id))
            assertNull(guide(week.minusWeeks(1)))
            assertEquals(Judgement.initial(), stored(run.id).judgement)

            val historical =
                sample.weeklyRunGuides.single().copy(
                    weekStart = week.minusWeeks(1),
                    weeklyFrequency = 2,
                    slotKinds = WeeklyPlanner().slotKinds(2),
                )
            account.db.weeklyRunGuideDao().merge(historical.toEntity())
            assertSuccess(repository.finalizeJudgement(run.id, stale))
            assertEquals(2, guide(week.minusWeeks(1))?.weeklyFrequency)
            assertEquals(setOf(run.id), guide(week.minusWeeks(1))?.recognizedRunIds)
            assertStage(6, completedRuns = 0)
        }

    @Test
    fun `필수 상태나 사다리 누락은 부수 효과 없이 보류하고 복구 뒤 처리한다`() =
        runTest {
            seed()
            val run = stageRun(240)
            store(run)
            val stale = decision(run)
            val original = sample.stageState!!
            account.db.openHelper.writableDatabase
                .execSQL("DELETE FROM stage_states")
            val withoutState = snapshot(run.id)
            repository.finalizeJudgement(run.id, stale)
            assertEquals(withoutState, snapshot(run.id))
            assertEquals(Judgement.initial(), stored(run.id).judgement)
            account.db.stageDao().upsertStage(original.toEntity())
            account.db.openHelper.writableDatabase
                .execSQL("DELETE FROM stage_ladders")
            val withoutLadder = snapshot(run.id)
            repository.finalizeJudgement(run.id, stale)
            assertEquals(withoutLadder, snapshot(run.id))
            assertEquals(Judgement.initial(), stored(run.id).judgement)
            account.db.stageLadderDao().insert(sample.stageLadders.single().toEntity())
            assertSuccess(repository.finalizeJudgement(run.id, stale))
            assertStage(6, completedRuns = 1)
        }

    @Test
    fun `측정 종료 판정은 stage 사다리 guide 없이 저장하고 완료 수에 넣지 않는다`() =
        runTest {
            val run =
                RunFixtures.freshAssessmentRun(RunFixtures.runId(250), clock.now().minusSeconds(3_600)).let {
                    it.copy(tracking = it.tracking.copy(endedAt = clock.now().minusSeconds(1)))
                }
            store(run)
            assertSuccess(repository.finalizeJudgement(run.id, StageDecision(run.judgement, stageState = null)))
            assertEquals(Judgement(JudgementStatus.NOT_APPLICABLE, clock.now(), false, false), stored(run.id).judgement)
            assertUnchangedRunData(run, stored(run.id))
            assertNull(state())
            assertNull(guide(week))
            assertNull(account.db.stageRuleCursorDao().get(account.userId.toString()))
            assertEquals(listOf(OutboxKind.RUN), account.outbox().map { it.kind })
        }

    @Test
    fun `다른 계정 run이나 사다리는 현재 계정 판정에 반영하지 않는다`() =
        runTest {
            seed()
            val foreign = stageRun(260).copy(userId = RunFixtures.runId(999))
            store(foreign)
            val before = snapshot(foreign.id)
            repository.finalizeJudgement(foreign.id, decision(foreign))
            assertEquals(before, snapshot(foreign.id))
            val local = stageRun(261)
            store(local)
            val ladder = sample.stageLadders.single()
            account.db.openHelper.writableDatabase
                .execSQL("DELETE FROM stage_ladders")
            account.db.stageLadderDao().insert(ladder.copy(userId = foreign.userId).toEntity())
            val badLadder = snapshot(local.id)
            repository.finalizeJudgement(local.id, decision(local))
            assertEquals(badLadder, snapshot(local.id))
            assertEquals(Judgement.initial(), stored(local.id).judgement)
        }

    @Test
    fun `엔진 없는 기존 fixture 호출은 검증된 판정과 guide를 저장한다`() =
        runTest {
            seed()
            val run = stageRun(280)
            store(run)
            val legacy = StageRepositoryImpl(account.databases, OutboxWriter(ids), clock, ruleEngine = null, ids)
            val supplied = decision(run)
            assertSuccess(legacy.finalizeJudgement(run.id, supplied))
            assertEquals(supplied.judgement, stored(run.id).judgement)
            assertStage(6, completedRuns = 1)
            assertEquals(setOf(run.id), guide(week)?.recognizedRunIds)
            val before = snapshot(run.id)
            assertSuccess(legacy.finalizeJudgement(run.id, supplied))
            assertEquals(before, snapshot(run.id))
        }

    @Test
    fun `실제 모든 샘플의 과거 판정은 엔진 없이 기반 상태를 바꾸지 않고 복원한다`() =
        runTest {
            for (scenario in SampleScenario.entries) {
                val fixtureAccount = TestAccount.open()
                try {
                    val bundle = SampleRunGenerator.generate(scenario, 11, clock, fixtureAccount.userId)
                    val db = fixtureAccount.db
                    db.withTransaction {
                        db.stageDao().upsertMeasurements(bundle.measurements.map { it.toEntity() })
                        db.stageDao().upsertReservations(bundle.ladderReservations.map { it.toEntity() })
                        bundle.stageLadders.forEach { db.stageLadderDao().insert(it.toEntity()) }
                        bundle.weeklyRunGuides.forEach { db.weeklyRunGuideDao().merge(it.toEntity()) }
                        bundle.stageState?.let { db.stageDao().upsertStage(it.toEntity()) }
                        bundle.runs.forEach { db.runDao().upsertAggregate(it.copy(judgement = Judgement.initial()).toAggregate()) }
                    }
                    val legacy = StageRepositoryImpl(fixtureAccount.databases, OutboxWriter(ids), clock, ruleEngine = null, ids)
                    val beforeState = db.stageDao().getStage(fixtureAccount.userId.toString())
                    val beforeGuides =
                        db.weeklyRunGuideDao().observeRange(fixtureAccount.userId.toString(), week.minusYears(1), week.plusYears(1)).first()
                    for (run in bundle.runs.filter { it.judgement.status != JudgementStatus.PENDING }) {
                        // SampleBundle.seedRun과 같은 입력이다. 기반 상태는 이미 저장돼 있다.
                        val supplied = StageDecision(run.judgement, stageState = null)
                        val result = legacy.finalizeJudgement(run.id, supplied)
                        assertEquals("$scenario / ${run.kind}", DomainResult.Success(Unit), result)
                        val saved = db.runDao().getAggregate(run.id.toString())!!.toDomain()
                        assertEquals(run.judgement, saved.judgement)
                        assertUnchangedRunData(run, saved)
                        val mutations = fixtureAccount.outbox()
                        assertEquals(1, mutations.count { it.entityId == run.id.toString() && it.section == "judgement" })
                        assertTrue(mutations.all { it.kind == OutboxKind.RUN })
                        assertSuccess(legacy.finalizeJudgement(run.id, supplied))
                        assertEquals(mutations, fixtureAccount.outbox())
                    }
                    assertEquals(beforeState, db.stageDao().getStage(fixtureAccount.userId.toString()))
                    assertEquals(
                        beforeGuides,
                        db
                            .weeklyRunGuideDao()
                            .observeRange(
                                fixtureAccount.userId.toString(),
                                week.minusYears(1),
                                week.plusYears(1),
                            ).first(),
                    )
                    assertNull(db.stageRuleCursorDao().get(fixtureAccount.userId.toString()))
                } finally {
                    fixtureAccount.close()
                }
            }
        }

    @Test
    fun `과거 판정 호환은 실제 엔진의 유지 판정 검증을 완화하지 않는다`() =
        runTest {
            seed()
            val run = stageRun(284, kind = RunKind.MAINTENANCE)
            store(run)
            repository = repositoryWithDecision { it.copy(judgement = it.judgement.copy(status = JudgementStatus.PASSED)) }
            val before = snapshot(run.id)
            assertTrue(repository.finalizeJudgement(run.id, decision(run)) is DomainResult.Failure)
            assertEquals(before, snapshot(run.id))
        }

    @Test
    fun `과거 측정의 인정 여부 null은 상태 변경이나 측정 인정에 사용할 수 없다`() =
        runTest {
            seed()
            val original = sample.runs.single { it.kind == RunKind.ASSESSMENT }
            assertNull(original.judgement.stageRunRecognized)
            store(original.copy(judgement = Judgement.initial()))
            val legacy = StageRepositoryImpl(account.databases, OutboxWriter(ids), clock, ruleEngine = null, ids)
            val before = snapshot(original.id)
            val invalid =
                listOf(
                    StageDecision(original.judgement, sample.stageState),
                    StageDecision(original.judgement.copy(stageRunRecognized = true), stageState = null),
                )
            invalid.forEach {
                assertTrue(legacy.finalizeJudgement(original.id, it) is DomainResult.Failure)
                assertEquals(before, snapshot(original.id))
            }
        }

    @Test
    fun `잘못된 stage와 guide 결과는 기존 fixture 경로에서도 쓰기 전에 거절한다`() =
        runTest {
            seed()
            val run = stageRun(281)
            store(run)
            val legacy = StageRepositoryImpl(account.databases, OutboxWriter(ids), clock, ruleEngine = null, ids)
            val valid = decision(run)
            val foreign = RunFixtures.runId(998)
            val invalid =
                listOf(
                    valid.copy(stageState = valid.stageState!!.copy(userId = foreign)),
                    valid.copy(stageState = valid.stageState!!.copy(currentStageNumber = 0)),
                    valid.copy(weeklyGuide = valid.weeklyGuide!!.copy(userId = foreign)),
                    valid.copy(weeklyGuide = valid.weeklyGuide!!.copy(weekStart = week.minusWeeks(1))),
                    valid.copy(weeklyGuide = valid.weeklyGuide!!.copy(weeklyFrequency = 2, slotKinds = WeeklyPlanner().slotKinds(2))),
                )
            val before = snapshot(run.id)
            invalid.forEach {
                assertTrue(legacy.finalizeJudgement(run.id, it) is DomainResult.Failure)
                assertEquals(before, snapshot(run.id))
            }
        }

    @Test
    fun `엔진이 인정 guide를 누락하면 주간 평가도 저장하지 않고 재시도한다`() =
        runTest {
            seed()
            val run = stageRun(282)
            store(run)
            clock.advance(Duration.ofDays(7))
            repository = repositoryWithDecision { it.copy(weeklyGuide = null) }
            val before = snapshot(run.id)
            assertTrue(repository.finalizeJudgement(run.id, decision(run)) is DomainResult.Failure)
            assertEquals(before, snapshot(run.id))
        }

    @Test
    fun `엔진이 다른 계정 stage를 돌려주면 주 전환과 판정을 모두 롤백한다`() =
        runTest {
            seed()
            val run = stageRun(283)
            store(run)
            clock.advance(Duration.ofDays(7))
            repository = repositoryWithDecision { it.copy(stageState = it.stageState!!.copy(userId = RunFixtures.runId(998))) }
            val before = snapshot(run.id)
            assertTrue(repository.finalizeJudgement(run.id, decision(run)) is DomainResult.Failure)
            assertEquals(before, snapshot(run.id))
        }

    private fun repositoryWithDecision(transform: (StageDecision) -> StageDecision): StageRepositoryImpl {
        val invalidEngine =
            object : StageRuleEngine by engine {
                override fun applyJudgement(
                    state: StageState,
                    run: RunRecord,
                    context: JudgementContext,
                ): StageDecision = transform(engine.applyJudgement(state, run, context))
            }
        return StageRepositoryImpl(account.databases, OutboxWriter(ids), clock, invalidEngine, ids)
    }

    @Test
    fun `guide 저장 실패는 판정 상태 캐시 cursor outbox 전체를 롤백한다`() = runTest { assertRollback("weekly_run_guide_runs") }

    @Test
    fun `stage 저장 실패는 판정 guide outbox 전체를 롤백한다`() = runTest { assertRollback("stage_states", "UPDATE") }

    @Test
    fun `run outbox 실패는 판정 stage guide 전체를 롤백한다`() = runTest { assertRollback("outbox", condition = "NEW.kind = 'RUN'") }

    @Test
    fun `foundation outbox 실패는 판정 stage guide 전체를 롤백한다`() = runTest { assertRollback("outbox", condition = "NEW.kind = 'FOUNDATION'") }

    private suspend fun assertRollback(
        table: String,
        event: String = "INSERT",
        condition: String? = null,
    ) {
        seed()
        val run = stageRun(270)
        store(run)
        // 주 전환까지 진행한 뒤 늦은 저장 실패가 나도 전부 되돌아가야 한다.
        clock.advance(Duration.ofDays(7))
        val stale = decision(run)
        val before = snapshot(run.id)
        account.failOn(table, event, condition)
        val result = repository.finalizeJudgement(run.id, stale)
        assertTrue("$table 실패를 성공으로 삼으면 안 된다: $result", result is DomainResult.Failure)
        assertEquals(before, snapshot(run.id))
        account.clearFailures(table, event)
        assertSuccess(repository.finalizeJudgement(run.id, stale))
        assertEquals(setOf(run.id), guide(week)?.recognizedRunIds)
        assertEquals(JudgementStatus.PASSED, stored(run.id).judgement.status)
        assertStage(6, completedRuns = 0)
    }

    private suspend fun seed() {
        sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 38, clock, account.userId)
        account.db.withTransaction {
            account.db.userProfileDao().upsert(sample.profile.toEntity(null, null))
            account.db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
            account.db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
            sample.runs.forEach { account.db.runDao().upsertAggregate(it.toAggregate()) }
            sample.stageLadders.forEach { account.db.stageLadderDao().insert(it.toEntity()) }
            sample.weeklyRunGuides.forEach { account.db.weeklyRunGuideDao().merge(it.toEntity()) }
            account.db.stageDao().upsertStage(sample.stageState!!.toEntity())
        }
        assertTrue(account.outbox().isEmpty())
    }

    private fun stageRun(
        number: Int,
        kind: RunKind = RunKind.CHALLENGE,
        current: StageState = sample.stageState!!,
        ladder: StageLadder = sample.stageLadders.single(),
        startedAt: Instant = clock.now().minusSeconds(7_200),
        challengeTarget: Int = current.currentStageNumber + 1,
    ): RunRecord {
        val base = RunFixtures.freshAssessmentRun(RunFixtures.runId(number), startedAt)
        val target = if (kind == RunKind.CHALLENGE) challengeTarget else current.currentStageNumber
        val step = calculator.stepAt(ladder, target)!!
        return base.copy(
            userId = account.userId,
            kind = kind,
            goalSnapshot = GoalSnapshot(GoalSnapshotKind.STAGE, step.maintenanceGoal, ladder.id, target, null, null),
            start =
                base.start.copy(
                    axis = ladder.axis,
                    targetDistanceMeters = ladder.targetDistanceMeters,
                    ladderId = ladder.id,
                    currentStageNumber = current.currentStageNumber,
                    selectedStageNumber = current.currentStageNumber,
                    challengeStageNumber = if (kind == RunKind.CHALLENGE) target else null,
                    challengeGoal = if (kind == RunKind.CHALLENGE) step.maintenanceGoal else null,
                    targetPace = step.paceRange,
                ),
            tracking =
                base.tracking.copy(
                    endedAt = startedAt.plusSeconds(3_600),
                    elapsedMs = 3_600_000,
                    movingMs = 3_600_000,
                    maxContinuousMovingMs = 3_600_000,
                    durationGoalAchieved = true,
                    distanceMeters = 6_000.0,
                    averagePaceSecPerKm = 600.0,
                    completed = true,
                    trackingEndReason = TrackingEndReason.GOAL,
                ),
            report = passedReport(),
        )
    }

    private fun passedReport() =
        Report(
            perceivedExertion = 3,
            inRangeTimeRatio = 0.8,
            splitPaceVariationSecPerKm = null,
            splitPaceCv = null,
            passed = true,
            calories = null,
            targetDistanceMeasurement = null,
            recommendation = null,
            ruleVersion = "009-1",
            improvement = null,
            gapSource = null,
            elevationProfile = null,
        )

    private fun decision(
        run: RunRecord,
        current: StageState = sample.stageState!!,
        guide: WeeklyRunGuide? = sample.weeklyRunGuides.single(),
    ): StageDecision = engine.applyJudgement(current, run, JudgementContext(sample.stageLadders.single(), guide, clock.now()))

    private fun step(number: Int) = calculator.stepAt(sample.stageLadders.single(), number)!!

    private fun atStage(number: Int): StageState =
        sample.stageState!!.copy(
            currentStageNumber = number,
            maintenanceGoal = step(number).maintenanceGoal,
            challengeGoal = step(number).challengeGoal,
            targetPace = step(number).paceRange,
        )

    private suspend fun store(run: RunRecord) {
        assertTrue("유효한 fixture여야 한다: ${run.validate()}", run.validate() is DomainResult.Success)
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
            .getStage(account.userId.toString())
            ?.toDomain()

    private suspend fun guide(weekStart: LocalDate) =
        account.db
            .weeklyRunGuideDao()
            .get(account.userId.toString(), weekStart)
            ?.toDomain()

    private suspend fun assertStage(
        number: Int,
        completedRuns: Int,
    ) {
        val actual = state()
        assertEquals(number, actual?.currentStageNumber)
        assertEquals(step(number).maintenanceGoal, actual?.maintenanceGoal)
        assertEquals(step(number).challengeGoal, actual?.challengeGoal)
        assertEquals(step(number).paceRange, actual?.targetPace)
        assertEquals(completedRuns, actual?.weeklyCompletedRuns)
    }

    private fun assertUnchangedRunData(
        before: RunRecord,
        after: RunRecord,
    ) {
        assertEquals(before, after.copy(judgement = before.judgement, syncState = before.syncState))
        assertEquals(before.start, after.start)
        assertEquals(before.goalSnapshot, after.goalSnapshot)
        assertEquals(before.tracking, after.tracking)
        assertEquals(before.report, after.report)
    }

    private fun assertSuccess(result: DomainResult<Unit>) = assertEquals(DomainResult.Success(Unit), result)

    /** 도메인 값뿐 아니라 영역 revision·guide 메타데이터·outbox까지 비교한다. */
    private suspend fun snapshot(runId: Id): List<Any?> =
        buildList {
            add(account.db.runDao().getAggregate(runId.toString()))
            add(account.db.stageDao().getStage(account.userId.toString()))
            add(account.db.stageLadderDao().list(account.userId.toString()))
            add(
                account.db
                    .weeklyRunGuideDao()
                    .observeRange(account.userId.toString(), week.minusWeeks(2), week.plusWeeks(2))
                    .first(),
            )
            add(account.db.stageRuleCursorDao().get(account.userId.toString()))
            add(account.outbox())
        }
}
