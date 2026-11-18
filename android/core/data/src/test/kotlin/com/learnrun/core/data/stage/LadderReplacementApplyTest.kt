package com.learnrun.core.data.stage

import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.RepositoryFixtures
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/**
 * T127: 목표 변경 여정 적용(FR-034·035·042)과 그 뒤 도착한 이전 여정 판정(FR-016·031)을 실제 Room으로 검증한다.
 * 시간 고정 30분 늘리기 여정 6단계에서 프로필을 거리 고정 5km로 바꾸고 다음 출발 준비에서 새 여정을 적용한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LadderReplacementApplyTest {
    private lateinit var account: TestAccount
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(127)
    private val outbox = OutboxWriter(ids)
    private val engine = StageRuleEngineImpl()
    private val calculator = LadderCalculator()
    private val owner get() = account.userId.toString()
    private val distance5k = Goal(Axis.DISTANCE, distanceMeters = 5_000.0)

    @Before
    fun setUp() {
        account = TestAccount.open()
    }

    @After
    fun tearDown() = account.close()

    private fun repository() = StageRepositoryImpl(account.databases, outbox, clock, engine, ids)

    private fun request() =
        RepositoryFixtures
            .maintenanceStart(RunFixtures.runId(127), clock.now())
            .copy(selection = RunSelection(RunSlotKind.MAINTENANCE))

    private fun sample(): SampleBundle =
        SampleRunGenerator.generate(SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS, 127, clock, account.userId)

    private suspend fun changeProfileTo5k(sample: SampleBundle) {
        account.db.userProfileDao().upsert(
            sample.profile.copy(axis = Axis.DISTANCE, goal = distance5k, targetDistanceMeters = null).toEntity(null, null),
        )
    }

    @Test
    fun `목표 변경 여정은 직전 Journey 종료 새 Journey StageState GOAL_CHANGE 이력을 한 트랜잭션에 저장한다`() =
        runTest {
            val sample = sample()
            account.seedJourneySample(sample)
            val oldState = requireNotNull(sample.stageState)
            val oldLadder = sample.stageLadders.single()
            val oldJourney = sample.journeys.single()
            val basisRun = sample.runs.single { it.kind == RunKind.CHALLENGE }
            assertEquals(oldJourney.id, oldState.journeyId)
            assertEquals(6, oldState.currentStageNumber)
            assertNull(oldJourney.endedAt)
            changeProfileTo5k(sample)

            // outbox까지 쓰지 못하면 Journey 종료·생성과 사다리·상태·이력을 하나도 남기지 않는다.
            val before = account.journeyRows()
            account.failOn("outbox")
            assertEquals(DomainResult.Failure(DomainError.Unavailable()), repository().prepareStart(request()))
            assertEquals(before, account.journeyRows())
            account.clearFailures("outbox")

            assertTrue(repository().prepareStart(request()) is DomainResult.Success)
            val now = clock.now()
            val state =
                account.db
                    .stageDao()
                    .getStage(owner)!!
                    .toDomain()
            val ladder =
                account.db
                    .stageLadderDao()
                    .get(state.ladderId.toString())!!
                    .toDomain()
            assertEquals(LadderSource.GOAL_CHANGE, ladder.source)
            assertEquals(oldLadder.id, ladder.previousLadderId)
            assertEquals(2, ladder.journeyIndex)
            assertEquals(1, ladder.firstStageNumber)
            assertEquals(Axis.DISTANCE, ladder.axis)
            assertEquals(5_000.0, ladder.targetDistanceMeters)
            assertEquals(basisRun.id, ladder.basisRunId)

            val journeys =
                account.db
                    .journeyDao()
                    .listJourneys(owner)
                    .map { it.toDomain() }
            assertEquals(2, journeys.size)
            assertEquals(
                oldJourney.copy(endedAt = now, endReason = JourneyEndReason.GOAL_CHANGE),
                journeys.single { it.id == oldJourney.id },
            )
            val journey = journeys.single { it.id != oldJourney.id }
            assertEquals(ladder.journeyId, journey.id)
            assertEquals(ladder.id, journey.ladderId)
            assertEquals(ladder.kind, journey.kind)
            assertEquals(Axis.DISTANCE, journey.axis)
            assertEquals(distance5k, journey.fixedGoal)
            assertEquals(ladder.maxStageNumber, journey.stageCount)
            assertEquals(JourneyStartBasis.GOAL_CHANGE, journey.startBasis)
            assertEquals(basisRun.id, journey.startBasisId)
            assertEquals(now, journey.startedAt)
            assertNull(journey.endedAt)

            val step = requireNotNull(calculator.stepAt(ladder, 1))
            assertEquals(
                oldState.copy(
                    currentStageNumber = 1,
                    reachedAt = now,
                    axis = Axis.DISTANCE,
                    maintenanceGoal = step.maintenanceGoal,
                    challengeGoal = step.challengeGoal,
                    targetPace = step.paceRange,
                    ladderId = ladder.id,
                    firstStageNumber = 1,
                    firstStageGoal = ladder.firstStageGoal,
                    journeyId = journey.id,
                    journeyKind = journey.kind,
                    belongingWeek = WeekCalendar.weekOf(now, clock.zoneId()),
                    weeklyCompletedRuns = state.weeklyCompletedRuns,
                ),
                state,
            )
            // 이번 주 완료 수는 새 여정에서도 그대로다(FR-034).
            assertEquals(oldState.weeklyCompletedRuns, state.weeklyCompletedRuns)

            val history =
                account.db
                    .stageDao()
                    .observeHistory(owner)
                    .first()
                    .single()
                    .toDomain()
            assertEquals(LadderReplacementReason.GOAL_CHANGE, history.reason)
            assertEquals(oldLadder.id, history.previousLadderId)
            assertEquals(ladder.id, history.newLadderId)
            assertEquals(oldJourney.id, history.previousJourneyId)
            assertEquals(journey.id, history.newJourneyId)
            assertEquals(journey.kind, history.newJourneyKind)
            assertEquals(6, history.previousLastStageNumber)
            assertEquals(1, history.newStartStageNumber)
            assertEquals(basisRun.id, history.referenceRunId)
            assertEquals(ladder.profileChangeId, history.profileChangeId)

            // 이전 여정 사다리·기록은 그대로 남는다.
            assertEquals(
                oldLadder,
                account.db
                    .stageLadderDao()
                    .get(oldLadder.id.toString())!!
                    .toDomain(),
            )
            sample.runs.forEach {
                assertEquals(
                    it.judgement,
                    account.db
                        .runDao()
                        .getAggregate(it.id.toString())!!
                        .toDomain()
                        .judgement,
                )
            }

            // 여정 종료·생성은 이력·상태와 같은 foundation mutation에 실린다.
            val mutation = account.outbox().single { it.kind == OutboxKind.FOUNDATION }
            val payload = Json.parseToJsonElement(mutation.payload).jsonObject
            val sent = payload.getValue("journeys").jsonArray.map { it.jsonObject }
            assertEquals(
                setOf(oldJourney.id.toString(), journey.id.toString()),
                sent.map { it.getValue("id").jsonPrimitive.content }.toSet(),
            )
            assertEquals(
                JourneyEndReason.GOAL_CHANGE.name,
                sent
                    .single {
                        it
                            .getValue(
                                "id",
                            ).jsonPrimitive.content == oldJourney.id.toString()
                    }.getValue("endReason")
                    .jsonPrimitive.content,
            )
            assertEquals(1, payload.getValue("ladderHistory").jsonArray.size)

            // 같은 입력으로 다시 준비해도 여정·이력·outbox를 더 만들지 않는다.
            val after = account.journeyRows()
            clock.advance(Duration.ofMinutes(1))
            assertTrue(repository().prepareStart(request()) is DomainResult.Success)
            assertEquals(after, account.journeyRows())
        }

    @Test
    fun `새 여정 뒤 도착한 이전 여정 도전의 통과는 완료만 인정하고 새 여정을 바꾸지 않는다`() = runTest { assertLateJudgement(completed = true) }

    @Test
    fun `새 여정 뒤 도착한 이전 여정 미완료 도전은 report가 통과여도 완료 false로 남고 새 여정을 바꾸지 않는다`() = runTest { assertLateJudgement(completed = false) }

    private suspend fun assertLateJudgement(completed: Boolean) {
        val sample = sample()
        val oldLadder = sample.stageLadders.single()
        val challenge = sample.runs.single { it.kind == RunKind.CHALLENGE }
        // 도전 판정이 오기 전 상태(5단계, 이번 주 완료 1)로 되돌린다. 근거는 통과한 도전이 없어 마지막 적용 측정이다.
        val pending = challenge.copy(judgement = Judgement.initial(), tracking = challenge.tracking.copy(completed = completed))
        assertTrue(pending.validate() is DomainResult.Success)
        assertEquals(true, pending.report?.passed)
        val oldStage = requireNotNull(pending.start.currentStageNumber)
        val oldStep = requireNotNull(calculator.stepAt(oldLadder, oldStage))
        val sampleGuide = sample.weeklyRunGuides.single()
        val guide = sampleGuide.copy(recognizedRunIds = sampleGuide.recognizedRunIds - pending.id)
        val oldState: StageState =
            requireNotNull(sample.stageState).copy(
                currentStageNumber = oldStage,
                reachedAt = pending.startedAt.minusSeconds(60),
                maintenanceGoal = oldStep.maintenanceGoal,
                challengeGoal = oldStep.challengeGoal,
                targetPace = oldStep.paceRange,
                weeklyCompletedRuns = guide.completedRuns,
            )
        val seeded =
            sample.copy(
                runs = sample.runs.map { if (it.id == pending.id) pending else it },
                weeklyRunGuides = listOf(guide),
            )
        account.seedJourneySample(seeded, state = oldState)
        val staleDecision = engine.applyJudgement(oldState, pending, JudgementContext(oldLadder, guide, clock.now()))
        assertEquals(completed, staleDecision.judgement.promotionApplied)

        changeProfileTo5k(sample)
        assertTrue(repository().prepareStart(request()) is DomainResult.Success)
        val changed =
            account.db
                .stageDao()
                .getStage(owner)!!
                .toDomain()
        assertNotEquals(oldLadder.id, changed.ladderId)
        assertEquals(1, changed.currentStageNumber)
        val laddersBefore = account.db.stageLadderDao().list(owner)
        val journeysBefore = account.db.journeyDao().listJourneys(owner)
        val historyBefore =
            account.db
                .stageDao()
                .observeHistory(owner)
                .first()
        val outboxBefore = account.outbox()

        clock.advance(Duration.ofMinutes(1))
        // 새 여정 전에 계산한 승급 결과를 넘겨도 저장소는 최신 Room 상태로 다시 판정한다.
        assertEquals(DomainResult.Success(Unit), repository().finalizeJudgement(pending.id, staleDecision))

        val actual =
            account.db
                .runDao()
                .getAggregate(pending.id.toString())!!
                .toDomain()
        assertEquals(
            Judgement(if (completed) JudgementStatus.PASSED else JudgementStatus.FAILED, clock.now(), false, completed),
            actual.judgement,
        )
        assertFalse(actual.judgement.promotionApplied)
        // 완료 여부는 승급 반영과 관계없이 원래 값 그대로다(FR-016).
        assertEquals(completed, actual.tracking.completed)
        assertEquals(pending.tracking, actual.tracking)
        assertEquals(pending.start, actual.start)
        assertEquals(
            changed.copy(weeklyCompletedRuns = changed.weeklyCompletedRuns + if (completed) 1 else 0),
            account.db
                .stageDao()
                .getStage(owner)!!
                .toDomain(),
        )
        assertEquals(laddersBefore, account.db.stageLadderDao().list(owner))
        assertEquals(journeysBefore, account.db.journeyDao().listJourneys(owner))
        assertEquals(
            historyBefore,
            account.db
                .stageDao()
                .observeHistory(owner)
                .first(),
        )
        val added = account.outbox().drop(outboxBefore.size)
        assertEquals(pending.id.toString(), added.single { it.kind == OutboxKind.RUN }.entityId)
        assertEquals(if (completed) 1 else 0, added.count { it.kind == OutboxKind.FOUNDATION })
    }
}
