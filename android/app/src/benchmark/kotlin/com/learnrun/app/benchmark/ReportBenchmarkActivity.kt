package com.learnrun.app.benchmark

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.ReportDrawnWhen
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.fixtures.report.ReportGoldenSamples
import com.learnrun.core.fixtures.report.ReportStarts
import com.learnrun.core.fixtures.report.ReportTracks
import com.learnrun.feature.report.FinalizeStatus
import com.learnrun.feature.report.ResultRoute
import com.learnrun.feature.report.ResultScreenSlots
import com.learnrun.feature.report.ResultUiState
import com.learnrun.feature.report.ResultViewModel
import com.learnrun.feature.report.Verdict
import com.learnrun.feature.report.charts.MetricDetailRoute
import com.learnrun.feature.report.navigation.ReportRoutes
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.util.UUID
import javax.inject.Inject

/**
 * 009 Macrobenchmark 진입점(T077·T078). benchmark 빌드 매니페스트에만 등록돼 debug·release에는 없다.
 *
 * `:benchmark`가 runId·entry·[EXTRA_SCENARIO]를 extra로 넘기면 벤치마크 계정 DB를 열고, 006 종료 저장과 같은 port
 * (`RunRepository.start`·`finish`)로 막 끝난 기록을 넣은 뒤 결과 화면을 연다. runId·entry extra는 `ResultViewModel`의
 * SavedStateHandle로 그대로 들어가 앱 nav 인자와 같은 경로로 종료 처리를 시작한다. DEM은 [BenchmarkElevationModule]이 1.4초 늦춘다.
 *
 * 판정 줄(통과·미통과)이 그려지면 `reportFullyDrawn`을 불러 StartupTimingMetric의 timeToFullDisplay로 잰다.
 * 경로·요약·고칠 점은 판정 줄과 같은 상태(report 저장 뒤 Room 방출)에서 함께 그려진다.
 */
@AndroidEntryPoint
class ReportBenchmarkActivity : ComponentActivity() {
    @Inject
    lateinit var databases: UserDatabaseProvider

    @Inject
    lateinit var runs: RunRepository

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val rawRunId = intent.getStringExtra(ReportRoutes.RUN_ID)
        val runId = rawRunId?.let { runCatching { Id(UUID.fromString(it)) }.getOrNull() }
        if (runId == null) {
            // 빈 결과 화면을 띄우면 벤치마크가 판정 줄을 기다리다 시간 초과로만 끝난다. 원인을 남기고 바로 닫는다.
            Log.w(TAG, "runId extra가 없거나 UUID 형식이 아니에요: $rawRunId")
            finish()
            return
        }
        val scenario = Scenario.from(intent.getStringExtra(EXTRA_SCENARIO))
        lifecycleScope.launch {
            databases.open(BENCHMARK_USER)
            if (savedInstanceState == null) seed(runId, scenario)
            setContent {
                LearnRunTheme {
                    val viewModel: ResultViewModel = hiltViewModel()
                    val state by viewModel.uiState.collectAsStateWithLifecycle()
                    // "자세히 보기"(FR-012)를 누르면 같은 runId의 지표 그래프를 연다(dragCursor). 앱에서는 nav route로 연다.
                    var metrics by rememberSaveable { mutableStateOf(false) }
                    ReportDrawnWhen { judged(state) }
                    // UiAutomator가 Compose testTag를 resource id로 찾는다.
                    val tags = Modifier.semantics { testTagsAsResourceId = true }
                    if (metrics) {
                        BackHandler { metrics = false }
                        MetricDetailRoute(viewModel = hiltViewModel(), onBack = { metrics = false }, modifier = tags)
                    } else {
                        ResultRoute(
                            viewModel = viewModel,
                            onClose = ::finish,
                            onOpenAssessment = { finish() },
                            modifier = tags,
                            slots = ResultScreenSlots(onOpenDetails = { metrics = true }),
                        )
                    }
                }
            }
        }
    }

    private fun judged(state: ResultUiState): Boolean =
        state is ResultUiState.Ready &&
            state.finalize == FinalizeStatus.DONE &&
            (state.header.verdict == Verdict.PASSED || state.header.verdict == Verdict.FAILED)

    // 막 끝난 기록 유지 달리기. 목표 페이스(360~420초/km) 안 390초/km에 빠른 창 2개를 섞어 고칠 점이 "처음엔 조금 천천히"가 된다.
    private suspend fun seed(
        runId: Id,
        scenario: Scenario,
    ) {
        val minutes = scenario.minutes
        val legs =
            List(minutes) { index ->
                ReportTracks.Leg(seconds = 60, paceSecPerKm = if (index < 2) FAST_PACE else IN_RANGE_PACE, grade = 0.01)
            }
        val startedAt = Instant.now().minus(Duration.ofMinutes(minutes.toLong() + 1))
        val tracking =
            ReportTracks.tracking(ReportTracks.route(startedAt, legs)).copy(
                completed = true,
                durationGoalAchieved = true,
            )
        val watch = scenario.mode == RunMode.WATCH
        val started =
            runs.start(
                StartRequest(
                    runId = runId,
                    kind = RunKind.MAINTENANCE,
                    goalSnapshot =
                        GoalSnapshot(
                            kind = GoalSnapshotKind.STAGE,
                            goal = Goal(Axis.DISTANCE, distanceMeters = 3_000.0),
                            ladderId = ReportStarts.LADDER_ID,
                            stageNumber = ReportStarts.STAGE,
                            assessmentConfiguration = null,
                            safetyLimitMs = null,
                        ),
                    mode = scenario.mode,
                    phonePosition = if (watch) null else PhonePosition.ARMBAND,
                    checkIn = null,
                    autoPause = true,
                    startedAt = startedAt,
                    startSnapshot = startSnapshot(runId, startedAt),
                ),
            )
        if (started is DomainResult.Failure) {
            Log.w(TAG, "벤치마크 기록 시작 저장 실패: ${started.error}")
            return
        }
        val finished = runs.finish(runId, TrackingResult(tracking))
        if (finished is DomainResult.Failure) Log.w(TAG, "벤치마크 기록 종료 저장 실패: ${finished.error}")
    }

    // 시작 저장은 시작 시각의 날짜와 시작 조건의 날짜가 같아야 받는다. 고정 시계 표본의 날짜를 실제 시작 시각 날짜로 바꾼다.
    private fun startSnapshot(
        runId: Id,
        startedAt: Instant,
    ): RunStartSnapshot {
        val placement = RunCalendar.placementOf(startedAt, ReportGoldenSamples.ZONE)
        return ReportStarts
            .start(RunKind.MAINTENANCE, targetPace = ReportGoldenSamples.DEFAULT_TARGET_PACE, runId = runId)
            .copy(localDate = placement.localDate, belongingWeek = placement.belongingWeek)
    }

    /** 벤치마크가 고르는 기록. "워치만"(013 수신 완료 뒤)은 결과 알림으로 연다. */
    enum class Scenario(
        val mode: RunMode,
        val minutes: Int,
    ) {
        PHONE(RunMode.PHONE, 30),
        WATCH_ONLY(RunMode.WATCH, 30),

        // dragCursor(SC-006)용 2시간 기록
        PHONE_TWO_HOURS(RunMode.PHONE, 120),
        ;

        companion object {
            fun from(value: String?): Scenario = entries.firstOrNull { it.name == value } ?: PHONE
        }
    }

    companion object {
        const val EXTRA_SCENARIO = "benchmarkScenario"
        private const val TAG = "ReportBenchmark"
        private const val IN_RANGE_PACE = 390.0
        private const val FAST_PACE = 330.0

        // 벤치마크 전용 로컬 계정. 서버에 로그인하지 않아 sync는 보내지 않는다.
        private val BENCHMARK_USER = Id(UUID.fromString("00000000-0000-4000-8000-00000000b009"))
    }
}
