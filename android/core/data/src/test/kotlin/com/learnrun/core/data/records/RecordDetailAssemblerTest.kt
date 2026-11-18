package com.learnrun.core.data.records

import app.cash.turbine.test
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.feedback.DefaultFeedbackRepository
import com.learnrun.core.data.feedback.FeedbackApi
import com.learnrun.core.data.feedback.FeedbackViewDto
import com.learnrun.core.data.feedback.StubConsentRepository
import com.learnrun.core.data.feedback.toEntity
import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.FixedTimeDistanceMeasurement
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.port.FeedbackEmptyReason
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncStatus
import com.learnrun.core.domain.records.FixedTimeDistanceState
import com.learnrun.core.domain.records.HoldDistanceDetail
import com.learnrun.core.domain.records.RecordVerdict
import com.learnrun.core.domain.records.RecordXpReader
import com.learnrun.core.domain.records.TargetDistanceState
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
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
import java.lang.reflect.Proxy
import java.time.Instant
import java.util.Optional
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RecordDetailAssemblerTest {
    private lateinit var account: TestAccount
    private val ai = MutableStateFlow<FeedbackView>(FeedbackView.Waiting)
    private var observations = 0
    private val feedback =
        object : FeedbackRepository {
            override fun observe(runId: RunId): Flow<FeedbackView> {
                observations++
                return ai
            }

            override suspend fun request(runId: RunId): DomainResult<Unit> = error("Records must never call request")

            override fun startResultPolling(
                runId: RunId,
                until: Instant,
                scope: CoroutineScope,
            ): Job = error("Records must never call startResultPolling")

            override suspend fun markResultOpened(
                runId: RunId,
                at: Instant,
            ): Instant = error("Records must never call markResultOpened")

            override suspend fun markShownOnResult(
                runId: RunId,
                at: Instant,
            ): Unit = error("Records must never call markShownOnResult")

            override suspend fun markHelpful(
                runId: RunId,
                at: Instant,
            ): DomainResult<Unit> = error("Records must never call markHelpful")

            override suspend fun syncChanges(): DomainResult<Unit> = error("Records must never call syncChanges")
        }

    @Test fun `보충한 심박으로 상세의 수집 간격 안내를 다시 계산한다`() {
        val run =
            RecordsScenarios
                .generate(RecordsScenario.DETAIL_EQUALS)
                .foundation.runs
                .last()

        fun sample(second: Long) =
            HeartRateSample(second.toInt(), run.startedAt.plusSeconds(second), 150, true, HeartRateSource.HEALTH_CONNECT)
        val sparse = run.copy(tracking = run.tracking.copy(heartRateSamples = listOf(sample(0), sample(20))))
        val assembler = RecordDetailAssembler()
        assertTrue(assembler.assemble(sparse, null, null, FeedbackView.Waiting, null).heartRateSparse)
        val filled = sparse.copy(tracking = sparse.tracking.copy(heartRateSamples = listOf(sample(0), sample(10), sample(20))))
        assertFalse(assembler.assemble(filled, null, null, FeedbackView.Waiting, null).heartRateSparse)
    }

    @Test fun `DETAIL_VERDICT reads the same basis as the result screen for each run kind`() {
        val run =
            RecordsScenarios
                .generate(RecordsScenario.DETAIL_EQUALS)
                .foundation.runs
                .last { it.report != null }
        val assembler = RecordDetailAssembler()

        fun verdict(record: RunRecord) = assembler.assemble(record, null, null, FeedbackView.Waiting, null).verdict
        val notApplicable = run.judgement.copy(status = JudgementStatus.NOT_APPLICABLE)
        val maintenance = run.copy(kind = RunKind.MAINTENANCE, judgement = notApplicable, report = run.report!!.copy(passed = false))
        assertEquals(RecordVerdict.FAILED, verdict(maintenance))
        assertEquals(RecordVerdict.PENDING, verdict(maintenance.copy(report = null)))
        val challenge = run.copy(kind = RunKind.CHALLENGE, judgement = run.judgement.copy(status = JudgementStatus.PASSED))
        assertEquals(RecordVerdict.PASSED, verdict(challenge.copy(report = run.report!!.copy(passed = false))))
        assertNull(verdict(maintenance.copy(kind = RunKind.ASSESSMENT)))
    }

    @Test fun `DETAIL_RESULT_SUMMARY carries saved rest, goal credit and end reason`() {
        val base =
            RecordsScenarios
                .generate(RecordsScenario.DETAIL_EQUALS)
                .foundation.runs
                .last()
        val at = base.startedAt
        val run =
            base.copy(
                kind = RunKind.MAINTENANCE,
                goalSnapshot = base.goalSnapshot.copy(goal = Goal(Axis.DURATION, durationMs = 600_000)),
                tracking =
                    base.tracking.copy(
                        elapsedMs = 620_000,
                        movingMs = 600_000,
                        endedAt = at.plusSeconds(620),
                        maxContinuousMovingMs = 600_000,
                        completed = true,
                        pauses = listOf(Pause(at.plusSeconds(360), at.plusSeconds(380), PauseKind.MANUAL)),
                        segments = emptyList(),
                        trackingEndReason = TrackingEndReason.GOAL,
                    ),
            )

        val summary = RecordDetailAssembler().assemble(run, null, null, FeedbackView.Waiting, null).resultSummary!!

        assertEquals(620_000L, summary.elapsedMs)
        assertEquals(20_000L, summary.restMs)
        assertTrue(summary.goal!!.isDuration)
        assertEquals(600_000.0, summary.goal!!.target, 0.0)
        assertEquals(600_000.0, summary.goal!!.actual!!, 0.0)
        assertEquals(true, summary.goal!!.achieved)
        assertEquals(TrackingEndReason.GOAL, summary.endReason)
    }

    @Before fun setUp() {
        account = TestAccount.open(RecordsScenarios.OWNER)
    }

    @After fun tearDown() = account.close()

    @Test fun `DETAIL_EQUALS reads all saved fields and projects cadence without changing outcomes`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.DETAIL_EQUALS)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.last()
            val before = account.db.runDao().getAggregate(run.id.toString())
            val entries = fixture.xpEntries[run.id]
            val repository = RecordsReadRepositoryImpl(account.databases, feedback, Optional.of(RecordXpReader { flowOf(entries) }))
            val detail = repository.observeDetail(run.id).first()!!
            assertEquals(run.start, detail.startConditions)
            assertEquals(run.goalSnapshot, detail.goalSnapshot)
            assertEquals(run.tracking.distanceMeters, detail.distanceMeters)
            assertEquals(run.tracking.elapsedMs, detail.elapsedMs)
            assertEquals(run.tracking.movingMs, detail.movingMs)
            assertEquals(
                com.learnrun.core.domain.report.RunResultSummary
                    .from(run),
                detail.resultSummary,
            )
            assertEquals(run.tracking.averagePaceSecPerKm, detail.averagePaceSecPerKm)
            assertEquals(run.tracking.splits, detail.splits)
            assertEquals(run.tracking.stepCount, detail.stepCount)
            assertEquals(run.report, detail.report)
            assertEquals(run.judgement, detail.judgement)
            assertEquals(run.report?.calories?.caloriesKcal, detail.calories.kcal)
            assertEquals(run.report?.calories?.weightSource ?: run.start.weightSource, detail.calories.weightSource)
            assertEquals(fixture.cadenceSummaries.single { it.runId == run.id }.avgSpm, detail.cadence!!.avgSpm, 0.00001)
            assertEquals(entries.orEmpty(), detail.xpEntries)
            assertTrue(detail.xpAvailable)
            account.db.userProfileDao().upsert(
                fixture.foundation.profile
                    .copy(currentWeightKg = 90.0)
                    .toEntity(revision = null, updatedAt = null),
            )
            val afterWeightChange = repository.observeDetail(run.id).first()!!
            assertEquals(detail.calories, afterWeightChange.calories)
            assertEquals(detail.startConditions, afterWeightChange.startConditions)
            assertEquals(before, account.db.runDao().getAggregate(run.id.toString()))
            assertTrue(account.outbox().isEmpty())
        }

    @Test fun `NO_CADENCE preserves stored pass and null cadence and missing reward data`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.NO_CADENCE)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.last()
            val detail = repository().observeDetail(run.id).first()!!
            assertNull(detail.cadence)
            assertEquals(run.report, detail.report)
            assertEquals(run.judgement, detail.judgement)
            assertFalse(detail.xpAvailable)
            assertTrue(detail.xpEntries.isEmpty())
        }

    @Test fun `PAST_LOWER_STAGE reads snapshot despite current stage and profile changes`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.PAST_LOWER_STAGE)
            account.db.seedRecords(fixture)
            fixture.foundation.stageState?.let {
                account.db.stageDao().upsertStage(it.toEntity())
            }
            val run = fixture.foundation.runs.last()
            val detail = repository().observeDetail(run.id).first()!!
            assertEquals(6, detail.startConditions.currentStageNumber)
            assertEquals(5, detail.startConditions.selectedStageNumber)
            assertEquals(run.goalSnapshot, detail.goalSnapshot)
        }

    @Test fun `ASSESSMENT_DETAIL reads late exertion from 003 measurement without rewriting report`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.KEEP_LADDER)
            account.db.seedRecords(fixture)
            val measurement = fixture.foundation.measurements.last { it.valid }
            val before = account.db.runDao().getAggregate(measurement.runId.toString())
            account.db.stageDao().upsertMeasurements(listOf(measurement.toEntity().copy(perceivedExertion = 4)))
            val detail = repository().observeDetail(measurement.runId).first()!!
            assertEquals(4, detail.assessment!!.perceivedExertion)
            assertEquals(before, account.db.runDao().getAggregate(measurement.runId.toString()))
        }

    @Test fun `DURATION_CONTINUOUS keeps total moving distinct from maximum and missing legacy values`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.DURATION_CONTINUOUS)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.last()
            val detail = repository().observeDetail(run.id).first()!!
            assertEquals(1_200_000L, detail.durationAxis!!.movingMs)
            assertEquals(600_000L, detail.durationAxis!!.maxContinuousMovingMs)
            assertEquals(false, detail.durationAxis!!.durationGoalAchieved)
            account.db.runDao().upsertAggregate(
                run.copy(tracking = run.tracking.copy(maxContinuousMovingMs = null, durationGoalAchieved = null)).toAggregate(),
            )
            val legacy = repository().observeDetail(run.id).first()!!
            assertNull(legacy.durationAxis!!.maxContinuousMovingMs)
            assertNull(legacy.durationAxis!!.durationGoalAchieved)
        }

    @Test fun `TARGET_DISTANCE distinguishes no report incomplete and measured without judging`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.RECORD_CALCULATING)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.last { it.start.axis == Axis.RECORD }
            assertEquals(TargetDistanceState.Calculating, repository().observeDetail(run.id).first()!!.targetDistance)
            val source =
                RecordsScenarios
                    .generate(RecordsScenario.DETAIL_EQUALS)
                    .foundation.runs
                    .last()
                    .report!!
            val incomplete = run.copy(report = source.copy(calories = null, targetDistanceMeasurement = null))
            account.db.runDao().upsertAggregate(incomplete.toAggregate())
            assertEquals(TargetDistanceState.Incomplete, repository().observeDetail(run.id).first()!!.targetDistance)
            val measurement =
                TargetDistanceMeasurement(run.id, 5000.0, 1_880_000, run.startedAt.plusSeconds(1880), RecordsScenarios.NOW, "report-1.0.0")
            account.db.runDao().upsertAggregate(
                incomplete.copy(report = incomplete.report!!.copy(targetDistanceMeasurement = measurement)).toAggregate(),
            )
            val measured = repository().observeDetail(run.id).first()!!
            assertEquals(TargetDistanceState.Measured(1_880_000), measured.targetDistance)
            assertEquals(run.judgement, measured.judgement)
        }

    @Test fun `LATE_FEEDBACK observes updates and HIDDEN carries no sentences without requests or polling`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.LATE_FEEDBACK)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.last()
            repository().observeDetail(run.id).test {
                assertEquals(FeedbackView.Waiting, awaitItem()!!.feedback)
                val ready = FeedbackView.Ready(listOf("저장된 문장"), false, RecordsScenarios.NOW, false)
                ai.value = ready
                assertEquals(ready, awaitItem()!!.feedback)
                ai.value = FeedbackView.Empty(FeedbackEmptyReason.HIDDEN)
                assertEquals(FeedbackView.Empty(FeedbackEmptyReason.HIDDEN), awaitItem()!!.feedback)
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(FeedbackView.Empty(FeedbackEmptyReason.HIDDEN), repository().observeDetail(run.id).first()!!.feedback)
            assertEquals(2, observations)
        }

    @Test fun `LATE_FEEDBACK actual 010 Room reader shows saved late text and suppresses hidden text`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.LATE_FEEDBACK)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.last()
            val api =
                Proxy.newProxyInstance(FeedbackApi::class.java.classLoader, arrayOf(FeedbackApi::class.java)) { _, method, _ ->
                    error("Records must not invoke feedback network: ${method.name}")
                } as FeedbackApi
            val sync =
                Proxy.newProxyInstance(SyncCoordinator::class.java.classLoader, arrayOf(SyncCoordinator::class.java)) { _, method, _ ->
                    check(method.name == "observeStatus")
                    flowOf(SyncStatus(SyncPhase.IDLE, 0, null, null))
                } as SyncCoordinator
            val actualFeedback =
                DefaultFeedbackRepository(
                    databases = account.databases,
                    api = api,
                    syncCoordinator = sync,
                    consents = StubConsentRepository(),
                    clock = RecordsScenarios.clock(),
                    scope = backgroundScope,
                    outbox = OutboxWriter(SeededIdGenerator(10066)),
                )
            val records = RecordsReadRepositoryImpl(account.databases, actualFeedback, Optional.empty())
            val generated =
                FeedbackViewDto(
                    runId = UUID.fromString(run.id.toString()),
                    status = "GENERATED",
                    sentences = listOf("늦게 저장된 문장"),
                    displayOnResult = false,
                    requestedAt = RecordsScenarios.NOW.minusSeconds(60),
                    generatedAt = RecordsScenarios.NOW,
                    revision = 1,
                    updatedAt = RecordsScenarios.NOW,
                )
            account.db.feedbackDao().upsertResult(generated.toEntity()!!)
            val ready = records.observeDetail(run.id).first()!!.feedback as FeedbackView.Ready
            assertEquals(generated.sentences, ready.sentences)
            account.db.feedbackDao().upsertResult(generated.copy(status = "HIDDEN", revision = 2).toEntity()!!)
            assertTrue(
                account.db
                    .feedbackDao()
                    .observeResult(run.id.toString())
                    .first()!!
                    .sentences
                    .isEmpty(),
            )
            assertEquals(FeedbackView.Empty(FeedbackEmptyReason.HIDDEN), records.observeDetail(run.id).first()!!.feedback)
            assertEquals(FeedbackView.Empty(FeedbackEmptyReason.HIDDEN), records.observeDetail(run.id).first()!!.feedback)
            assertNull(account.db.feedbackDao().getReaction(run.id.toString()))
            assertTrue(account.outbox().none { it.section == "feedback-reaction" })
        }

    @Test fun `CADENCE_FRESH projects changed samples rather than returning cached old revision`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.DETAIL_EQUALS)
            account.db.seedRecords(fixture)
            val run = fixture.foundation.runs.last()
            val aggregate = account.db.runDao().getAggregate(run.id.toString())!!
            repository().observeDetail(run.id).first()
            val changed =
                aggregate.copy(
                    run = aggregate.run.copy(sync = aggregate.run.sync.copy(trackingLocalRevision = 10)),
                    cadenceSamples = aggregate.cadenceSamples.map { it.copy(spm = 180.0) },
                )
            account.db.runDao().upsertAggregate(changed)
            assertEquals(
                180.0,
                repository()
                    .observeDetail(run.id)
                    .first()!!
                    .cadence!!
                    .avgSpm,
                0.0,
            )
        }

    @Test fun `DETAIL_ISOLATION rejects foreign active and deleted runs and clears on logout`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.DETAIL_EQUALS)
            account.db.seedRecords(fixture)
            val foreign = fixture.otherUser.runs.last()
            account.db.runDao().upsertAggregate(foreign.toAggregate())
            assertNull(repository().observeDetail(foreign.id).first())
            val run = fixture.foundation.runs.last()
            account.db.runDao().upsertAggregate(run.copy(tracking = run.tracking.copy(endedAt = null)).toAggregate())
            assertNull(repository().observeDetail(run.id).first())
            account.db.runDao().deleteRun(run.id.toString())
            assertNull(repository().observeDetail(run.id).first())
            account.databases.lock()
            assertNull(repository().observeDetail(run.id).first())
        }

    @Test fun `JOURNEY_DETAIL 늘리기는 report 유무와 저장 행으로 고정 시간 안 거리 상태를 나눈다`() {
        val extend = journeyRun(JourneyKind.EXTEND, Axis.DURATION)
        val assembler = RecordDetailAssembler()

        fun detail(record: RunRecord) = assembler.assemble(record, null, null, FeedbackView.Waiting, null)
        assertEquals(FixedTimeDistanceState.Calculating, detail(extend.copy(report = null)).fixedTimeDistance)
        assertEquals(FixedTimeDistanceState.Incomplete, detail(extend).fixedTimeDistance)
        val measured = detail(extend.copy(report = extend.report!!.copy(fixedTimeDistanceMeasurement = fixedTime(extend))))
        assertEquals(FixedTimeDistanceState.Measured(FIXED_DURATION_MS, 4_500.0, 4_600.0), measured.fixedTimeDistance)
        assertEquals(JourneyKind.EXTEND, measured.startConditions.journeyKind)
        assertEquals(extend.start.journeyId, measured.startConditions.journeyId)
        // 늘리기는 시간 고정이라 전체 이동·최대 연속 줄도 같이 보이고, 목표 거리 실측·버티기 거리는 없다.
        assertEquals(extend.tracking.movingMs, measured.durationAxis!!.movingMs)
        assertNull(measured.targetDistance)
        assertNull(measured.holdDistance)
    }

    @Test fun `JOURNEY_DETAIL 버티기는 거리 고정이면 가장 긴 연속 구간 거리, 시간 고정이면 연속 시간 줄을 채운다`() {
        val assembler = RecordDetailAssembler()

        fun detail(record: RunRecord) = assembler.assemble(record, null, null, FeedbackView.Waiting, null)
        val holdDistance = journeyRun(JourneyKind.HOLD, Axis.DISTANCE)
        val distance = detail(holdDistance.copy(tracking = holdDistance.tracking.copy(maxContinuousDistanceMeters = 3_200.0)))
        assertEquals(HoldDistanceDetail(3_200.0), distance.holdDistance)
        assertNull(distance.durationAxis)
        assertNull(distance.targetDistance)
        assertNull(distance.fixedTimeDistance)
        // 값이 비어 있어도 줄은 남기고 화면이 "정보 없음"으로 보인다. 총 거리로 채우지 않는다.
        assertEquals(HoldDistanceDetail(null), detail(holdDistance).holdDistance)
        val holdDuration = detail(journeyRun(JourneyKind.HOLD, Axis.DURATION))
        assertTrue(holdDuration.durationAxis != null)
        assertNull(holdDuration.holdDistance)
        assertNull(holdDuration.fixedTimeDistance)
    }

    @Test fun `JOURNEY_DETAIL 축 판단은 journeyKind를 먼저 보고 1_6_0 전 run은 저장된 축을 쓴다`() {
        val assembler = RecordDetailAssembler()

        fun detail(record: RunRecord) = assembler.assemble(record, null, null, FeedbackView.Waiting, null)
        val reduce = journeyRun(JourneyKind.REDUCE, Axis.DISTANCE)
        assertEquals(TargetDistanceState.Calculating, detail(reduce.copy(report = null)).targetDistance)
        assertEquals(TargetDistanceState.Incomplete, detail(reduce).targetDistance)
        assertNull(detail(reduce).durationAxis)
        assertNull(detail(reduce).holdDistance)
        val legacy = journeyRun(JourneyKind.EXTEND, Axis.DURATION)
        val legacyStart = legacy.start.copy(journeyId = null, journeyKind = null, stageRuleVersion = null)
        val legacyRecord = legacy.copy(start = legacyStart.copy(axis = Axis.RECORD))
        assertEquals(TargetDistanceState.Incomplete, detail(legacyRecord).targetDistance)
        val legacyDuration = detail(legacy.copy(start = legacyStart))
        assertTrue(legacyDuration.durationAxis != null)
        assertNull(legacyDuration.fixedTimeDistance)
        val legacyDistance = detail(legacy.copy(start = legacyStart.copy(axis = Axis.DISTANCE)))
        assertNull(legacyDistance.targetDistance)
        assertNull(legacyDistance.holdDistance)
        assertNull(legacyDistance.durationAxis)
    }

    @Test fun `JOURNEY_DETAIL 저장된 고정 시간 안 거리 행을 Room에서 읽고 현재 여정이 바뀌어도 당시 값을 그대로 보인다`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.DETAIL_EQUALS)
            account.db.seedRecords(fixture)
            val extend = journeyRun(JourneyKind.EXTEND, Axis.DURATION, fixture.foundation.runs.last { it.report != null })
            val stored = extend.copy(report = extend.report!!.copy(fixedTimeDistanceMeasurement = fixedTime(extend)))
            account.db.runDao().upsertAggregate(stored.toAggregate())
            val detail = repository().observeDetail(stored.id).first()!!
            assertEquals(FixedTimeDistanceState.Measured(FIXED_DURATION_MS, 4_500.0, 4_600.0), detail.fixedTimeDistance)
            assertEquals(stored.start, detail.startConditions)
            fixture.foundation.stageState?.let {
                account.db.stageDao().upsertStage(it.copy(currentStageNumber = it.currentStageNumber + 3).toEntity())
            }
            val after = repository().observeDetail(stored.id).first()!!
            assertEquals(detail.startConditions, after.startConditions)
            assertEquals(detail.fixedTimeDistance, after.fixedTimeDistance)
        }

    private fun journeyRun(
        kind: JourneyKind,
        axis: Axis,
        base: RunRecord =
            RecordsScenarios
                .generate(RecordsScenario.DETAIL_EQUALS)
                .foundation.runs
                .last { it.report != null },
    ): RunRecord {
        val goal =
            if (axis == Axis.DURATION) {
                Goal(Axis.DURATION, durationMs = FIXED_DURATION_MS, distanceMeters = if (kind == JourneyKind.EXTEND) 4_600.0 else null)
            } else {
                Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = if (kind == JourneyKind.REDUCE) 1_800_000L else null)
            }
        return base.copy(
            kind = RunKind.CHALLENGE,
            start =
                base.start.copy(
                    axis = axis,
                    journeyId = JOURNEY_ID,
                    journeyKind = kind,
                    stageRuleVersion = "stage-2.0.0",
                    currentStageNumber = 3,
                    selectedStageNumber = 3,
                ),
            goalSnapshot = base.goalSnapshot.copy(goal = goal),
            tracking = base.tracking.copy(maxContinuousDistanceMeters = null),
            report = base.report!!.copy(targetDistanceMeasurement = null, fixedTimeDistanceMeasurement = null),
        )
    }

    private fun fixedTime(run: RunRecord) =
        FixedTimeDistanceMeasurement(
            run.id,
            FIXED_DURATION_MS,
            4_500.0,
            run.startedAt.plusSeconds(1_800),
            RecordsScenarios.NOW,
            "report-1.3.0",
        )

    private companion object {
        const val FIXED_DURATION_MS = 1_800_000L
        val JOURNEY_ID = Id(UUID.fromString("7d0c6b2a-3f1e-4a5b-9c8d-1e2f3a4b5c6d"))
    }

    private fun repository() = RecordsReadRepositoryImpl(account.databases, feedback, Optional.empty())
}
