package com.learnrun.app.benchmark

import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toAggregate
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.report.FinalReportWriterImpl
import com.learnrun.core.data.report.ReportDetailRepositoryImpl
import com.learnrun.core.data.repository.ConsentRepositoryImpl
import com.learnrun.core.data.repository.RunCompletionNotifier
import com.learnrun.core.data.repository.RunRepositoryImpl
import com.learnrun.core.data.repository.StageRepositoryImpl
import com.learnrun.core.data.stage.JudgementApplier
import com.learnrun.core.data.stage.StageDataModule
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.data.stage.usecase.ObserveTodayRunPlan
import com.learnrun.core.data.sync.ConsentDocumentStore
import com.learnrun.core.data.sync.OutboxWriter
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.RandomIdGenerator
import com.learnrun.core.domain.common.isSuccess
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.report.ReportRecordMapper
import com.learnrun.core.domain.report.judge.ReportJudgementEngine
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.feature.stage.home.StageHomeScreen
import com.learnrun.feature.stage.home.StageHomeViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import kotlin.math.roundToLong
import com.learnrun.core.domain.common.SystemClock as DomainClock

/**
 * T089: 매번 새 격리 Room을 준비한다. 앱의 로그인 DB·sync worker와 연결하지 않는다.
 * 첫 구간은 열기 클릭 직전 → 새 ViewModel 구독·실제 READY 화면의 frame commit이다.
 * report 구간은 실제 writer 호출 직전 → 승급·주간 인정 화면의 frame commit이다.
 * 후자는 트랜잭션 시간도 포함한 보수적인 상한이다. fixture·Activity 준비와 report 계산은 구간 밖이다.
 * API 28에서는 frame commit API 대신 그리기 이후 다음 animation callback까지 포함한다.
 */
@AndroidEntryPoint
class StageBenchmarkActivity : ComponentActivity() {
    @Inject
    lateinit var documents: ConsentDocumentStore

    private var databases: UserDatabaseProvider? = null
    private var drawingFrame = AtomicReference<((Long) -> Unit)?>(null)

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // performDraw가 commit 콜백 목록을 가져가기 전에 이번 프레임의 콜백을 등록한다.
        // drawWithContent는 같은 프레임에 실제로 그린 READY 계획만 이 슬롯에 연결한다.
        window.decorView.viewTreeObserver.addOnPreDrawListener {
            val frame = AtomicReference<((Long) -> Unit)?>(null)
            drawingFrame = frame
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.decorView.viewTreeObserver.registerFrameCommitCallback {
                    val committedAt = SystemClock.elapsedRealtimeNanos()
                    frame.get()?.let { publish -> window.decorView.post { publish(committedAt) } }
                }
            } else {
                // API 28은 commit API가 없으므로 다음 animation callback까지 포함한 상한이다.
                window.decorView.postOnAnimation {
                    val callbackAt = SystemClock.elapsedRealtimeNanos()
                    frame.get()?.invoke(callbackAt)
                }
            }
            true
        }
        lifecycleScope.launch {
            try {
                prepareScreen()
            } catch (failure: Exception) {
                Log.e(TAG, "Stage benchmark setup failed", failure)
                setContent {
                    LearnRunTheme {
                        Box(Modifier.semantics { testTagsAsResourceId = true }) {
                            Text("setup: $failure", Modifier.testTag(ERROR))
                        }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private suspend fun prepareScreen() {
        // 전용 DB 안에서만 쓰는 고정 계정. SampleFactory의 난수에도 owner가 들어간다.
        val owner = Id(UUID.fromString("8aa93504-c3bb-4c98-9f9e-d2084b7fb089"))
        val generated = SampleRunGenerator.generate(SampleScenario.STAGE_RECORD_PENDING, 89, DomainClock, owner)
        val fixture =
            generated.copy(
                runs = generated.runs.map { if (it.kind == RunKind.CHALLENGE) passingTrajectory(it) else it },
            )
        check(fixture.owner == owner && fixture.validate().isSuccess) { "Invalid pending-stage fixture: ${fixture.validate()}" }
        val pending = fixture.runs.single { it.kind == RunKind.CHALLENGE }
        check(pending.userId == owner && pending.report == null && pending.endedAt != null)
        check(pending.judgement.status == JudgementStatus.PENDING)
        val state = requireNotNull(fixture.stageState)
        val ladder = fixture.stageLadders.single()
        val guide = fixture.weeklyRunGuides.single { it.weekStart == pending.start.belongingWeek }
        check(guide.recognizedRunIds.isEmpty() && guide.weeklyFrequency == 3)
        check(state.userId == owner && ladder.userId == owner && guide.userId == owner)
        check(pending.start.ladderId == ladder.id && pending.start.challengeStageNumber == state.currentStageNumber + 1)
        val promotedStage = requireNotNull(pending.start.challengeStageNumber)
        val report = ReportJudgementEngine(DomainClock).evaluate(pending, fatigue = null, elevation = null)
        check(report.passed == true) { "Actual 009 engine must pass this pending fixture: $report" }
        val portReport = ReportRecordMapper.toPortResult(report)
        val detail = ReportRecordMapper.toDetail(report)
        // 운영 계정 파일명과 겹치지 않는 전용 파일. 실제 report 트랜잭션의 디스크 쓰기도 측정한다.
        applicationContext.deleteDatabase(BENCHMARK_DATABASE)
        val provider =
            UserDatabaseProvider(applicationContext) { ctx, _ ->
                Room.databaseBuilder(ctx, LearnRunDatabase::class.java, BENCHMARK_DATABASE).build()
            }
        databases = provider
        val db = provider.open(owner)
        db.withTransaction {
            db.userProfileDao().upsert(fixture.profile.toEntity(null, null))
            db.stageDao().upsertMeasurements(fixture.measurements.map { it.toEntity() })
            db.stageDao().upsertReservations(fixture.ladderReservations.map { it.toEntity() })
            db.stageLadderDao().insert(ladder.toEntity())
            db.weeklyRunGuideDao().merge(guide.toEntity())
            db.stageDao().upsertStage(state.toEntity())
            fixture.runs.forEach { db.runDao().upsertAggregate(it.toAggregate()) }
        }
        val outbox = OutboxWriter(RandomIdGenerator)
        val engine = StageRuleEngineImpl()
        val consents = ConsentRepositoryImpl(provider, outbox, DomainClock, RandomIdGenerator, documents)
        val runs = RunRepositoryImpl(provider, outbox, DomainClock, RandomIdGenerator, RunCompletionNotifier(), consents)
        val stages = StageRepositoryImpl(provider, outbox, DomainClock, engine, RandomIdGenerator)
        val writer = FinalReportWriterImpl(provider, runs, ReportDetailRepositoryImpl(provider))
        val reader =
            ObserveTodayRunPlan(provider, DomainClock, engine, outbox, StageDataModule.clockTicker(applicationContext, DomainClock))
        val factory = viewModelFactory { initializer { StageHomeViewModel(reader) } }
        JudgementApplier(provider, engine, stages, DomainClock, lifecycleScope).install()
        var viewModel by mutableStateOf<StageHomeViewModel?>(null)
        var firstMs by mutableStateOf<Long?>(null)
        var reflectionMs by mutableStateOf<Long?>(null)
        var failure by mutableStateOf<String?>(null)
        var writing by mutableStateOf(false)
        var firstStart = 0L
        var reportStart = 0L
        var firstScheduled = false
        var reportScheduled = false

        fun ready(
            plan: TodayRunPlan?,
            stage: Int,
            count: Int,
        ): Boolean {
            if (plan?.readiness != StageReadiness.READY) return false
            val step = requireNotNull(LadderCalculator().stepAt(ladder, stage))
            val challenge = plan.challenge as? ChallengeAvailability.Available
            return plan.ladderId == ladder.id && plan.axis == ladder.axis && plan.currentStageNumber == stage &&
                plan.weekStart == guide.weekStart && plan.weeklyFrequency == guide.weeklyFrequency &&
                plan.completedRuns == count && plan.nextSlotIndex == count + 1 &&
                plan.defaultKind == WeeklyPlanner().nextDefaultKind(guide.weeklyFrequency, count) &&
                plan.maintenance?.goal == step.maintenanceGoal && plan.maintenance?.paceRange == step.paceRange &&
                challenge != null && challenge.targetStage == stage + 1 && challenge.goal == step.challengeGoal
        }
        setContent {
            LearnRunTheme {
                Column(Modifier.semantics { testTagsAsResourceId = true }) {
                    val vm = viewModel
                    if (vm == null) {
                        LearnRunPrimaryButton("스테이지 열기", {
                            firstStart = SystemClock.elapsedRealtimeNanos()
                            viewModel = ViewModelProvider(this@StageBenchmarkActivity, factory)[StageHomeViewModel::class.java]
                        }, Modifier.testTag(OPEN))
                    } else {
                        val plan by vm.plan.collectAsStateWithLifecycle()
                        // draw 단계에서 State를 다시 읽지 않고, 자식 화면에 실제로 전달한 같은 계획을 검사한다.
                        val displayedPlan = plan
                        ReportDrawnWhen { firstMs != null }
                        Box(
                            Modifier
                                .weight(1f)
                                .testTag("stage_benchmark_state")
                                .semantics {
                                    contentDescription =
                                        "readiness=${displayedPlan?.readiness}, " +
                                        "stage=${displayedPlan?.currentStageNumber}, " +
                                        "week=${displayedPlan?.weekStart}, completed=${displayedPlan?.completedRuns}, " +
                                        "next=${displayedPlan?.defaultKind}, expected=$promotedStage/1 after report"
                                }.drawWithContent {
                                    drawContent()
                                    if (!firstScheduled && ready(displayedPlan, state.currentStageNumber, 0)) {
                                        firstScheduled = true
                                        drawingFrame.set { committedAt -> firstMs = elapsed(firstStart, committedAt) }
                                    }
                                    if (reportStart != 0L && !reportScheduled && ready(displayedPlan, promotedStage, 1)) {
                                        reportScheduled = true
                                        drawingFrame.set { committedAt ->
                                            val measured = elapsed(reportStart, committedAt)
                                            lifecycleScope.launch {
                                                val saved = requireNotNull(db.runDao().getAggregate(pending.id.toString())).toDomain()
                                                val storedGuide =
                                                    requireNotNull(
                                                        db.weeklyRunGuideDao().get(owner.toString(), guide.weekStart),
                                                    ).toDomain()
                                                if (saved.report?.passed == true && saved.judgement.status == JudgementStatus.PASSED &&
                                                    saved.judgement.promotionApplied && saved.judgement.stageRunRecognized == true &&
                                                    saved.start == pending.start && storedGuide.recognizedRunIds == setOf(pending.id)
                                                ) {
                                                    reflectionMs = measured
                                                } else {
                                                    failure =
                                                        "Report drawn without persisted promotion/recognition: ${saved.judgement}"
                                                }
                                            }
                                        }
                                    }
                                },
                        ) {
                            displayedPlan?.let { StageHomeScreen(it, lockedContent = {}, onStartRun = {}) }
                        }
                        firstMs?.let { measured ->
                            Text(measured.toString(), Modifier.testTag(FIRST_MS))
                            if (!writing) {
                                LearnRunPrimaryButton("report 저장", {
                                    writing = true
                                    lifecycleScope.launch {
                                        // 실제 저장 직전. 이후 DB invalidation → applier → reader → ViewModel → 화면.
                                        reportStart = SystemClock.elapsedRealtimeNanos()
                                        val result = writer.write(pending.id, portReport, detail)
                                        if (!result.isSuccess) failure = "Actual report write failed: $result"
                                    }
                                }, Modifier.testTag(WRITE))
                            }
                        }
                        reflectionMs?.let { Text(it.toString(), Modifier.testTag(REFLECTION_MS)) }
                        failure?.let { Text(it, Modifier.testTag(ERROR)) }
                    }
                }
            }
        }
    }

    /**
     * 임의 샘플의 굴곡·속도 편차 대신 저장된 도전 목표에 맞춰 5초 간격의 평지 경로를 만든다.
     * 목표 거리 뒤에도 200m를 더 달려 실측 보간이 목표에 확실히 닿게 한다.
     * 009의 비율·실측 계산은 그대로 실행하며 passed 값을 만들어 넣지 않는다.
     */
    private fun passingTrajectory(run: RunRecord): RunRecord {
        val goal = requireNotNull(run.start.challengeGoal)
        val targetDistance = requireNotNull(goal.distanceMeters)
        val targetTime = requireNotNull(goal.targetTimeMs)
        val range = requireNotNull(run.start.targetPace)
        val pace = minOf((range.fastSecPerKm + range.slowSecPerKm) / 2, targetTime / targetDistance - 2.0)
        check(pace > range.fastSecPerKm && pace < range.slowSecPerKm) { "Challenge has no interior passing pace: $goal / $range" }
        val movingMs = ((targetDistance + 200.0) * pace).roundToLong()
        val distance = movingMs / pace
        val sampleTimes = (0L..movingMs step 5_000L).toList().let { if (it.last() == movingMs) it else it + movingMs }
        val points =
            sampleTimes.mapIndexed { index, ms ->
                RoutePoint(
                    seq = index,
                    at = run.startedAt.plusMillis(ms),
                    latitude = Math.toDegrees(ms / pace / 6_371_000.0),
                    longitude = 0.0,
                    altitudeMeters = null,
                    accuracyMeters = 3.0,
                )
            }
        val splits =
            (0..(distance / 1_000).toInt()).map { index ->
                val meters = minOf(1_000.0, distance - index * 1_000)
                Split(index, meters, (meters * pace).roundToLong(), pace)
            }
        val tracking =
            Tracking.empty().copy(
                endedAt = run.startedAt.plusMillis(movingMs),
                elapsedMs = movingMs,
                movingMs = movingMs,
                maxContinuousMovingMs = movingMs,
                distanceMeters = distance,
                averagePaceSecPerKm = pace,
                routePoints = points,
                splits = splits,
                trackingEndReason = TrackingEndReason.USER,
                completed = distance >= targetDistance,
                goalCompletedAt = run.startedAt.plusMillis((targetDistance * pace).roundToLong()),
                trackingRuleVersion = run.tracking.trackingRuleVersion,
            )
        return run.copy(tracking = tracking).also {
            check(it.validate().isSuccess) { "Invalid deterministic benchmark run: ${it.validate()}" }
        }
    }

    // 메인 큐에서 결과를 공개하는 시각이 아니라, 해당 프레임의 commit 시각으로 계산한다.
    private fun elapsed(
        start: Long,
        committedAt: Long,
    ): Long = (committedAt - start) / 1_000_000

    override fun onDestroy() {
        super.onDestroy()
        runBlocking(Dispatchers.IO) { databases?.lock() }
        applicationContext.deleteDatabase(BENCHMARK_DATABASE)
    }

    private companion object {
        const val TAG = "StageBenchmark"
        const val BENCHMARK_DATABASE = "stage-benchmark-t089.db"
        const val OPEN = "stage_benchmark_open"
        const val WRITE = "stage_benchmark_write"
        const val FIRST_MS = "stage_first_frame_ms"
        const val REFLECTION_MS = "stage_report_reflection_ms"
        const val ERROR = "stage_benchmark_error"
    }
}
