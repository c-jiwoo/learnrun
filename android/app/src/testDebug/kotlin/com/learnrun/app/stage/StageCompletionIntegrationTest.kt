package com.learnrun.app.stage

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.room.withTransaction
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.report.FinalReportWriterImpl
import com.learnrun.core.data.report.ReportDetailRepositoryImpl
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.stage.JudgementApplier
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.fatigue.FatigueFinalizer
import com.learnrun.core.domain.interval.IntervalPlanInput
import com.learnrun.core.domain.interval.IntervalPlanner
import com.learnrun.core.domain.interval.IntervalPolicy
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.ReportRecordMapper
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.StoredGapSource
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.tracking.ContinuousMovingTracker
import com.learnrun.core.domain.tracking.FinishReason
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryConsentRepository
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.report.FakeElevationRepository
import com.learnrun.core.fixtures.tracking.FakeRunEngine
import com.learnrun.core.fixtures.tracking.ReplayClock
import com.learnrun.feature.report.navigation.ReportEntry
import com.learnrun.feature.report.usecase.FinalizeOutcome
import com.learnrun.feature.report.usecase.FinalizeRunResultUseCase
import com.learnrun.feature.report.usecase.StageJudgementRequest
import com.learnrun.feature.report.usecase.WatchReceiptStatus
import com.learnrun.feature.tracking.engine.RunContext
import com.learnrun.feature.tracking.engine.TrackingFinalizer
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** T088: feature 간 의존을 추가하지 않고 app에서 006 → 007/009 → Room → 004를 연결한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class StageCompletionIntegrationTest {
    private val owner = Id(UUID.randomUUID())
    private val clock = FixedClock(Instant.parse("2026-10-20T09:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val ids = SeededIdGenerator(88)
    private val failures = CopyOnWriteArrayList<Throwable>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> failures.add(e) })
    private val completions = CopyOnWriteArrayList<Id>()
    private lateinit var directory: File
    private lateinit var context: Context
    private lateinit var databases: UserDatabaseProvider
    private lateinit var sample: SampleBundle
    private lateinit var runs: RunRepositoryImpl
    private lateinit var stages: StageRepositoryImpl
    private lateinit var applier: JudgementApplier
    private lateinit var writer: FinalReportWriterImpl
    private lateinit var details: ReportDetailRepositoryImpl
    private lateinit var finalize: FinalizeRunResultUseCase
    private val reportEngine = ReportJudgementEngine(clock, ReportRules.from(ReportRuleSet.Default))

    @Before
    fun setUp(): Unit =
        runBlocking {
            directory = Files.createTempDirectory("s88-").toFile()
            context = DatabaseContext(RuntimeEnvironment.getApplication(), directory)
            databases = UserDatabaseProvider(context)
            val db = databases.open(owner)
            val outbox = OutboxWriter(ids)
            val engine = StageRuleEngineImpl()
            runs =
                RunRepositoryImpl(
                    databases,
                    outbox,
                    clock,
                    ids,
                    RunCompletionNotifier(),
                    InMemoryConsentRepository(owner, clock, ids, emptyMap()),
                )
            stages = StageRepositoryImpl(databases, outbox, clock, engine, ids)
            sample = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, 42, clock, owner)
            db.withTransaction {
                db.userProfileDao().upsert(sample.profile.toEntity(null, null))
                db.stageDao().upsertMeasurements(sample.measurements.map { it.toEntity() })
                db.stageDao().upsertReservations(sample.ladderReservations.map { it.toEntity() })
                db.stageLadderDao().insert(sample.stageLadders.single().toEntity())
                db.weeklyRunGuideDao().merge(sample.weeklyRunGuides.single().toEntity())
                db.stageDao().upsertStage(sample.stageState!!.toEntity())
            }
            details = ReportDetailRepositoryImpl(databases)
            writer = FinalReportWriterImpl(databases, runs, details)
            finalize =
                FinalizeRunResultUseCase(
                    runs,
                    WatchReceiptStatus { true },
                    FakeElevationRepository(FakeElevationRepository.Behavior.Unavailable),
                    object : FatigueFinalizer {
                        override suspend fun finish(runId: Id) = DomainResult.Failure(DomainError.Unavailable())
                    },
                    reportEngine,
                    writer,
                    // 앱 기본 바인딩과 같다. 승급은 report 저장의 Room 알림만으로 일어나야 한다.
                    StageJudgementRequest {},
                    StoredGapSource { DomainResult.Success(null) },
                    ReportRuleSet.Default,
                )
            scope.launch(start = CoroutineStart.UNDISPATCHED) { runs.completedEvents.collect { completions += it.runId } }
            applier = JudgementApplier(databases, engine, stages, clock, scope)
            applier.install()
        }

    @After
    fun tearDown(): Unit =
        runBlocking {
            scope.coroutineContext[Job]!!.cancelAndJoin()
            databases.lock()
            context.deleteDatabase(UserDatabaseProvider.fileName(owner))
            assertTrue("관찰자 예외: $failures", failures.isEmpty())
            assertTrue(directory.delete())
        }

    @Test
    fun delayedPass(): Unit =
        runBlocking {
            val run = start(RunKind.CHALLENGE)
            val tracking = tracking(run)
            assertEquals(true, tracking.completed)
            success(runs.finish(run.id, TrackingResult(tracking)))
            barrier()
            assertNull(stored(run.id).report)
            assertEquals(JudgementStatus.PENDING, stored(run.id).judgement.status)
            progress(5, emptySet())

            val outcome = finalize(run.id, ReportEntry.FINISH)
            assertTrue("$outcome", outcome is FinalizeOutcome.Finalized)
            val saved = awaitFinal(run.id)
            assertEquals(true, saved.report!!.passed)
            assertEquals(1.0, saved.report!!.inRangeTimeRatio!!, 0.0001)
            assertEquals(JudgementStatus.PASSED, saved.judgement.status)
            assertTrue(saved.judgement.promotionApplied)
            assertEquals(true, saved.judgement.stageRunRecognized)
            assertEquals(run.start, saved.start)
            progress(6, setOf(run.id))
            assertNotNull(details.get(run.id).getOrNull())

            val result = (outcome as FinalizeOutcome.Finalized).result
            val detail = details.get(run.id)
            assertEquals(FinalizeOutcome.AlreadyFinalized, finalize(run.id, ReportEntry.FINISH))
            assertEquals(FinalizeOutcome.Reopened, finalize(run.id, ReportEntry.RECORDS))
            assertTrue(runs.finish(run.id, TrackingResult(tracking)) is DomainResult.Failure)
            success(writer.write(run.id, ReportRecordMapper.toPortResult(result), ReportRecordMapper.toDetail(result)))
            success(stages.finalizeJudgement(run.id, StageDecision(saved.judgement, null)))
            assertSame(applier.install(), applier.install())
            barrier()
            assertEquals(saved, stored(run.id))
            assertEquals(detail, details.get(run.id))
            progress(6, setOf(run.id))
            assertEquals(1, judgementWrites(run.id))
            assertEquals(1, completions.count { it == run.id })

            // 실제 파일을 다시 열어 시작 조건·확정 결과·진행이 보존되는지도 확인한다.
            scope.coroutineContext[Job]!!.cancelAndJoin()
            databases.lock()
            databases.open(owner)
            assertEquals(saved, stored(run.id))
            assertEquals(detail, details.get(run.id))
            progress(6, setOf(run.id))
        }

    @Test
    fun higherTargetPass(): Unit =
        runBlocking {
            // 2026-11-05: 5단계에서 7단계를 골라 24분을 채우고 통과하면 7단계까지 오른다.
            val run = start(RunKind.CHALLENGE, challengeTarget = 7)
            assertEquals(7, run.start.challengeStageNumber)
            val tracking = tracking(run, seconds = 1440)
            assertEquals(true, tracking.completed)
            success(runs.finish(run.id, TrackingResult(tracking)))
            assertTrue(finalize(run.id, ReportEntry.FINISH) is FinalizeOutcome.Finalized)
            val saved = awaitFinal(run.id)
            assertEquals(true, saved.report!!.passed)
            assertEquals(JudgementStatus.PASSED, saved.judgement.status)
            assertTrue(saved.judgement.promotionApplied)
            assertEquals(run.start, saved.start)
            progress(7, setOf(run.id))
        }

    @Test
    fun incompleteAndFailed(): Unit =
        runBlocking {
            val incomplete = start(RunKind.CHALLENGE)
            val short = tracking(incomplete, seconds = 600)
            assertEquals(false, short.completed)
            success(runs.finish(incomplete.id, TrackingResult(short)))
            assertTrue(finalize(incomplete.id, ReportEntry.FINISH) is FinalizeOutcome.Finalized)
            val rejected = awaitFinal(incomplete.id)
            // 페이스가 좋아도 목표 양을 못 채우면 승급·완료 인정은 없다(006 FR-039, 004 FR-011).
            // 009 통과도 목표 양 완료를 전제로 해서 실패다(009 FR-003, report-1.2.0).
            assertEquals(false, rejected.report!!.passed)
            assertEquals(JudgementStatus.FAILED, rejected.judgement.status)
            assertEquals(false, rejected.judgement.stageRunRecognized)
            assertFalse(rejected.judgement.promotionApplied)
            progress(5, emptySet())

            val failed = start(RunKind.CHALLENGE)
            val slow = tracking(failed, paceMultiplier = 1.5)
            assertEquals(true, slow.completed)
            success(runs.finish(failed.id, TrackingResult(slow)))
            assertTrue(finalize(failed.id, ReportEntry.FINISH) is FinalizeOutcome.Finalized)
            val saved = awaitFinal(failed.id)
            assertEquals(false, saved.report!!.passed)
            assertEquals(JudgementStatus.FAILED, saved.judgement.status)
            assertEquals(true, saved.judgement.stageRunRecognized)
            assertFalse(saved.judgement.promotionApplied)
            assertEquals(failed.start, saved.start)
            progress(5, setOf(failed.id))
        }

    @Test
    fun intervalCompletion(): Unit =
        runBlocking {
            val run = start(RunKind.INTERVAL)
            val plan =
                requireNotNull(
                    IntervalPlanner
                        .build(
                            IntervalPlanInput(
                                selectedKind = RunKind.INTERVAL,
                                source = IntervalSource.USER_SELECTED,
                                experience = requireNotNull(sample.profile.experience),
                                selectedStageNumber = requireNotNull(run.start.selectedStageNumber),
                                stageTargetPace = requireNotNull(run.start.targetPace),
                                mode = run.mode,
                                heartRateBasis = null,
                            ),
                        ).getOrNull(),
                )
            // 센서·시간 입력만 제어한다. 구간 전환과 finalize는 실제 007 정책이다.
            val replay = FakeRunEngine(run.start, run.kind, IntervalPolicy, plan, clock = ReplayClock(run.startedAt))
            replay.begin()
            replay.speedMps = 1000.0 /
                requireNotNull(plan.segments.first { it.targetPace != null }.targetPace).let {
                    (it.fastSecPerKm + it.slowSecPerKm) / 2
                }
            val seconds = (plan.segments.sumOf { it.plannedMs } / 1000).toInt()
            replay.advanceSeconds(seconds)
            val base = tracking(run, seconds)
            assertNull(base.completed)
            val finished = IntervalPolicy.finalize(replay.decisions.last().state, base, FinishReason.USER).tracking
            assertEquals(true, finished.completed)
            assertEquals(true, finished.intervalSummary!!.completed)
            assertEquals(true, finished.intervalSummary!!.passed)
            success(runs.finish(run.id, TrackingResult(finished)))
            val recognized = awaitFinal(run.id)
            assertEquals(JudgementStatus.NOT_APPLICABLE, recognized.judgement.status)
            assertEquals(true, recognized.judgement.stageRunRecognized)
            assertFalse(recognized.judgement.promotionApplied)
            assertTrue(finalize(run.id, ReportEntry.FINISH) is FinalizeOutcome.Finalized)
            barrier()
            val saved = stored(run.id)
            assertEquals(true, saved.report!!.passed)
            assertEquals(finished, saved.tracking.copy(gapSplits = finished.gapSplits))
            assertEquals(run.start, saved.start)
            progress(5, setOf(run.id))
            assertEquals(1, judgementWrites(run.id))
        }

    private suspend fun start(
        kind: RunKind,
        challengeTarget: Int = sample.stageState!!.currentStageNumber + 1,
    ): RunRecord {
        val id = ids.newId()
        val assessment = sample.runs.first { it.kind == RunKind.ASSESSMENT }
        val state = sample.stageState!!
        val ladder = sample.stageLadders.single()
        val target = if (kind == RunKind.CHALLENGE) challengeTarget else state.currentStageNumber
        val step = LadderCalculator().stepAt(ladder, target)!!
        val goal =
            if (kind == RunKind.ASSESSMENT) {
                assessment.goalSnapshot
            } else {
                GoalSnapshot(GoalSnapshotKind.STAGE, step.maintenanceGoal, ladder.id, target, null, null)
            }
        val snapshot =
            if (kind == RunKind.ASSESSMENT) {
                assessment.start.copy(runId = id)
            } else {
                assessment.start.copy(
                    runId = id,
                    axis = ladder.axis,
                    targetDistanceMeters = ladder.targetDistanceMeters,
                    ladderId = ladder.id,
                    currentStageNumber = state.currentStageNumber,
                    selectedStageNumber = state.currentStageNumber,
                    challengeStageNumber = if (kind == RunKind.CHALLENGE) target else null,
                    challengeGoal = if (kind == RunKind.CHALLENGE) step.maintenanceGoal else null,
                    targetPace = step.paceRange,
                )
            }
        val startedAt = clock.now().minusSeconds(3600)
        val date = RunCalendar.localDateOf(startedAt, clock.zoneId())
        success(
            runs.start(
                StartRequest(
                    id,
                    kind,
                    goal,
                    RunMode.PHONE,
                    assessment.phonePosition,
                    null,
                    false,
                    startedAt = startedAt,
                    startSnapshot =
                        snapshot.copy(
                            zoneId = clock.zoneId(),
                            localDate = date,
                            belongingWeek = RunCalendar.belongingWeekOf(date),
                            autoPause = false,
                        ),
                ),
            ),
        )
        return stored(id)
    }

    private fun tracking(
        run: RunRecord,
        seconds: Int = 1320,
        paceMultiplier: Double = 1.0,
    ): Tracking {
        val continuous = ContinuousMovingTracker.forRun(run.kind, run.goalSnapshot)
        continuous.add(seconds * 1000L)
        val pace = run.start.targetPace?.let { (it.fastSecPerKm + it.slowSecPerKm) / 2 } ?: 420.0
        val metersPerSecond = 1000.0 / (pace * paceMultiplier)
        // 일정 속도 GNSS 표본. 위도 0의 대권 거리로 009가 실제 1분 창 페이스를 계산한다.
        val route =
            (0..seconds).map { second ->
                RoutePoint(
                    second,
                    run.startedAt.plusSeconds(second.toLong()),
                    Math.toDegrees(second * metersPerSecond / 6_371_000.0),
                    0.0,
                    null,
                    3.0,
                )
            }
        val draft =
            Tracking.empty().copy(
                elapsedMs = seconds * 1000L,
                movingMs = seconds * 1000L,
                maxContinuousMovingMs = continuous.maxContinuousMovingMs,
                durationGoalAchieved = continuous.goalAchieved,
                distanceMeters = seconds * metersPerSecond,
                routePoints = route,
            )
        return TrackingFinalizer.finalize(
            draft,
            RunContext.of(run),
            run.startedAt.plusSeconds(seconds.toLong()),
            FinishReason.USER,
            null,
            emptyList(),
            TrackingRuleConfig.DEFAULT,
        )
    }

    /** report 없는 도전 앞뒤로 실제 관찰자가 한 번 처리하도록 측정 기록을 표식으로 쓴다. */
    private suspend fun barrier() {
        val marker = start(RunKind.ASSESSMENT)
        success(runs.finish(marker.id, TrackingResult(tracking(marker, 60))))
        assertEquals(JudgementStatus.NOT_APPLICABLE, awaitFinal(marker.id).judgement.status)
    }

    private suspend fun stored(id: Id): RunRecord = requireNotNull(runs.observe(id).first())

    private suspend fun awaitFinal(id: Id): RunRecord =
        withTimeout(10_000) {
            requireNotNull(runs.observe(id).first { it != null && it.judgement.status != JudgementStatus.PENDING })
        }

    private suspend fun progress(
        stage: Int,
        recognized: Set<Id>,
    ) {
        val state =
            databases
                .require()
                .stageDao()
                .getStage(owner.toString())!!
                .toDomain()
        val guide =
            databases
                .require()
                .weeklyRunGuideDao()
                .get(owner.toString(), state.belongingWeek)!!
                .toDomain()
        assertEquals(stage, state.currentStageNumber)
        assertEquals(recognized.size, state.weeklyCompletedRuns)
        assertEquals(recognized, guide.recognizedRunIds)
        assertEquals(recognized.size, guide.completedRuns)
        assertEquals(3, guide.weeklyFrequency)
    }

    private suspend fun judgementWrites(id: Id) =
        databases.require().outboxDao().listAll().count {
            it.entityId == id.toString() && it.section == "judgement"
        }

    private fun success(result: DomainResult<*>) = assertTrue("$result", result is DomainResult.Success)

    /** 실제 파일·WAL을 사용하되 Windows Robolectric의 긴 생성 경로만 피한다. */
    private class DatabaseContext(
        base: Context,
        private val directory: File,
    ) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this

        override fun getDatabasePath(name: String): File = File(directory, name)

        override fun openOrCreateDatabase(
            name: String,
            mode: Int,
            factory: SQLiteDatabase.CursorFactory?,
        ): SQLiteDatabase = openOrCreateDatabase(name, mode, factory, null)

        override fun openOrCreateDatabase(
            name: String,
            mode: Int,
            factory: SQLiteDatabase.CursorFactory?,
            errorHandler: DatabaseErrorHandler?,
        ): SQLiteDatabase =
            SQLiteDatabase.openOrCreateDatabase(getDatabasePath(name).absolutePath, factory, errorHandler).also {
                if (mode and MODE_ENABLE_WRITE_AHEAD_LOGGING != 0) it.enableWriteAheadLogging()
            }

        override fun deleteDatabase(name: String): Boolean = SQLiteDatabase.deleteDatabase(getDatabasePath(name))
    }
}
