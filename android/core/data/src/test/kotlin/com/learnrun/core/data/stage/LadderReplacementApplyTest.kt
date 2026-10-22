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
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Duration

/** T068: 교체 적용 자체(T072)와 분리해 실제 Room의 이전 사다리 판정 저장을 검증한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LadderReplacementApplyTest {
    private lateinit var account: TestAccount
    private lateinit var clock: FixedClock
    private lateinit var repository: StageRepositoryImpl
    private val engine = StageRuleEngineImpl()
    private val calculator = LadderCalculator()

    @Before
    fun setUp() {
        account = TestAccount.open()
        clock = FixedClock(RunFixtures.START.plusSeconds(7_200), RunFixtures.SEOUL)
        val ids = SeededIdGenerator(68)
        repository = StageRepositoryImpl(account.databases, OutboxWriter(ids), clock, engine, ids)
    }

    @After
    fun tearDown() = account.close()

    @Test
    fun `교체 전 도전의 늦은 통과는 완료만 인정하고 새 사다리와 시작 조건을 보존한다`() = runTest { assertLateJudgement(completed = true) }

    @Test
    fun `교체 전 미완료 도전은 report가 통과여도 완료 false와 새 사다리를 보존한다`() = runTest { assertLateJudgement(completed = false) }

    private suspend fun assertLateJudgement(completed: Boolean) {
        val sample = SampleRunGenerator.generate(SampleScenario.STAGE_LATE_OLD_LADDER_PASS, 68, clock, account.userId)
        val replacementState = requireNotNull(sample.stageState)
        val oldLadder = sample.stageLadders.single { it.id != replacementState.ladderId }
        val late = sample.runs.single { it.kind == RunKind.CHALLENGE && it.start.ladderId == oldLadder.id }
        val pending = late.copy(judgement = Judgement.initial(), tracking = late.tracking.copy(completed = completed))
        assertTrue(pending.validate() is DomainResult.Success)
        assertEquals(true, pending.report?.passed)
        assertEquals(JudgementStatus.PENDING, pending.judgement.status)
        val oldStage = requireNotNull(pending.start.currentStageNumber)
        val oldStep = requireNotNull(calculator.stepAt(oldLadder, oldStage))
        val oldState =
            replacementState.copy(
                currentStageNumber = oldStage,
                reachedAt = pending.startedAt.minusSeconds(60),
                ladderId = oldLadder.id,
                firstStageNumber = oldLadder.firstStageNumber,
                firstStageGoal = oldLadder.firstStageGoal,
                maintenanceGoal = oldStep.maintenanceGoal,
                challengeGoal = oldStep.challengeGoal,
                targetPace = oldStep.paceRange,
                assessmentId = requireNotNull(oldLadder.basisMeasurementId),
                weeklyCompletedRuns = 0,
            )
        val sampleGuide = sample.weeklyRunGuides.single()
        val initialGuide = sampleGuide.copy(recognizedRunIds = emptySet())
        val db = account.db
        val owner = account.userId.toString()
        db.withTransaction {
            db.userProfileDao().upsert(sample.profile.toEntity(null, null))
            db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
            db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
            sample.runs.filter { it.kind == RunKind.ASSESSMENT }.forEach { db.runDao().upsertAggregate(it.toAggregate()) }
            db.stageLadderDao().insert(oldLadder.toEntity())
            db.stageDao().upsertStage(oldState.toEntity())
            db.weeklyRunGuideDao().merge(initialGuide.toEntity())
            db.runDao().upsertAggregate(pending.toAggregate())
        }
        val originalRun = db.runDao().getAggregate(pending.id.toString())!!
        val staleDecision = engine.applyJudgement(oldState, pending, JudgementContext(oldLadder, initialGuide, clock.now()))
        assertEquals(completed, staleDecision.judgement.promotionApplied)

        val reservation = sample.ladderReservations.single { it.appliedLadderId == replacementState.ladderId }
        assertNotEquals(oldLadder.ladderReservationId, reservation.id)
        val newLadder =
            calculator.create(
                source = LadderSource.REASSESSMENT,
                axis = reservation.axis,
                targetDistanceMeters = null,
                firstGoal = requireNotNull(reservation.selectedFirstGoal),
                firstPace = reservation.recommendedPace,
                firstStageNumber = oldState.currentStageNumber + 1,
                basis = LadderBasis(account.userId, ladderReservationId = reservation.id, basisMeasurementId = reservation.measurementId),
                clock = FixedClock(requireNotNull(reservation.appliedAt), clock.zoneId()),
            )
        assertEquals(sample.stageLadders.single { it.id == replacementState.ladderId }, newLadder)
        assertNotEquals(oldLadder.id, newLadder.id)
        assertNotEquals(pending.goalSnapshot.goal, replacementState.maintenanceGoal)
        val beforeGuide = sampleGuide.copy(recognizedRunIds = sampleGuide.recognizedRunIds - pending.id)
        val beforeState = replacementState.copy(weeklyCompletedRuns = beforeGuide.completedRuns)
        // T072의 출발 교체를 대신 구현하지 않고, 기존 교체 fixture를 DAO로 저장한다.
        db.withTransaction {
            db.stageLadderDao().insert(newLadder.toEntity())
            sample.runs.filter { it.kind.isStageRun && it.id != pending.id }.forEach { db.runDao().upsertAggregate(it.toAggregate()) }
            db.stageDao().insertHistory(sample.ladderReplacements.map { it.toEntity() })
            db.weeklyRunGuideDao().merge(beforeGuide.toEntity())
            db.stageDao().upsertStage(beforeState.toEntity())
        }
        val laddersBefore = db.stageLadderDao().list(owner)
        val reservationsBefore = db.stageDao().listReservations(owner)
        val historyBefore = db.stageDao().observeHistory(owner).first()
        val otherRunsBefore = sample.runs.filter { it.id != pending.id }.map { db.runDao().getAggregate(it.id.toString()) }
        assertTrue(account.outbox().isEmpty())

        // 교체 전 계산한 승급 결과를 넘겨도 저장소는 최신 Room 상태와 실제 엔진으로 다시 판정한다.
        assertEquals(DomainResult.Success(Unit), repository.finalizeJudgement(pending.id, staleDecision))

        val saved = db.runDao().getAggregate(pending.id.toString())!!
        val original = originalRun.toDomain()
        val actual = saved.toDomain()
        assertEquals(
            Judgement(if (completed) JudgementStatus.PASSED else JudgementStatus.FAILED, clock.now(), false, completed),
            actual.judgement,
        )
        assertFalse(actual.judgement.promotionApplied)
        assertEquals(completed, actual.tracking.completed)
        assertEquals(original.start, actual.start)
        assertEquals(original.goalSnapshot, actual.goalSnapshot)
        assertEquals(original.tracking, actual.tracking)
        assertEquals(original.report, actual.report)
        assertEquals(original, actual.copy(judgement = original.judgement, syncState = original.syncState))
        val expectedIds = if (completed) beforeGuide.recognizedRunIds + pending.id else beforeGuide.recognizedRunIds
        val savedGuide = db.weeklyRunGuideDao().get(owner, beforeGuide.weekStart)!!.toDomain()
        assertEquals(
            beforeGuide.copy(recognizedRunIds = expectedIds, updatedAt = if (completed) clock.now() else beforeGuide.updatedAt),
            savedGuide,
        )
        assertEquals(beforeState.copy(weeklyCompletedRuns = expectedIds.size), db.stageDao().getStage(owner)!!.toDomain())
        assertEquals(laddersBefore, db.stageLadderDao().list(owner))
        assertEquals(reservationsBefore, db.stageDao().listReservations(owner))
        assertEquals(historyBefore, db.stageDao().observeHistory(owner).first())
        assertEquals(otherRunsBefore, sample.runs.filter { it.id != pending.id }.map { db.runDao().getAggregate(it.id.toString()) })

        val outbox = account.outbox()
        val runMutation = outbox.filter { it.kind == OutboxKind.RUN }.single()
        assertEquals(pending.id.toString(), runMutation.entityId)
        assertEquals("judgement", runMutation.section)
        val payload = Json.parseToJsonElement(runMutation.payload).jsonObject
        assertEquals(actual.judgement.status.name, payload.getValue("status").jsonPrimitive.content)
        assertEquals("false", payload.getValue("promotionApplied").jsonPrimitive.content)
        assertEquals(completed.toString(), payload.getValue("stageRunRecognized").jsonPrimitive.content)
        // 이번 주 완료 캐시 변경만 foundation에 남는다. 이전 사다리 승급이나 다른 run 영역은 쓰지 않는다.
        assertEquals(if (completed) 1 else 0, outbox.count { it.kind == OutboxKind.FOUNDATION })
        assertEquals(if (completed) 2 else 1, outbox.size)
        assertTrue(outbox.all { it.userId == owner })
        outbox.singleOrNull { it.kind == OutboxKind.FOUNDATION }?.let {
            assertEquals(newLadder.id.toString(), it.entityId)
            assertTrue(it.payload.contains(newLadder.id.toString()))
        }

        val stateAfter = db.stageDao().getStage(owner)
        val guideAfter = db.weeklyRunGuideDao().get(owner, beforeGuide.weekStart)
        val cursorAfter = db.stageRuleCursorDao().get(owner)
        clock.advance(Duration.ofMinutes(1))
        assertEquals(DomainResult.Success(Unit), repository.finalizeJudgement(pending.id, staleDecision))
        assertEquals(saved, db.runDao().getAggregate(pending.id.toString()))
        assertEquals(stateAfter, db.stageDao().getStage(owner))
        assertEquals(guideAfter, db.weeklyRunGuideDao().get(owner, beforeGuide.weekStart))
        assertEquals(cursorAfter, db.stageRuleCursorDao().get(owner))
        assertEquals(laddersBefore, db.stageLadderDao().list(owner))
        assertEquals(reservationsBefore, db.stageDao().listReservations(owner))
        assertEquals(historyBefore, db.stageDao().observeHistory(owner).first())
        assertEquals(otherRunsBefore, sample.runs.filter { it.id != pending.id }.map { db.runDao().getAggregate(it.id.toString()) })
        assertEquals(outbox, account.outbox())
    }
}
