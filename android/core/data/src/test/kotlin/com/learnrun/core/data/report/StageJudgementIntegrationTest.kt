package com.learnrun.core.data.report

import androidx.room.withTransaction
import com.learnrun.core.data.db.RunFixtures
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.stage.JudgementApplier
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.OutboxSections
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.report.ReportRecordMapper
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.report.ReportTracks
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * T080: 009 종료 처리의 저장 단계와 004 판정을 실제 구현끼리 잇는다.
 *
 * 009 종료 처리는 5단계에서 판정 엔진 결과를 [FinalReportWriterImpl]로 쓰고, 6단계 `StageJudgementRequest`는 앱 기본 바인딩이
 * 아무것도 하지 않는다. 004 [JudgementApplier]가 Room `runs` 변경을 감시해 report 저장 뒤 `finalizeJudgement`를 부르기 때문이다.
 * 이 테스트는 009가 004를 따로 부르지 않아도 기록 도전 통과가 승급으로 이어지는지(no-op 요청이 이 구조와 맞는지)와,
 * 추천 응답("알겠어요")이 report만 바꾸고 004 예약·스테이지·판정을 바꾸지 않는지(SC-004)를 본다.
 *
 * `FinalizeRunResultUseCase`(feature:report)는 core:data를 참조할 수 없어 여기서는 그 5단계(엔진 → writer)를 그대로 부른다.
 * 호출 순서와 no-op 요청은 feature:report `FinalizeRunResultUseCaseTest`가 본다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StageJudgementIntegrationTest {
    private lateinit var account: TestAccount
    private lateinit var sample: SampleBundle
    private lateinit var stages: StageRepositoryImpl
    private lateinit var runs: RunRepositoryImpl
    private lateinit var writer: FinalReportWriterImpl
    private lateinit var updates: ReportUpdateWriterImpl
    private val clock = FixedClock(RunFixtures.START.plusSeconds(7_200), RunFixtures.SEOUL)
    private val ids = SeededIdGenerator(80)
    private val stageEngine = StageRuleEngineImpl()
    private val reportEngine = ReportJudgementEngine(clock, ReportRules.from(ReportRuleSet.Default))
    private val markerGeneration = AtomicInteger()
    private val failures = CopyOnWriteArrayList<Throwable>()
    private val scope =
        CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, cause -> failures.add(cause) })

    @Before
    fun setUp() {
        account = TestAccount.open()
        val outbox = OutboxWriter(ids)
        stages = StageRepositoryImpl(account.databases, outbox, clock, stageEngine, ids)
        runs = RunRepositoryImpl(account.databases, outbox, clock, ids, RunCompletionNotifier(), account.consents(outbox, clock, ids))
        writer = FinalReportWriterImpl(account.databases, runs, ReportDetailRepositoryImpl(account.databases))
        updates = ReportUpdateWriterImpl(account.databases, runs)
        sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 80, clock, account.userId)
    }

    @After
    fun tearDown() =
        runBlocking {
            scope.coroutineContext[Job]!!.cancelAndJoin()
            account.close()
            assertTrue("관찰 실패가 앱 scope로 새면 안 된다: $failures", failures.isEmpty())
        }

    @Test
    fun `기록 도전 report를 저장하기만 하면 004가 판정을 확정하고 승급한다`() =
        runBlocking {
            seed()
            JudgementApplier(account.databases, stageEngine, stages, clock, scope).install()
            val run = challengeRun(100)
            store(run)
            marker()
            // report 전에는 004가 확정하지 않는다. 결과 화면은 "판정 중"이다(FR-036).
            assertEquals(JudgementStatus.PENDING, stored(run.id).judgement.status)
            assertEquals(5, stageNumber())

            // 판정 전(PENDING)에는 안내를 계산할 수 없다. "안내 없음"과 구분해 실패로 돌려준다.
            assertTrue(ResultLevelGuideSourceImpl(account.databases).evaluate(run, true) is DomainResult.Failure)

            finalizeReport(run.id)

            val saved = awaitFinal(run.id)
            assertTrue("009 판정 엔진이 통과로 계산해야 한다: ${saved.report}", saved.report!!.passed == true)
            assertEquals(JudgementStatus.PASSED, saved.judgement.status)
            assertTrue(saved.judgement.promotionApplied)
            assertEquals(6, stageNumber())
            val guide = ResultLevelGuideSourceImpl(account.databases).evaluate(saved, true).getOrNull()
            if (run.start.journeyKind == com.learnrun.core.domain.model.stage.JourneyKind.EXTEND) {
                val measured = requireNotNull(saved.report!!.fixedTimeDistanceMeasurement)
                assertTrue(measured.distanceMeters >= requireNotNull(run.goalSnapshot.goal!!.distanceMeters))
                assertEquals(measured.distanceMeters, requireNotNull(guide).basis!!.distanceMeters!!, 0.001)
            }
            guide?.levelStageNumber?.let { assertTrue(it > requireNotNull(stageNumber())) }
            // 확정 뒤 같은 기록에 두 번째 쓰기가 없는지는 표식 run이 확정될 때까지 기다린 뒤 본다.
            marker()
            assertEquals(1, judgementWrites(run.id))
        }

    @Test
    fun `추천에 알겠어요로 답해도 report만 바뀌고 예약·스테이지·판정은 그대로다`() =
        runBlocking {
            seed()
            JudgementApplier(account.databases, stageEngine, stages, clock, scope).install()
            val run = challengeRun(100)
            store(run)
            finalizeReport(run.id)
            val judged = awaitFinal(run.id)
            val recommendation = judged.report!!.recommendation!!
            // 범위 안 100%인 기록 도전 통과라 다음에도 기록 도전을 권한다. 그래도 004에는 넘기지 않는다.
            assertEquals(RecommendationKind.CHALLENGE, recommendation.kind)
            // 판정 확정이 일으킨 004 재스캔(승급 쓰기 포함)이 끝난 상태를 기준으로 잡는다.
            marker()
            val before = snapshot()
            val outboxBefore = account.outbox().map { it.mutationId }.toSet()

            // 결과 화면 "알겠어요"(feature:report RecommendationUpdates.acknowledge와 같은 변경).
            val answered =
                updates.update(run.id) { latest ->
                    latest.report!!.copy(recommendation = recommendation.copy(userChoice = "ACKNOWLEDGED", chosenAt = clock.now()))
                }
            assertEquals(DomainResult.Success(Unit), answered)
            marker()

            val after = stored(run.id)
            assertEquals("ACKNOWLEDGED", after.report!!.recommendation!!.userChoice)
            assertEquals(judged.judgement, after.judgement)
            assertEquals(before, snapshot())
            assertEquals(1, judgementWrites(run.id))
            // 표식 run을 빼면 새 outbox는 이 run의 report 영역뿐이다. 스테이지·예약·판정 쓰기가 없다.
            val added = account.outbox().filter { it.mutationId !in outboxBefore && it.entityId != MARKER_ID.toString() }
            assertTrue("$added", added.all { it.entityId == run.id.toString() && it.section == OutboxSections.REPORT })
            assertTrue(account.outbox().any { it.entityId == run.id.toString() && it.section == OutboxSections.REPORT })
        }

    // 009 종료 처리 5단계. 6단계(004 요청)는 앱 기본 바인딩이 no-op이라 부르지 않는다.
    private suspend fun finalizeReport(runId: Id) {
        val result = reportEngine.evaluate(run = stored(runId), fatigue = null, elevation = null)
        assertEquals(
            DomainResult.Success(Unit),
            writer.write(runId, ReportRecordMapper.toPortResult(result), ReportRecordMapper.toDetail(result)),
        )
    }

    private data class StageSnapshot(
        val state: Any?,
        val reservations: List<Any>,
        val goalReservations: List<Any>,
        val ladders: List<Any>,
    )

    private suspend fun snapshot(): StageSnapshot {
        val user = account.userId.toString()
        return StageSnapshot(
            state = account.db.stageDao().getStage(user),
            reservations = account.db.stageDao().listReservations(user),
            goalReservations = account.db.goalChangeReservationDao().listAll(user),
            ladders = account.db.stageLadderDao().list(user),
        )
    }

    private suspend fun stageNumber(): Int? =
        account.db
            .stageDao()
            .getStage(account.userId.toString())
            ?.currentStageNumber

    private suspend fun seed() {
        account.db.withTransaction {
            account.db.userProfileDao().upsert(sample.profile.toEntity(null, null))
            account.db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
            account.db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
            account.db.stageLadderDao().insert(sample.stageLadders.single().toEntity())
            // 30분 늘리기 여정 표본(T136)이라 001 Journey도 넣는다.
            account.db.journeyDao().upsertJourneys(sample.journeys.map { it.toEntity() })
            account.db.weeklyRunGuideDao().merge(sample.weeklyRunGuides.single().toEntity())
            account.db.stageDao().upsertStage(sample.stageState!!.toEntity())
        }
        assertEquals(5, stageNumber())
    }

    /**
     * 004 관찰자가 이 앞의 변경을 모두 처리했다는 신호. "일어나지 않았다"를 고정 delay 없이 확인하려고 쓴다.
     *
     * [JudgementApplier]는 scope를 주입받지만 Room 쿼리·invalidation 알림은 Room executor에서 돌아 테스트 dispatcher의 idle로는
     * 끝을 알 수 없다. 대신 004 관찰자는 수집기 하나에서 스캔을 순서대로 하므로, 지금 저장한 표식 run(측정이라 바로 NOT_APPLICABLE로
     * 확정)이 확정됐다면 그 앞의 변경으로 시작한 스캔은 모두 끝났다. 표식을 확정한 스캔도 시작 시점의 미확정 ID만 처리한다.
     * 같은 ID를 다시 저장하므로 끝난 시각을 바꿔 관찰자의 입력 중복 제거에 걸리지 않게 한다.
     */
    private suspend fun marker() {
        val base = RunFixtures.freshAssessmentRun(MARKER_ID, clock.now().minusSeconds(7_200))
        val run =
            base.copy(
                userId = account.userId,
                tracking =
                    base.tracking.copy(
                        endedAt = clock.now().minusSeconds(1).plusMillis(markerGeneration.incrementAndGet().toLong()),
                    ),
            )
        store(run)
        awaitFinal(run.id)
    }

    /**
     * report가 없는 종료 기록 도전. 경로는 009 표본(ReportTracks)으로 해당 단계의 목표 시간·거리를 실제로 채운다.
     * 사다리·시작 영역은 004 판정 테스트와 같게 맞춘다(004는 시작 영역 목표 페이스가 승급 단계와 같아야 승급한다).
     */
    private fun challengeRun(number: Int): RunRecord {
        val startedAt = clock.now().minusSeconds(7_200)
        val base = RunFixtures.freshAssessmentRun(RunFixtures.runId(number), startedAt)
        val state = sample.stageState!!
        val ladder = sample.stageLadders.single()
        val target = state.currentStageNumber + 1
        val step = LadderCalculator().stepAt(ladder, target)!!
        val goal = step.maintenanceGoal
        val durationMs = goal.durationMs ?: goal.targetTimeMs ?: 1_500_000L
        val center = (step.paceRange.fastSecPerKm + step.paceRange.slowSecPerKm) / 2
        val goalPace = goal.distanceMeters?.let { durationMs / it }
        val pace = minOf(center, goalPace ?: center) * 0.99
        val route = ReportTracks.route(startedAt, listOf(ReportTracks.Leg((durationMs / 1000).toInt(), pace)), 100.0)
        return base.copy(
            userId = account.userId,
            kind = RunKind.CHALLENGE,
            goalSnapshot = GoalSnapshot(GoalSnapshotKind.STAGE, step.maintenanceGoal, ladder.id, target, null, null),
            start =
                base.start.copy(
                    axis = ladder.axis,
                    targetDistanceMeters = ladder.targetDistanceMeters,
                    ladderId = ladder.id,
                    journeyId = ladder.journeyId,
                    journeyKind = ladder.kind,
                    stageRuleVersion = ladder.ruleVersion.takeIf { ladder.isJourney },
                    currentStageNumber = state.currentStageNumber,
                    selectedStageNumber = state.currentStageNumber,
                    challengeStageNumber = target,
                    challengeGoal = step.maintenanceGoal,
                    targetPace = step.paceRange,
                ),
            tracking =
                ReportTracks.tracking(route).copy(
                    durationGoalAchieved = true,
                    completed = true,
                    trackingEndReason = TrackingEndReason.GOAL,
                ),
            report = null,
        )
    }

    private suspend fun store(run: RunRecord) {
        assertTrue("유효한 fixture여야 한다: ${run.validate()}", run.validate() is DomainResult.Success)
        account.db.runDao().upsertAggregate(run.toAggregate())
    }

    private suspend fun stored(id: Id): RunRecord =
        account.db
            .runDao()
            .getAggregate(id.toString())!!
            .toDomain()

    private suspend fun awaitFinal(id: Id): RunRecord =
        withTimeout(10_000) {
            account.db
                .runDao()
                .observeAggregate(id.toString())
                .first { it != null && it.run.judgement.status != JudgementStatus.PENDING }!!
                .toDomain()
        }

    private suspend fun judgementWrites(id: Id) = account.outbox().count { it.entityId == id.toString() && it.section == "judgement" }

    private companion object {
        val MARKER_ID: Id = RunFixtures.runId(999)
    }
}
