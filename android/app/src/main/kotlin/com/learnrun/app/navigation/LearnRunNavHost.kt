package com.learnrun.app.navigation

import android.content.Intent
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.learnrun.app.R
import com.learnrun.app.map.PreRunLocationMap
import com.learnrun.app.settings.PrivacyPolicyScreen
import com.learnrun.app.settings.SettingsGroup
import com.learnrun.app.settings.SettingsItem
import com.learnrun.app.settings.SettingsScreen
import com.learnrun.app.settings.SettingsSummary
import com.learnrun.app.settings.visibleSettingsItems
import com.learnrun.core.designsystem.component.LearnRunNavIsland
import com.learnrun.core.designsystem.component.LearnRunNavItem
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.LearnRunTopBar
import com.learnrun.core.designsystem.component.LocalNavIslandInset
import com.learnrun.core.designsystem.component.LocalTabEntranceKey
import com.learnrun.core.designsystem.component.LocalTabReselect
import com.learnrun.core.designsystem.component.rememberStaggeredEntrance
import com.learnrun.core.designsystem.component.staggeredEnter
import com.learnrun.core.designsystem.theme.LearnRunSpacing
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.theme.WhiteGlassTheme
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.assessment.PendingAssessment
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.RandomIdGenerator
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PermissionAction
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.consent.ConsentKind
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.port.ProfileRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.PreRunGpsMonitor
import com.learnrun.core.domain.prerun.WeatherRepository
import com.learnrun.core.domain.prerun.model.GpsStatus
import com.learnrun.core.domain.prerun.model.PermissionCardKind
import com.learnrun.core.domain.prerun.model.WindForecast
import com.learnrun.core.domain.records.DistanceMilestoneRepository
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.ResultSeenRepository
import com.learnrun.core.domain.records.ViewOrigin
import com.learnrun.core.domain.records.WeightRecordRepository
import com.learnrun.core.domain.report.judge.PaceJudgementChart
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.WeeklyRunGuideRepository
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.tracking.RunSessionController
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.domain.watch.WatchStatusProvider
import com.learnrun.core.domain.weeklyreport.WeeklyReportRepository
import com.learnrun.feature.assessment.AssessmentNavigation
import com.learnrun.feature.assessment.AssessmentRoutes
import com.learnrun.feature.assessment.assessmentGraph
import com.learnrun.feature.assessment.guide.FirstAssessmentGuideCard
import com.learnrun.feature.assessment.locked.StageLockedContent
import com.learnrun.feature.feedback.AiFeedbackConsentNotice
import com.learnrun.feature.foundation.battery.BatteryGuideRoute
import com.learnrun.feature.foundation.battery.rememberBatteryOptimizationOff
import com.learnrun.feature.foundation.permission.PermissionFlowRoute
import com.learnrun.feature.foundation.permission.PermissionSettingsRoute
import com.learnrun.feature.foundation.permission.rememberPermissionActionLauncher
import com.learnrun.feature.onboarding.settings.GoalSettingsRoute
import com.learnrun.feature.onboarding.settings.GoalSettingsSection
import com.learnrun.feature.prerun.PreRunDestination
import com.learnrun.feature.prerun.PreRunEntry
import com.learnrun.feature.prerun.PreRunRoute
import com.learnrun.feature.prerun.PreRunSlots
import com.learnrun.feature.prerun.PreRunViewModel
import com.learnrun.feature.prerun.usecase.ObservePreRunState
import com.learnrun.feature.prerun.usecase.PreRunDraftSession
import com.learnrun.feature.prerun.usecase.StartRun
import com.learnrun.feature.records.album.AlbumChrome
import com.learnrun.feature.records.detail.RecordDetailRoute
import com.learnrun.feature.records.detail.RecordDetailSlots
import com.learnrun.feature.records.detail.RecordDetailViewModel
import com.learnrun.feature.records.distance.CumulativeDistanceViewModel
import com.learnrun.feature.records.growth.GrowthRoute
import com.learnrun.feature.records.growth.GrowthViewModel
import com.learnrun.feature.records.list.RecordsEntry
import com.learnrun.feature.records.list.RecordsListRoute
import com.learnrun.feature.records.list.RecordsListViewModel
import com.learnrun.feature.records.navigation.RecordsDestinations
import com.learnrun.feature.records.navigation.recordsGraph
import com.learnrun.feature.records.summary.SummaryViewModel
import com.learnrun.feature.records.weekly.WeeklyReportDetailRoute
import com.learnrun.feature.records.weekly.WeeklyReportDetailViewModel
import com.learnrun.feature.records.weekly.WeeklyReportListRoute
import com.learnrun.feature.records.weekly.WeeklyReportListViewModel
import com.learnrun.feature.records.weight.WeightRoute
import com.learnrun.feature.records.weight.WeightViewModel
import com.learnrun.feature.report.navigation.ReportExitRoutes
import com.learnrun.feature.report.navigation.ReportRoutes
import com.learnrun.feature.report.navigation.closeReport
import com.learnrun.feature.report.navigation.reportGraph
import com.learnrun.feature.stage.home.HomeProgress
import com.learnrun.feature.stage.home.StageHomeChrome
import com.learnrun.feature.stage.home.StageHomeLoadState
import com.learnrun.feature.stage.home.StageHomeLoadStatus
import com.learnrun.feature.stage.home.StageHomeScreen
import com.learnrun.feature.stage.home.StageHomeViewModel
import com.learnrun.feature.stage.nextgoal.NextGoalRoute
import com.learnrun.feature.stage.nextgoal.NextGoalViewModel
import com.learnrun.feature.stage.selection.RunSelectionPanel
import com.learnrun.feature.stage.usecase.MarkLowerStageSuggested
import com.learnrun.feature.stage.usecase.PreviewNextJourney
import com.learnrun.feature.stage.usecase.StartNextJourney
import com.learnrun.feature.tracking.settings.GoalAutoFinishSettings
import com.learnrun.feature.tracking.settings.VoiceGuidanceSettings
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import com.learnrun.core.designsystem.R as DesignR

// 화면 이동은 모두 여기 route로 한다. feature 모듈은 서로를 모르고 콜백만 받는다.
object LearnRunRoutes {
    const val STAGE = "stage"
    const val RECORDS = RecordsDestinations.ROOT
    const val SETTINGS = "settings"

    // 세션이 없을 때의 가입·로그인 화면(001 US1).
    const val SIGNUP = "signup"

    // 002 온보딩 graph route(OnboardingRoutes.GRAPH). 들어오면 002가 onboarding/resume에서 이어 할 단계를 고른다.
    const val ONBOARDING = "onboarding"

    // 온보딩(002) 다음 권한 설명 → 배터리 안내(US3) → 005 측정 모드 시작 화면 순서다(FR-006).
    const val PERMISSION = "permission"
    const val BATTERY_GUIDE = "battery-guide"
    const val RUN_START = "run-start"

    // 스테이지 모드 출발 준비(005). challenge는 홈에서 고른 기록 도전 단계, lower는 홈에서 고른 지난 단계다(004 FR-019·FR-028).
    // maintenance는 홈의 현재 스테이지 시트에서 기록 유지를 고른 것이다. 셋 다 없으면(알림 등) 오늘의 기본 선택이고, 도전이 추천인 주에는
    // 그것이 다음 스테이지 기록 도전이라 현재 스테이지 시트는 maintenance를 꼭 넘긴다(S15P31E104-594). 시작 화면에서는 스테이지를 바꾸지 않는다(2026-11-06).
    const val STAGE_RUN_CHALLENGE = "challenge"
    const val STAGE_RUN_LOWER = "lower"
    const val STAGE_RUN_MAINTENANCE = "maintenance"
    private const val STAGE_RUN_START_PATH = "run-start/stage"
    const val STAGE_RUN_START =
        "$STAGE_RUN_START_PATH?$STAGE_RUN_CHALLENGE={$STAGE_RUN_CHALLENGE}&$STAGE_RUN_LOWER={$STAGE_RUN_LOWER}" +
            "&$STAGE_RUN_MAINTENANCE={$STAGE_RUN_MAINTENANCE}"
    const val FIRST_ASSESSMENT_START = "run-start/assessment/first"

    // 004 다음 목표 정하기(FR-039·FR-040). measurementId는 긴 휴식 뒤 003 실력 재기로 다시 잰 측정이다.
    const val NEXT_GOAL_MEASUREMENT = "measurementId"
    private const val NEXT_GOAL_PATH = "stage/next-goal"
    const val NEXT_GOAL = "$NEXT_GOAL_PATH?$NEXT_GOAL_MEASUREMENT={$NEXT_GOAL_MEASUREMENT}"

    fun nextGoal(measurementId: Id? = null): String = measurementId?.let { "$NEXT_GOAL_PATH?$NEXT_GOAL_MEASUREMENT=$it" } ?: NEXT_GOAL_PATH

    const val REASSESSMENT_START = "run-start/assessment/reassessment"

    fun stageRunStart(
        challengeTarget: Int? = null,
        lowerStage: Int? = null,
        currentMaintenance: Boolean = false,
    ): String {
        val query =
            listOfNotNull(
                challengeTarget?.let { "$STAGE_RUN_CHALLENGE=$it" },
                lowerStage?.let { "$STAGE_RUN_LOWER=$it" },
                "$STAGE_RUN_MAINTENANCE=true".takeIf { currentMaintenance },
            )
        return if (query.isEmpty()) STAGE_RUN_START_PATH else "$STAGE_RUN_START_PATH?${query.joinToString("&")}"
    }

    fun assessmentStart(type: MeasurementType) =
        when (type) {
            MeasurementType.FIRST -> FIRST_ASSESSMENT_START
            MeasurementType.REASSESSMENT -> REASSESSMENT_START
        }

    // 006 달리기 화면. 진행 중 달리기·이어 달리기 질문이 있으면 여기로 온다.
    const val RUN = "run"

    // 009 결과 화면(report/{runId}). 006 종료 직후에만 연다. 011 상세는 결과 화면을 다시 열지 않는다(2026-11-06).
    const val RUN_RESULT = ReportRoutes.RESULT

    fun runResult(runId: String) = ReportRoutes.result(runId)

    fun settingsItem(item: SettingsItem) = "$SETTINGS/${item.routeSegment}"

    // 하단 탭을 숨기는 화면. 가입 → 온보딩 → 권한 → 배터리 안내까지의 첫 실행 흐름, 달리기 전 설정(005 시작 화면), 달리는 중, 003 측정 결과(인정되지 않은 측정 포함)다.
    val NO_BOTTOM_BAR =
        setOf(
            SIGNUP,
            ONBOARDING,
            PERMISSION,
            BATTERY_GUIDE,
            RUN_START,
            STAGE_RUN_START,
            FIRST_ASSESSMENT_START,
            REASSESSMENT_START,
            NEXT_GOAL,
            RUN,
            AssessmentRoutes.RESULT,
            // 첫 여정·새 여정 제안도 측정 결과 흐름이라 탭을 숨긴다. 탭이 "여정 시작" 키를 가렸다(S15P31E104-634).
            AssessmentRoutes.RECOMMEND,
            AssessmentRoutes.LEVEL,
        )

    // 설정에서 한 단계 더 들어간 화면(settings/...)도 탭을 숨긴다. 설정 목록 자체는 탭을 둔다.
    fun hidesBottomBar(route: String?): Boolean = route in NO_BOTTOM_BAR || route?.startsWith("$SETTINGS/") == true

    // 하단 메뉴 아일랜드 아래까지 그리는 탭 첫 화면. 바탕을 화면 끝까지 칠하고 LocalNavIslandInset만큼만 피한다.
    val UNDER_NAV_ISLAND = setOf(STAGE, RecordsDestinations.LIST, SETTINGS)

    // 탭 첫 화면처럼 아일랜드 아래까지 그리는 하위 화면. 아일랜드가 본문 위에 떠 있고 뒤로 본문이 이어서 보인다.
    val SUB_UNDER_NAV_ISLAND =
        setOf(
            RecordsDestinations.DETAIL,
            RecordsDestinations.GROWTH,
            RecordsDestinations.ALBUM,
            RecordsDestinations.WEIGHT,
            RecordsDestinations.WEEKLY,
            RecordsDestinations.WEEKLY_DETAIL,
            ReportRoutes.RESULT,
            ReportRoutes.METRICS,
        )

    fun drawsUnderNavIsland(route: String?): Boolean = route in UNDER_NAV_ISLAND || route in SUB_UNDER_NAV_ISLAND

    // 홈에서 여는 러닝 준비 화면. 스테이지 시트의 출발과 잠긴 홈의 "측정 시작"이 같은 전환을 쓴다(S15P31E104-683).
    private val PRE_RUN_FROM_HOME = setOf(RUN_START, STAGE_RUN_START, FIRST_ASSESSMENT_START, REASSESSMENT_START)

    /**
     * 홈에서 러닝 준비로 갈 때는 crossfade 대신 홈이 먼저 사라지고 준비 화면이 들어온다. 두 화면이 겹쳐 홈의 "측정 시작" 버튼이
     * 준비 화면 위에 비쳐 보였다(S15P31E104-683). 하단 탭도 이 동안 홈과 같이 사라진다.
     */
    fun fadesThrough(
        from: String?,
        to: String?,
    ): Boolean = from == STAGE && to in PRE_RUN_FROM_HOME
}

// FR-026 하단 탭. 선언 순서가 탭 순서다.
enum class TopLevelDestination(
    val route: String,
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
) {
    STAGE(LearnRunRoutes.STAGE, R.string.tab_stage, R.drawable.ic_tab_stage),
    RECORDS(LearnRunRoutes.RECORDS, R.string.tab_records, R.drawable.ic_tab_records),
    SETTINGS(LearnRunRoutes.SETTINGS, R.string.tab_settings, R.drawable.ic_tab_settings),
}

fun visibleTopLevelDestinations(): List<TopLevelDestination> = TopLevelDestination.entries

object NavigationTestTags {
    const val STARTUP_LOADING = "startup_loading"
    const val BOTTOM_TAB = "bottom_tab_label"
    const val NAV_ISLAND = "nav_island"
    const val TOP_SNACKBAR = "top_snackbar"
    const val STAGE_LOCKED = "stage_locked"
    const val STAGE_HOME = "stage_home"
    const val RECORDS_HOME = "records_home"
    const val PLACEHOLDER = "destination_placeholder"
    const val PLACEHOLDER_BACK = "destination_placeholder_back"
    const val NEXT_GOAL = "next_goal_route"

    fun tab(destination: TopLevelDestination) = "bottom_tab_${destination.name}"
}

// todayRunPlanReader: app 경계에서 주입한 core/domain port. production은 Room reader를 넘긴다.
// hasValidMeasurement는 기존 호출 호환용이다. reader 없이 true만 주어도 READY 상태를 만들지는 않는다.
// signedIn이 false면 가입·로그인 화면에서 시작하고, 로그인 중에 세션이 사라지면(로그아웃·삭제·refresh 거절) 그 화면으로 돌아간다.
// 가입·계정 화면은 Hilt 그래프가 필요해 MainActivity가 signupScreen·accountScreen으로 넘긴다.
// permissionStateProvider: Hilt 그래프의 port. 없으면(화면 뼈대 테스트) 권한 화면 대신 자리 표시 화면을 그린다.
// accountScreen·consentSettings는 뒤로 키가 부를 onBack(이전 화면으로)을 받는다.
// accountScreen의 onDataReset은 기록 초기화(001 US7)를 마친 뒤 부른다. 쌓인 화면을 비우고 온보딩 첫 화면으로 보낸다.
// consentSettings: 설정 "개인정보·동의" 화면(US5). Hilt 없이 그리는 테스트는 넘기지 않아 자리 표시 화면이 된다.
// assessment: 003 측정 결과·제안 저장소. 없으면(화면 뼈대 테스트) 측정 화면 대신 자리 표시 화면을 그린다.
// stages: 001 스테이지 저장소. 003 재선택 안내가 사다리 예약을 읽는다.
// runScreen: 006 달리기 화면. 끝나면 runId로 009 결과 화면에 간다. 워밍업 3분을 못 채워 저장하지 않은 run은 홈으로 돌아가 안내한다(009 FR-006). 없으면(화면 뼈대 테스트) 자리 표시 화면이다.
//   첫 측정·재측정 run은 세 번째 콜백(onAssessmentFinished)으로 받아 009 결과를 거치지 않고 003 측정 결과로 바로 간다(019 FR-013).
// resultScreen: 009 결과 화면. 닫기·측정 결과(003)로 넘기기 콜백을 받는다. 없으면(화면 뼈대 테스트) 자리 표시 화면이다.
// runRequested: 진행 중 달리기나 이어 달리기 질문이 있으면 true. 그동안 다른 화면에 있으면 달리기 화면으로 보낸다.
// openRunSignal: 진행 중 알림을 눌러 앱을 열 때마다 바뀌는 값. 바뀌었을 때 진행 중 달리기가 있으면 달리기 화면으로 간다.
// voiceGuidance: 설정 메인의 음성 안내 스위치가 읽고 쓰는 기기 설정. 없으면 스위치는 화면 안 상태로만 바뀐다.
// watchSettings: 설정 "갤럭시 워치" 화면(013, Health Connect 포함). 뒤로 가기 콜백을 받는다. 없으면 자리 표시 화면이다.
// onboardingGraph: 002 온보딩 graph(앱은 LearnRunOnboardingGraph). 없으면(Hilt 없는 화면 뼈대 테스트) 자리 표시 화면이다.
// onboardingCompleted: 002 OnboardingRepository.observeCompleted(). false면 홈·달리기·측정 시작을 온보딩으로 돌린다(T157).
@Composable
fun LearnRunNavHost(
    hasValidMeasurement: Boolean = false,
    modifier: Modifier = Modifier,
    permissionStateProvider: PermissionStateProvider? = null,
    navController: NavHostController = rememberNavController(),
    signedIn: Boolean = true,
    signupScreen: @Composable (onFinished: (newAccount: Boolean) -> Unit) -> Unit = {},
    accountScreen: (@Composable (SettingsItem, onBack: () -> Unit, onDataReset: () -> Unit) -> Unit)? = null,
    consentSettings: (@Composable (onBack: () -> Unit) -> Unit)? = null,
    assessment: AssessmentRepository? = null,
    // 017 US4 측정 무효 결과 지도. 끝난 run의 저장 경로를 카카오맵(못 쓰면 지도 배경 없는 경로)으로 그린다. null이면 가상 지도다.
    assessmentRouteMap: (@Composable (runId: Id, modifier: Modifier) -> Unit)? = null,
    stages: StageRepository? = null,
    runScreen: (
        @Composable (
            onFinished: (runId: String) -> Unit,
            onDiscarded: (restTimeout: Boolean) -> Unit,
            onAssessmentFinished: (runId: String) -> Unit,
        ) -> Unit
    )? = null,
    voiceGuidance: VoiceGuidanceSettings? = null,
    // 설정 메인의 "목표 달성 시 자동 종료" 스위치가 읽고 쓰는 기기 설정(006 FR-025). 없으면 화면 안 상태로만 바뀐다.
    goalAutoFinish: GoalAutoFinishSettings? = null,
    resultScreen: (
        @Composable (
            runId: String,
            onClose: () -> Unit,
            onOpenAssessment: (runId: String) -> Unit,
            onOpenDetails: () -> Unit,
            onOpenConsentSettings: () -> Unit,
        ) -> Unit
    )? =
        null,
    // 009 지표 그래프(결과 화면 "자세히 보기"·011 기록 상세 그래프). null이면 등록하지 않는다.
    metricsScreen: (@Composable (runId: String, onBack: () -> Unit) -> Unit)? = null,
    // 011 기록 상세를 009 결과 화면(기록 상세 모드)으로 그린다(009 US6, 2026-11-16). 실력 측정 기록도 같은 화면이다(009 US7).
    // null이면 예전 011 상세를 그대로 쓴다(화면 뼈대 테스트).
    recordResultScreen: (
        @Composable (
            runId: String,
            onBack: () -> Unit,
            onOpenConsentSettings: () -> Unit,
        ) -> Unit
    )? = null,
    // 011 기록 상세가 결과 화면(009)과 같이 보이는 자리(2026-11-06). null이면 그 카드를 그리지 않는다.
    // detailRouteMap: 저장 경로 지도. detailFatigue: 008 피로도 카드. detailRecordCard: 오늘의 한 장(사진 고르기·공유).
    detailRouteMap: (@Composable (runId: Id, paceChart: PaceJudgementChart?, modifier: Modifier) -> Unit)? = null,
    detailFatigue: (@Composable (runId: Id) -> Unit)? = null,
    detailRecordCard: (
        @Composable (
            runId: Id,
            content: @Composable (section: (@Composable () -> Unit)?, onShareCard: () -> Unit) -> Unit,
        ) -> Unit
    )? =
        null,
    // 012 설정 > 달리기 알림(FR-021). null이면 자리 표시를 보인다.
    notificationSettings: (@Composable (onBack: () -> Unit) -> Unit)? = null,
    // 012 홈 상단 누적 XP·연속 표시, 홈 이번 주 목표 달성 카드, 기록 탭 상단 요약. null이면 그리지 않는다.
    homeTopBar: (@Composable () -> Unit)? = null,
    homeStageSheetContent: (@Composable (stage: Int) -> Unit)? = null,
    homeBottomCard: (@Composable () -> Unit)? = null,
    // 012 누적 XP·연속 주. 홈 안내 카드의 "연속 N주"가 위 줄과 같은 값을 쓰게 넘긴다(012 FR-011). null이면 004 테스트용 값을 쓴다.
    homeProgress: (@Composable () -> HomeProgress)? = null,
    recordsHeader: (@Composable () -> Unit)? = null,
    watchSettings: (@Composable (onBack: () -> Unit) -> Unit)? = null,
    // 러닝 준비에서 워치 측정 권한 때문에 워치 방식이 잠겼을 때 워치 앱을 열어 권한을 묻는다(013 FR-003, S15P31E104-597).
    // 열었으면 true다. 없거나 false면 설정 워치 항목으로 간다.
    requestWatchPermission: (suspend () -> Boolean)? = null,
    // 설정 메인의 계정 카드·행 값. null이면 값 없이(빈 칸으로) 그린다.
    settingsSummary: (@Composable () -> SettingsSummary)? = null,
    runRequested: Boolean = false,
    openRunSignal: Int = 0,
    // 012 하루 한 번 알림을 눌러 앱을 열 때마다 바뀌는 값. 바뀌면 005 달리기 시작 화면으로 간다(012 FR-018).
    openPreRunSignal: Int = 0,
    todayRunPlanReader: TodayRunPlanReader? = null,
    markLowerStageSuggested: MarkLowerStageSuggested? = null,
    previewNextJourney: PreviewNextJourney? = null,
    startNextJourney: StartNextJourney? = null,
    stageAccountId: Id? = null,
    profiles: ProfileRepository? = null,
    preRunDrafts: PreRunDraftRepository? = null,
    preRunWeather: WeatherRepository? = null,
    preRunClock: Clock = SystemClock,
    preRunIds: IdGenerator = RandomIdGenerator,
    preRunController: RunSessionController? = null,
    // US3의 실제 GPS 감시가 연결되기 전에는 READY로 간주하지 않는다. 테스트에서만 준비 상태를 주입한다.
    preRunGps: Flow<GpsStatus> = flowOf(GpsStatus.SEARCHING),
    preRunGpsMonitor: PreRunGpsMonitor? = null,
    preRunWatchStatus: WatchStatusProvider? = null,
    records: RecordsReadRepository? = null,
    albumCards: com.learnrun.core.domain.report.card.RecordCardRepository? = null,
    weightRecords: WeightRecordRepository? = null,
    weeklyReports: WeeklyReportRepository? = null,
    // 018 주간 리포트 목록 위 동의 안내(US5). 기기에 저장된 동의 상태를 구독한다. 없으면(화면 뼈대 테스트) 안내를 보이지 않는다.
    weeklyConsents: ConsentRepository? = null,
    resultSeen: ResultSeenRepository? = null,
    recordsWeekly: WeeklyRunGuideRepository? = null,
    updateRecordRpe: suspend (RunId, Int) -> DomainResult<Unit> = { _, _ ->
        DomainResult.Failure(
            com.learnrun.core.domain.common.DomainError
                .Unavailable(),
        )
    },
    onOpenRecordGraph: ((Id) -> Unit)? = null,
    onboardingGraph: OnboardingGraph? = null,
    // 002 알림 단계가 넘기는 화면 틀(진행 막대 "질문 4 / 4"·디오라마·뒤로 키) 안에 012 알림 안내를 그린다(S15P31E104-627).
    onboardingReminder: com.learnrun.feature.onboarding.reminder.ReminderContent = { onDone, onSkip, frame ->
        com.learnrun.feature.engagement.onboarding.RunReminderPrompt(
            viewModel = hiltViewModel(),
            onDone = onDone,
            onSkip = onSkip,
            frame = frame,
        )
    },
    onboardingCompleted: Flow<Boolean>? = null,
    // 018 주간 리포트 알림을 눌러 앱을 열면 들어오는 값. 처리하면 [onWeeklyReportSignalHandled]로 비운다.
    openWeeklyReportSignal: OpenWeeklyReportSignal? = null,
    onWeeklyReportSignalHandled: () -> Unit = {},
    distanceMilestones: DistanceMilestoneRepository? = null,
    // 001 FR-004 탈퇴를 마친 순간에만 true다. 가입 화면으로 돌아간 뒤 [onAccountDeletedNoticeShown]으로 내리고 스낵바로 한 번 알린다.
    accountDeletedNotice: Boolean = false,
    onAccountDeletedNoticeShown: () -> Unit = {},
) {
    // 계정 전환·로그아웃 때 캐시와 진행 중 명령을 함께 버린다. 다른 탭으로 이동할 때는 유지한다.
    val recordsOwner =
        remember(stageAccountId, signedIn) {
            object : ViewModelStoreOwner {
                override val viewModelStore = ViewModelStore()
            }
        }
    DisposableEffect(recordsOwner) {
        onDispose { recordsOwner.viewModelStore.clear() }
    }
    val recordsDate =
        remember(recordsOwner, preRunClock) {
            MutableStateFlow(preRunClock.now().atZone(preRunClock.zoneId()).toLocalDate())
        }
    val recordsLifecycle = LocalLifecycleOwner.current
    LaunchedEffect(recordsOwner, recordsLifecycle, preRunClock) {
        recordsLifecycle.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val now = preRunClock.now().atZone(preRunClock.zoneId())
                recordsDate.value = now.toLocalDate()
                val midnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
                delay(
                    java.time.Duration
                        .between(now, midnight)
                        .toMillis()
                        .coerceAtLeast(1),
                )
            }
        }
    }
    // 기록 탭 누적 거리 카드. 계정이 열리면 홈에 있는 동안 미리 받아 두어 처음 기록 탭을 열 때도 장면이 첫 프레임부터 보이게 한다.
    val cumulativeDistanceModel: CumulativeDistanceViewModel? =
        distanceMilestones?.takeIf { signedIn && stageAccountId != null }?.let { repository ->
            viewModel<CumulativeDistanceViewModel>(recordsOwner, key = "records-cumulative-distance") {
                CumulativeDistanceViewModel(repository)
            }
        }
    LaunchedEffect(cumulativeDistanceModel) { cumulativeDistanceModel?.prefetch() }
    var graphUnavailable by remember(stageAccountId, signedIn) { mutableStateOf(false) }
    val stageViewModel: StageHomeViewModel? =
        todayRunPlanReader?.let { reader ->
            viewModel(key = "stage-home-$stageAccountId") { StageHomeViewModel(reader, markLowerStageSuggested) }
        }
    val homeLoadState = stageViewModel?.loadState?.collectAsStateWithLifecycle()?.value
    val planFlow =
        stageViewModel?.plan ?: remember(hasValidMeasurement) {
            MutableStateFlow<TodayRunPlan?>(
                if (hasValidMeasurement) null else TodayRunPlan(0L, StageReadiness.NEEDS_FIRST_ASSESSMENT),
            )
        }
    val todayPlan =
        key(stageAccountId) {
            val plan by planFlow.collectAsStateWithLifecycle()
            plan
        }
    // 005 시작 화면도 홈과 같은 계획을 본다. reader가 없는 화면 뼈대 테스트에서는 홈의 대체 계획을 그대로 쓴다.
    val planReader: TodayRunPlanReader =
        todayRunPlanReader ?: remember(planFlow) {
            object : TodayRunPlanReader {
                override fun observe(): Flow<TodayRunPlan> = planFlow.filterNotNull()
            }
        }
    // 기록 탭 화면 모델. 탭 안이 아니라 여기서 만들고 구독해 두어, 처음 기록 탭을 열 때도 모든 카드가 채워진 채로 보이게 한다.
    val recordsModels: RecordsTabModels? =
        stageAccountId?.takeIf { signedIn && records != null && recordsWeekly != null }?.let { account ->
            key(account) {
                val entryFlow =
                    remember(account, profiles, planReader) {
                        combine(
                            planReader.observe(),
                            profiles?.observe()?.map { it.userId } ?: flowOf(account),
                        ) { plan, profileId ->
                            profileId to
                                RecordsEntry(readiness = plan.readiness, currentStageNumber = plan.currentStageNumber)
                        }.filter { it.first == account }.map { it.second }
                    }
                val weeklyFlow =
                    remember(account, recordsWeekly, recordsDate) {
                        recordsDate.flatMapLatest { recordsWeekly!!.observeWeeklyGuide(it) }
                    }
                RecordsTabModels(
                    account = account,
                    list =
                        viewModel<RecordsListViewModel>(recordsOwner, key = "records-list") {
                            RecordsListViewModel(records!!, entryFlow, weeklyFlow, account)
                        },
                    summary = viewModel<SummaryViewModel>(recordsOwner, key = "records-summary") { SummaryViewModel(records!!) },
                )
            }
        }
    val recordsListState =
        recordsModels
            ?.list
            ?.state
            ?.collectAsStateWithLifecycle()
            ?.value
    val recordsSummaryState =
        recordsModels
            ?.summary
            ?.state
            ?.collectAsStateWithLifecycle()
            ?.value
    val recordsDistanceState = cumulativeDistanceModel?.state?.collectAsStateWithLifecycle()?.value
    val recordsReady =
        recordsModels == null ||
            (
                recordsListState?.loaded == true &&
                    recordsSummaryState?.let { it.summary != null || it.failed } == true &&
                    (cumulativeDistanceModel == null || recordsDistanceState?.let { it.card != null || it.failed } == true)
            )
    val tabs = visibleTopLevelDestinations()
    // 시작 화면은 처음 한 번만 정한다. 바꾸면 NavHost가 그래프를 새로 만들어 가입 도중 화면이 홈으로 튄다.
    // 009 결과 화면을 닫을 때 갈 곳. runId가 Id 형식이 아니면 003 화면을 열 수 없어 스테이지 화면으로 간다.
    val reportExitRoutes =
        remember {
            ReportExitRoutes(
                stage = LearnRunRoutes.STAGE,
                assessmentResult = { id -> Id.parse(id).getOrNull()?.let(AssessmentRoutes::result) ?: LearnRunRoutes.STAGE },
            )
        }
    val startDestination = remember { if (signedIn) LearnRunRoutes.STAGE else LearnRunRoutes.SIGNUP }
    val currentDestination =
        navController
            .currentBackStackEntryAsState()
            .value
            ?.destination
    val currentRoute = currentDestination?.route
    // 온보딩 graph 안의 단계는 상위 graph route로 판단한다.
    val hideBottomBar = currentDestination?.hierarchy?.any { LearnRunRoutes.hidesBottomBar(it.route) } == true
    val snackbarHostState = remember { SnackbarHostState() }
    // 탈퇴 화면은 세션이 사라지면서 닫히므로 완료 안내는 여기서 띄운다. 띄우기 직전에 표시를 내려 한 번만 뜨게 한다.
    // 표시를 내리면 이 effect가 다시 돌므로 스낵바는 화면 scope에서 띄운다. 회전 등으로 화면이 다시 만들어지면 안내는 사라진다.
    val accountDeletedMessage = stringResource(R.string.account_deleted_notice)
    val noticeScope = rememberCoroutineScope()
    LaunchedEffect(accountDeletedNotice) {
        if (accountDeletedNotice) {
            onAccountDeletedNoticeShown()
            noticeScope.launch { snackbarHostState.showSnackbar(accountDeletedMessage) }
        }
    }
    // 로그아웃 동안에는 null을 모아 이전 계정 값을 지운다. 다시 로그인하면 새 계정 값이 올 때까지 게이트가 돌지 않는다.
    // 계정이 바뀌면 새 계정 값이 올 때까지 모름(null)으로 되돌린다. 로그아웃을 거치지 않고 계정만 바뀌어도 같은 Flow라서
    // 계정(stageAccountId)을 키로 상태를 새로 만든다. 이전 계정 값으로 판정하지 않게 한다(S15P31E104-628).
    val completedFlow = remember(onboardingCompleted, signedIn) { onboardingCompleted?.takeIf { signedIn } ?: flowOf(null) }
    val completed =
        key(stageAccountId, completedFlow) {
            val value by completedFlow.collectAsStateWithLifecycle(initialValue = null)
            value
        }
    // 스테이지가 준비된 계정은 온보딩과 첫 측정을 이미 마쳤다. 다시 로그인해 받은 계정 DB에는 온보딩 진행 상태 행이 없어도
    // 온보딩·첫 측정으로 보내지 않는다(S15P31E104-549). 계획을 읽는 중이면 null이다.
    val stageReady = todayPlan?.let { it.readiness == StageReadiness.READY }
    OnboardingGate(
        completed = if (signedIn) completed else null,
        stageReady = stageReady,
        currentRoute = currentRoute,
        navController = navController,
        snackbarHostState = snackbarHostState,
    )
    // 시작 화면인 홈이 보이는 동안(온보딩으로 넘어가는 전환 포함). 홈이 아직 그려지지 않았으면(route 없음) 곧 홈이 그려진다.
    val visibleEntries by navController.visibleEntries.collectAsState()
    val stageVisible = currentRoute == null || visibleEntries.any { it.destination.route == LearnRunRoutes.STAGE }
    // 앱을 켜면 시작 화면이 홈이라, 온보딩 진행 상태를 읽기 전에 홈(잠긴 스테이지)을 먼저 그렸다가 [OnboardingGate]가 온보딩으로
    // 돌렸다. 알림 단계에서 앱을 다시 켜면 홈이 2초쯤 보였고 그 사이 "측정 시작"과 하단 탭이 눌렸다(S15P31E104-628).
    // 게이트가 아직 판정하지 못했거나 곧 온보딩으로 돌릴 때는 아래 시작 덮개를 걷지 않는다. 판정은 게이트와 같은 규칙이다.
    val onboardingPending =
        signedIn && onboardingCompleted != null && stageVisible && onboardingGatePending(LearnRunRoutes.STAGE, completed, stageReady)
    // 앱을 켜거나 로그인해 계정이 열리면 기록 탭 카드를 다 받고 온보딩 판정이 끝날 때까지 로딩 화면을 덮는다. 카드가 하나씩
    // 들어오며 화면이 덜컥거리거나 온보딩 전 홈이 잠깐 보이지 않게 한다. 저장소가 늦어도 [STARTUP_LOADING_MAX_MILLIS] 뒤에는 걷는다.
    // 한 번 걷으면 이 계정에서는 다시 덮지 않는다.
    var startupLoaded by remember(recordsOwner) { mutableStateOf(false) }
    LaunchedEffect(recordsOwner) {
        delay(STARTUP_LOADING_MAX_MILLIS)
        startupLoaded = true
    }
    LaunchedEffect(recordsReady, onboardingPending) { if (recordsReady && !onboardingPending) startupLoaded = true }
    val showStartupLoading = !startupLoaded && (!recordsReady || onboardingPending)
    // 아일랜드가 가리는 높이(내비게이션 바 포함). 홈 시트가 덮어 아일랜드가 내려가도 마지막 값을 둬서 홈이 다시 배치되지 않는다.
    var islandInset by remember { mutableStateOf(0.dp) }
    // 홈에서 러닝 준비로 넘어가면 하단 탭을 바로 빼지 않고 나가는 홈과 같이 흐리게 뺀다. 그동안은 탭이 있던 배치를 그대로 둔다.
    // 탭을 바로 빼면 NavHost 영역이 줄어 세로 가운데 둔 잠긴 홈 문구·"측정 시작" 버튼이 위로 튀었다가 내려왔다(S15P31E104-683).
    val lastBarRoute = remember { LastBarRoute() }
    val barLeaving =
        remember(currentRoute) { mutableStateOf(hideBottomBar && LearnRunRoutes.fadesThrough(lastBarRoute.route, currentRoute)) }
    if (!hideBottomBar) {
        lastBarRoute.route = currentRoute
        lastBarRoute.destination = currentDestination
    }
    val barAlpha = remember { Animatable(1f) }
    val barExit = LearnRunTheme.motion.exit
    LaunchedEffect(barLeaving) {
        if (barLeaving.value) {
            barAlpha.snapTo(1f)
            barAlpha.animateTo(0f, barExit.tween())
            barLeaving.value = false
        }
        barAlpha.snapTo(1f)
    }
    val showBar = !hideBottomBar || barLeaving.value
    val underIsland =
        if (hideBottomBar) {
            barLeaving.value && LearnRunRoutes.drawsUnderNavIsland(lastBarRoute.route)
        } else {
            LearnRunRoutes.drawsUnderNavIsland(currentRoute)
        }
    // 하위 화면으로 넘어가는 동안에도 탭 화면의 아래 여백을 그대로 둔다. 여기서 0으로 바꾸면 맨 아래까지 내린 스크롤이
    // 여백만큼 잘린 채 저장돼, 뒤로 돌아왔을 때 맨 아래보다 위에서 멈춘다.
    val tabInset = islandInset
    val layoutDirection = LocalLayoutDirection.current
    val tabSwitch = remember { TabSwitch() }
    val motion = LearnRunTheme.motion
    val navTransitions =
        remember(tabSwitch, motion) {
            NavFadeTransitions(
                instant = tabSwitch::isInstant,
                fadeThrough = { scope ->
                    LearnRunRoutes.fadesThrough(scope.initialState.destination.route, scope.targetState.destination.route)
                },
                motion = motion,
            )
        }
    // 지금 탭을 다시 눌렀을 때 탭 첫 화면을 맨 위로 올리는 신호.
    val tabReselect = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }
    // 하단 탭으로 탭 첫 화면을 새로 연 횟수. 탭 화면의 등장 애니메이션을 다시 재생하는 key다(S15P31E104-644).
    // 홈은 탭을 오가도 back stack의 같은 화면 기록이 남아 key 없이는 처음 한 번만 재생됐다.
    val tabEntrances = rememberSaveable(saver = TabEntrances.Saver) { TabEntrances() }
    DisposableEffect(navController) {
        val listener = NavController.OnDestinationChangedListener { _, destination, _ -> tabSwitch.onDestinationChanged(destination.route) }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }
    // 하단 탭을 숨기는 첫 실행·달리기 전 화면은 "다음"·"건너뛰기" 같은 CTA가 화면 아래에 고정돼 있다.
    // 스낵바가 그 위를 덮어 터치를 가로채지 않게 이 화면들에서는 상태 표시줄 아래 위쪽에 띄운다(DESIGN.md 공용 UI 우선).
    // 006 종료 직후 결과를 처음 본 것으로 남긴다(011 새 결과 표시). 009 결과 화면과, 009를 거치지 않는 측정 결과 경로가 같이 쓴다.
    val markResultSeen: suspend (runId: String) -> Unit = { runId ->
        val id = Id.parse(runId).getOrNull()
        if (signedIn && stageAccountId != null && id != null) resultSeen?.markSeen(id, ViewOrigin.RESULT_SCREEN)
    }
    // 가입·온보딩이나 이어 달리기 화면은 덮지 않고, 앱을 켜서 홈으로 들어갈 때만 덮는다.
    // 시작 덮개 상한(3초)이 지난 뒤 온보딩 미완료가 늦게 와도, 게이트가 온보딩으로 돌리는 동안 나가는 홈이 보이거나 눌리지 않게
    // 그 전환 동안만 다시 덮는다(S15P31E104-628). 판정은 게이트와 같은 [needsOnboarding]이다.
    val redirectingToOnboarding =
        signedIn && onboardingCompleted != null && stageVisible && needsOnboarding(LearnRunRoutes.STAGE, completed, stageReady)
    val coverStartup =
        (showStartupLoading && (currentRoute == null || currentRoute == LearnRunRoutes.STAGE)) || redirectingToOnboarding
    // 시작 덮개는 NavHost와 하단 탭을 따로 덮고, 그 위 가운데에 읽는 중 표시를 둔다. 빈 바탕만 2~3초 보이지 않게 한다(S15P31E104-645).
    val coverColor = LearnRunTheme.colors.screen
    Scaffold(
        modifier = modifier,
        // 화면이 바뀌는 사이 NavHost가 비는 프레임에도 기본 검은 바탕 대신 앱 화면 바탕이 보이게 한다(019 FR-013).
        containerColor = LearnRunTheme.colors.screen,
        // 앱은 상태 표시줄·내비게이션 바 뒤까지 화면 바탕을 그린다(edge-to-edge). 기본값(systemBars)을 두면 NavHost가 두 바 안쪽에서
        // 시작해 두 바 자리에 이 containerColor 띠가 보였다(S15P31E104-676). 시스템 바 인셋은 각 화면이 내용에만 건다.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { if (!hideBottomBar) SnackbarHost(snackbarHostState) },
        // 첫 실행 흐름·달리는 중·설정 하위 화면에서는 하단 탭을 숨긴다.
        bottomBar = {
            if (showBar) {
                Box(Modifier.startupCover(coverStartup, coverColor).graphicsLayer { alpha = barAlpha.value }) {
                    LearnRunBottomBar(
                        tabs = tabs,
                        navController = navController,
                        tabSwitch = tabSwitch,
                        onMeasured = { islandInset = it },
                        onReselectRoot = { tabReselect.tryEmit(Unit) },
                        onTabEntered = tabEntrances::enter,
                        // 사라지는 동안에는 홈에 있던 모습(고른 탭·시트에 가려 숨은 상태) 그대로 흐려진다.
                        shownDestination = lastBarRoute.destination.takeIf { hideBottomBar },
                    )
                }
            }
        },
    ) { innerPadding ->
        // 탭 첫 화면은 아일랜드 아래까지 그리고 LocalNavIslandInset만큼만 피한다. 하단 탭을 숨긴 화면은 내비게이션 바 뒤까지 그리고
        // 내비게이션 바는 화면이 피한다. 나머지 화면은 아일랜드 위에서 끝난다.
        // 시작 덮개의 읽는 중 표시도 같은 영역 가운데에 두어 홈 계획을 읽는 중 표시와 자리가 맞는다.
        val navHostArea =
            Modifier.padding(
                start = innerPadding.calculateStartPadding(layoutDirection),
                top = innerPadding.calculateTopPadding(),
                end = innerPadding.calculateEndPadding(layoutDirection),
                bottom = if (underIsland || hideBottomBar) 0.dp else innerPadding.calculateBottomPadding(),
            )
        NavHost(
            navController = navController,
            startDestination = startDestination,
            // 화면이 바뀌는 동안 버튼 연타로 같은 화면이 여러 겹 쌓이지 않게 터치를 막는다(S15P31E104-617).
            modifier =
                navHostArea
                    .blockTouchesWhileNavigating(navController)
                    .startupCover(coverStartup, coverColor),
            // 하단 탭으로 탭 첫 화면끼리 바꿀 때만 겹쳐 보이지 않게 바로 바꾼다. 나머지는 NavHost 기본 crossfade 그대로다.
            // 뒤로 가기는 navigate를 거치지 않아 tabSwitch가 비어 있으므로 crossfade한다. 뒤로 키·시스템 뒤로·뒤로 제스처 모두
            // 같은 페이드다(S15P31E104-650).
            enterTransition = navTransitions.enter,
            exitTransition = navTransitions.exit,
            popEnterTransition = navTransitions.popEnter,
            popExitTransition = navTransitions.popExit,
            predictivePopEnterTransition = navTransitions.predictivePopEnter,
            predictivePopExitTransition = navTransitions.predictivePopExit,
        ) {
            composable(LearnRunRoutes.SIGNUP) {
                signupScreen { newAccount ->
                    // 새 계정은 002 온보딩으로, 기존 계정은 홈으로 간다(US1 AS1).
                    navController.navigate(if (newAccount) LearnRunRoutes.ONBOARDING else LearnRunRoutes.STAGE) {
                        popUpTo(LearnRunRoutes.SIGNUP) { inclusive = true }
                    }
                }
            }
            // 002 온보딩(T154). 마치면 권한 설명 → 배터리 안내 → 005 첫 측정 시작 순서로 간다(FR-006). 온보딩으로는 돌아오지 않는다.
            // 012 RunReminderPrompt가 알림 설정을 저장하고, 002는 onDone·onSkip 결과로 온보딩을 완료한다. 첫 실행 흐름이라 하단 탭은 숨긴다.
            if (onboardingGraph != null) {
                onboardingGraph(
                    this,
                    navController,
                    onboardingReminder,
                    {
                        navController.navigate(LearnRunRoutes.PERMISSION) {
                            popUpTo(LearnRunRoutes.ONBOARDING) { inclusive = true }
                        }
                    },
                )
            } else {
                composable(LearnRunRoutes.ONBOARDING) {
                    DestinationPlaceholder(
                        title = stringResource(R.string.onboarding_placeholder_title),
                        onBack = { navController.popBackOrStageHome() },
                    )
                }
            }
            composable(LearnRunRoutes.STAGE) {
                // 앱을 켤 때 시작 덮개 아래에서 재생이 끝나 버리지 않게, 덮개가 걷히면 다시 재생한다.
                val homeEntrance = if (coverStartup) STARTUP_COVERED_ENTRANCE else tabEntrances[TopLevelDestination.STAGE]
                CompositionLocalProvider(
                    LocalNavIslandInset provides tabInset,
                    LocalTabReselect provides tabReselect,
                    LocalTabEntranceKey provides homeEntrance,
                ) {
                    key(stageAccountId) {
                        val plan = todayPlan
                        val homeFailure = homeLoadState as? StageHomeLoadState.Error
                        if (plan == null || homeFailure != null) {
                            StageHomeLoadStatus(homeFailure, { stageViewModel?.retry() })
                        } else {
                            StageHomeScreen(
                                plan = plan,
                                lockedContent = {
                                    AssessmentLockedSlot(
                                        assessment = assessment,
                                        onStart = {
                                            val route = LearnRunRoutes.assessmentStart(MeasurementType.FIRST)
                                            navController.navigate(route) { launchSingleTop = true }
                                        },
                                        onPending = { navController.navigate(AssessmentRoutes.pending(it)) },
                                    )
                                },
                                // 시트의 출발은 지난 단계(번호) 아니면 현재 스테이지 기록 유지(null)다. 현재 스테이지면 기록 유지를 명시한다(S15P31E104-594).
                                // 홈에서 여는 화면은 launchSingleTop으로 연다. 버튼을 빠르게 두 번 누르면 같은 준비 화면이 두 번 쌓여
                                // 뒤로가기를 두 번 눌러야 홈에 왔다(019 U9, 2026-11-15 S20 울트라).
                                onStartRun = { lower ->
                                    navController.navigate(
                                        LearnRunRoutes.stageRunStart(
                                            lowerStage = lower,
                                            currentMaintenance =
                                                lower == null,
                                        ),
                                    ) { launchSingleTop = true }
                                },
                                onStartChallenge = { navController.navigate(LearnRunRoutes.stageRunStart(it)) { launchSingleTop = true } },
                                onSetNextGoal = { navController.navigate(LearnRunRoutes.nextGoal()) { launchSingleTop = true } },
                                isHomeVisible = signedIn && currentRoute == LearnRunRoutes.STAGE,
                                onLowerStageSuggestionShown = { stageViewModel?.onLowerStageSuggestionShown(it) },
                                modifier = Modifier.testTag(NavigationTestTags.STAGE_HOME),
                                topBarContent = homeTopBar,
                                progress = homeProgress?.invoke(),
                                stageSheetContent = homeStageSheetContent,
                                bottomCardContent = homeBottomCard,
                            )
                        }
                    }
                }
            }
            recordsGraph(
                listScreen = {
                    CompositionLocalProvider(
                        LocalNavIslandInset provides tabInset,
                        LocalTabReselect provides tabReselect,
                        LocalTabEntranceKey provides tabEntrances[TopLevelDestination.RECORDS],
                    ) {
                        val models = recordsModels
                        if (models != null) {
                            key(models.account) {
                                val model = models.list
                                RecordsListRoute(
                                    model,
                                    // 앨범은 기록 탭 안 앨범 카드의 "전체"로 연다.
                                    onOpenAlbum = {
                                        navController.navigate(
                                            RecordsDestinations.album(
                                                java.time.YearMonth.from(preRunClock.now().atZone(preRunClock.zoneId())),
                                            ),
                                        )
                                    },
                                    onOpenDetail = { navController.navigate(RecordsDestinations.detail(it.toString())) },
                                    onOpenGrowth = { navController.navigate(RecordsDestinations.GROWTH) },
                                    onOpenWeight = { navController.navigate(RecordsDestinations.WEIGHT) },
                                    // 018 주간 리포트는 저장소가 있을 때만 바로가기 카드로 연다.
                                    onOpenWeeklyReport = weeklyReports?.let { { navController.navigate(RecordsDestinations.WEEKLY) } },
                                    cumulativeDistanceViewModel =
                                        cumulativeDistanceModel ?: distanceMilestones?.let { repository ->
                                            viewModel<CumulativeDistanceViewModel>(
                                                recordsOwner,
                                                key = "records-cumulative-distance",
                                            ) {
                                                CumulativeDistanceViewModel(repository)
                                            }
                                        },
                                    summaryViewModel = models.summary,
                                )
                            }
                        } else {
                            Column(modifier = Modifier.fillMaxSize()) {
                                // 011 기록 저장소가 없을 때만 012 상단 요약을 따로 붙인다. 있으면 011 상단이 RecordsRewardSource로 같은 값을 보인다.
                                recordsHeader?.invoke()
                                DestinationPlaceholder(
                                    title = stringResource(R.string.records_home_title),
                                    tag = NavigationTestTags.RECORDS_HOME,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                },
                detailScreen = { rawId ->
                    // 아일랜드 아래까지 그리므로 본문 끝을 아일랜드 높이만큼 띄운다.
                    CompositionLocalProvider(LocalNavIslandInset provides tabInset) {
                        val id = Id.parse(rawId).getOrNull()
                        if (signedIn && stageAccountId != null && id != null && records != null && resultSeen != null) {
                            // 003 측정 체감 강도는 report가 아니라 MeasurementResult에 저장된다(예전 측정 상세 대체 경로용).
                            val history =
                                key(stageAccountId, id) {
                                    val historyFlow = remember(assessment) { assessment?.observeHistory() ?: flowOf(emptyList()) }
                                    val loaded by historyFlow.collectAsStateWithLifecycle(initialValue = null)
                                    loaded
                                }
                            val measurement = history?.firstOrNull { it.runId == id }
                            val assessmentExertion = measurement?.perceivedExertion
                            val model =
                                viewModel<RecordDetailViewModel>(recordsOwner, key = "record-detail-$id") {
                                    RecordDetailViewModel(id, records, resultSeen) { runId, level -> updateRecordRpe(runId, level) }
                                }
                            val detail: @Composable (RecordDetailSlots) -> Unit = { slots ->
                                RecordDetailRoute(
                                    model,
                                    onBack = { navController.popBackStack() },
                                    onOpenGraph = { runId ->
                                        when {
                                            onOpenRecordGraph != null -> onOpenRecordGraph(runId)

                                            // 011 상세에서 지난 기록의 009 지표 그래프를 연다(009 FR-028).
                                            metricsScreen != null -> navController.navigate(ReportRoutes.metrics(runId.toString()))

                                            else -> graphUnavailable = true
                                        }
                                    },
                                    onContinueAssessment = { runId -> navController.navigate(AssessmentRoutes.result(runId)) },
                                    assessmentExertion = assessmentExertion,
                                    slots = slots,
                                )
                            }
                            // 오늘의 한 장은 사진을 고르면 상세 대신 카드 화면을 그리므로 상세 본문을 감싼다.
                            val oldDetail: @Composable () -> Unit = {
                                if (detailRecordCard != null) {
                                    detailRecordCard(id) { section, onShareCard ->
                                        detail(
                                            RecordDetailSlots(
                                                routeMap = detailRouteMap,
                                                fatigue = detailFatigue,
                                                recordCard = section,
                                                onShareCard = onShareCard,
                                            ),
                                        )
                                    }
                                } else {
                                    detail(RecordDetailSlots(routeMap = detailRouteMap, fatigue = detailFatigue))
                                }
                            }
                            if (recordResultScreen != null) {
                                // 기록 유지·기록 도전·실력 측정은 결과 화면과 같은 화면이다. 열람 표시는 011 상세가 하던 대로 남긴다.
                                LaunchedEffect(id, resultSeen) { resultSeen.markSeen(id, ViewOrigin.RECORD_DETAIL) }
                                recordResultScreen(
                                    rawId,
                                    { navController.popBackStack() },
                                    { navController.navigate(LearnRunRoutes.settingsItem(SettingsItem.CONSENT)) },
                                )
                            } else {
                                oldDetail()
                            }
                        } else {
                            DestinationPlaceholder(
                                title = stringResource(R.string.records_home_title),
                                onBack = { navController.popBackOrStageHome() },
                            )
                        }
                    }
                },
                growthScreen = {
                    CompositionLocalProvider(LocalNavIslandInset provides tabInset) {
                        if (signedIn && stageAccountId != null && records != null) {
                            key(stageAccountId) {
                                val model =
                                    viewModel<GrowthViewModel>(recordsOwner, key = "records-growth") {
                                        GrowthViewModel(records)
                                    }
                                GrowthRoute(model, onBack = { navController.popBackStack() })
                            }
                        } else {
                            DestinationPlaceholder(
                                title = stringResource(R.string.records_home_title),
                                onBack = { navController.popBackOrStageHome() },
                            )
                        }
                    }
                },
                albumScreen = { rawMonth ->
                    CompositionLocalProvider(LocalNavIslandInset provides tabInset) {
                        val account = stageAccountId
                        if (signedIn && account != null && records != null && albumCards != null) {
                            key(recordsOwner) {
                                val model =
                                    viewModel<com.learnrun.feature.records.album.AlbumViewModel>(
                                        recordsOwner,
                                        key = "records-album-$rawMonth",
                                    ) {
                                        com.learnrun.feature.records.album.AlbumViewModel(
                                            records,
                                            albumCards,
                                            preRunClock,
                                            account,
                                            runCatching {
                                                java.time.YearMonth.parse(
                                                    rawMonth,
                                                )
                                            }.getOrElse { java.time.YearMonth.from(preRunClock.now().atZone(preRunClock.zoneId())) },
                                        )
                                    }
                                com.learnrun.feature.records.album.AlbumRoute(
                                    model,
                                    onBack = { navController.popBackStack() },
                                    onOpenDetail = { navController.navigate(RecordsDestinations.detail(it.toString())) },
                                )
                            }
                        } else {
                            DestinationPlaceholder(
                                title = stringResource(R.string.records_home_title),
                                onBack = { navController.popBackOrStageHome() },
                            )
                        }
                    }
                },
                weightScreen = {
                    CompositionLocalProvider(LocalNavIslandInset provides tabInset) {
                        if (signedIn && stageAccountId != null && records != null && weightRecords != null) {
                            key(recordsOwner) {
                                val model =
                                    viewModel<WeightViewModel>(recordsOwner, key = "records-weight") {
                                        WeightViewModel(records, weightRecords, preRunClock)
                                    }
                                WeightRoute(model) { navController.popBackStack() }
                            }
                        } else {
                            // 자리 표시 화면이 뒤로 키를 그리므로 따로 버튼을 두지 않는다.
                            DestinationPlaceholder(
                                title = stringResource(com.learnrun.feature.records.R.string.weight_unavailable),
                                onBack = { navController.popBackOrStageHome() },
                            )
                        }
                    }
                },
                weeklyListScreen = {
                    CompositionLocalProvider(LocalNavIslandInset provides tabInset) {
                        if (signedIn && stageAccountId != null && weeklyReports != null) {
                            key(stageAccountId) {
                                val model =
                                    viewModel<WeeklyReportListViewModel>(recordsOwner, key = "records-weekly") {
                                        WeeklyReportListViewModel(
                                            weeklyReports,
                                            weeklyConsents?.observeEffective()?.map { it.isGranted(ConsentKind.AI_FEEDBACK) }
                                                ?: flowOf(true),
                                        )
                                    }
                                WeeklyReportListRoute(
                                    model,
                                    onBack = { navController.popBackStack() },
                                    onOpen = { navController.navigate(RecordsDestinations.weekly(it)) },
                                    consentNotice = {
                                        AiFeedbackConsentNotice(
                                            { navController.navigate(LearnRunRoutes.settingsItem(SettingsItem.CONSENT)) },
                                        )
                                    },
                                )
                            }
                        } else {
                            DestinationPlaceholder(
                                title = stringResource(R.string.records_home_title),
                                onBack = { navController.popBackOrStageHome() },
                            )
                        }
                    }
                },
                weeklyDetailScreen = { rawWeek ->
                    CompositionLocalProvider(LocalNavIslandInset provides tabInset) {
                        val week = runCatching { LocalDate.parse(rawWeek) }.getOrNull()
                        if (signedIn && stageAccountId != null && weeklyReports != null && week != null) {
                            key(stageAccountId, week) {
                                val model =
                                    viewModel<WeeklyReportDetailViewModel>(recordsOwner, key = "records-weekly-$week") {
                                        WeeklyReportDetailViewModel(week, weeklyReports)
                                    }
                                WeeklyReportDetailRoute(
                                    model,
                                    onBack = { navController.popBackStack() },
                                    onOpenRun = { navController.navigate(RecordsDestinations.detail(it.toString())) },
                                )
                            }
                        } else {
                            DestinationPlaceholder(
                                title = stringResource(R.string.records_home_title),
                                onBack = { navController.popBackOrStageHome() },
                            )
                        }
                    }
                },
            )
            composable(LearnRunRoutes.SETTINGS) {
                CompositionLocalProvider(
                    LocalNavIslandInset provides tabInset,
                    LocalTabReselect provides tabReselect,
                    LocalTabEntranceKey provides tabEntrances[TopLevelDestination.SETTINGS],
                ) {
                    val voiceOn = voiceGuidance?.enabled?.collectAsStateWithLifecycle()
                    val autoFinishOn = goalAutoFinish?.enabled?.collectAsStateWithLifecycle()
                    val scope = rememberCoroutineScope()
                    SettingsScreen(
                        // 배터리 최적화는 OS 값이라 화면에 돌아올 때마다 다시 읽는다.
                        summary = (settingsSummary?.invoke() ?: SettingsSummary()).copy(batteryExempt = rememberBatteryOptimizationOff()),
                        onItemClick = { item -> navController.navigate(LearnRunRoutes.settingsItem(item)) },
                        voiceGuideOn = voiceOn?.value,
                        onVoiceGuideChange = { on -> voiceGuidance?.let { scope.launch { it.setEnabled(on) } } },
                        goalAutoFinishOn = autoFinishOn?.value,
                        onGoalAutoFinishChange = { on -> goalAutoFinish?.let { scope.launch { it.setEnabled(on) } } },
                        onWeeklyReportChange =
                            profiles?.let { repository ->
                                { on: Boolean ->
                                    scope.launch { repository.patch(ProfilePatch(weeklyReportNotificationReceive = Patch.Set(on))) }
                                    Unit
                                }
                            },
                    )
                }
            }
            composable(LearnRunRoutes.PERMISSION) {
                if (permissionStateProvider != null) {
                    // 온보딩을 지우고 들어오므로 뒤에 화면이 없다. 뒤로 가면 홈으로 간다(019 FR-010).
                    PermissionFlowRoute(
                        provider = permissionStateProvider,
                        onFinished = {
                            navController.navigate(LearnRunRoutes.BATTERY_GUIDE) {
                                popUpTo(LearnRunRoutes.PERMISSION) { inclusive = true }
                            }
                        },
                        onBack = { navController.popBackOrStageHome() },
                    )
                } else {
                    DestinationPlaceholder(
                        title = stringResource(R.string.settings_item_permission),
                        onBack = { navController.popBackOrStageHome() },
                    )
                }
            }
            composable(LearnRunRoutes.BATTERY_GUIDE) {
                if (permissionStateProvider != null) {
                    BatteryGuideRoute(
                        provider = permissionStateProvider,
                        onFinished = {
                            // 스테이지가 이미 있으면 첫 측정을 다시 권하지 않고 홈으로 보낸다(S15P31E104-549).
                            navController.navigate(firstRunFlowExit(stageReady)) {
                                popUpTo(LearnRunRoutes.BATTERY_GUIDE) { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                        onBack = { navController.popBackOrStageHome() },
                    )
                } else {
                    DestinationPlaceholder(
                        title = stringResource(R.string.settings_item_battery),
                        onBack = { navController.popBackOrStageHome() },
                    )
                }
            }
            // 기존 호출의 run-start는 첫 측정 준비로 이어 준다.
            composable(LearnRunRoutes.RUN_START) {
                LaunchedEffect(Unit) {
                    navController.navigate(LearnRunRoutes.assessmentStart(MeasurementType.FIRST)) {
                        popUpTo(LearnRunRoutes.RUN_START) { inclusive = true }
                    }
                }
            }
            composable(
                LearnRunRoutes.STAGE_RUN_START,
                arguments =
                    listOf(
                        // 문자열로 받아 숫자가 아니면 도전 대상 없이(기본 선택) 연다.
                        navArgument(LearnRunRoutes.STAGE_RUN_CHALLENGE) {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        },
                        navArgument(LearnRunRoutes.STAGE_RUN_LOWER) {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        },
                        navArgument(LearnRunRoutes.STAGE_RUN_MAINTENANCE) {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        },
                    ),
            ) { backStackEntry ->
                val challengeTarget = backStackEntry.arguments?.getString(LearnRunRoutes.STAGE_RUN_CHALLENGE)?.toIntOrNull()
                val lowerStage = backStackEntry.arguments?.getString(LearnRunRoutes.STAGE_RUN_LOWER)?.toIntOrNull()
                val currentMaintenance = backStackEntry.arguments?.getString(LearnRunRoutes.STAGE_RUN_MAINTENANCE) == "true"
                val plan = todayPlan
                when {
                    plan == null -> {
                        StagePlanLoading()
                    }

                    plan.readiness == StageReadiness.NEEDS_ONBOARDING -> {
                        LaunchedEffect(Unit) {
                            navController.navigate(LearnRunRoutes.ONBOARDING) {
                                popUpTo(LearnRunRoutes.STAGE_RUN_START) { inclusive = true }
                            }
                        }
                    }

                    plan.readiness == StageReadiness.NEEDS_FIRST_ASSESSMENT -> {
                        LaunchedEffect(Unit) {
                            navController.navigate(LearnRunRoutes.FIRST_ASSESSMENT_START) {
                                popUpTo(LearnRunRoutes.STAGE_RUN_START) { inclusive = true }
                            }
                        }
                    }

                    plan.readiness == StageReadiness.NEEDS_LADDER_SELECTION -> {
                        PendingSelectionRedirect(
                            assessment = assessment,
                            onPending = {
                                navController.navigate(AssessmentRoutes.pending(it)) {
                                    popUpTo(LearnRunRoutes.STAGE_RUN_START) { inclusive = true }
                                }
                            },
                            onBack = { navController.popBackStack() },
                        )
                    }

                    else -> {
                        PreRunStart(
                            entry = PreRunRoute.stage(challengeTarget, lowerStage, currentMaintenance),
                            reader = planReader,
                            profiles = profiles,
                            stages = stages,
                            accountId = stageAccountId,
                            drafts = preRunDrafts,
                            weather = preRunWeather,
                            clock = preRunClock,
                            ids = preRunIds,
                            controller = preRunController,
                            gps = preRunGps,
                            gpsMonitor = preRunGpsMonitor,
                            permissions = permissionStateProvider,
                            watchStatus = preRunWatchStatus,
                            onWatchSettings = { navController.navigate(LearnRunRoutes.settingsItem(SettingsItem.WATCH)) },
                            onRequestWatchPermission = requestWatchPermission,
                            onOpenRun = {
                                navController.navigate(LearnRunRoutes.RUN) {
                                    popUpTo(LearnRunRoutes.STAGE_RUN_START) { inclusive = true }
                                    launchSingleTop = true
                                }
                            },
                            onBack = { navController.popBackOrStageHome() },
                            onSetNextGoal = { navController.navigate(LearnRunRoutes.nextGoal()) },
                            modifier = Modifier.testTag("run_start_stage"),
                        )
                    }
                }
            }
            composable(
                LearnRunRoutes.NEXT_GOAL,
                arguments =
                    listOf(
                        navArgument(LearnRunRoutes.NEXT_GOAL_MEASUREMENT) {
                            type = NavType.StringType
                            nullable = true
                            defaultValue = null
                        },
                    ),
            ) { entry ->
                val measurementId =
                    entry.arguments
                        ?.getString(LearnRunRoutes.NEXT_GOAL_MEASUREMENT)
                        ?.let { Id.parse(it).getOrNull() }
                val preview = previewNextJourney
                val start = startNextJourney
                if (preview != null && start != null) {
                    val nextGoalViewModel =
                        viewModel(key = "next-goal-$stageAccountId-$measurementId") {
                            NextGoalViewModel(preview, start, planReader, measurementId)
                        }
                    NextGoalRoute(
                        viewModel = nextGoalViewModel,
                        onBack = { navController.popBackOrStageHome() },
                        onReassess = { navController.navigate(AssessmentRoutes.REASSESS) },
                        onStarted = { navController.goStageHome() },
                        modifier = Modifier.testTag(NavigationTestTags.NEXT_GOAL),
                    )
                } else {
                    DestinationPlaceholder(
                        title = stringResource(com.learnrun.feature.stage.R.string.next_goal_title),
                        tag = NavigationTestTags.NEXT_GOAL,
                        onBack = { navController.popBackOrStageHome() },
                    )
                }
            }
            composable(LearnRunRoutes.FIRST_ASSESSMENT_START) {
                PreRunStart(
                    entry = PreRunRoute.assessment(MeasurementType.FIRST),
                    reader = planReader,
                    profiles = profiles,
                    stages = stages,
                    accountId = stageAccountId,
                    drafts = preRunDrafts,
                    weather = preRunWeather,
                    clock = preRunClock,
                    ids = preRunIds,
                    controller = preRunController,
                    gps = preRunGps,
                    gpsMonitor = preRunGpsMonitor,
                    permissions = permissionStateProvider,
                    watchStatus = preRunWatchStatus,
                    onWatchSettings = { navController.navigate(LearnRunRoutes.settingsItem(SettingsItem.WATCH)) },
                    onRequestWatchPermission = requestWatchPermission,
                    onOpenRun = {
                        navController.navigate(LearnRunRoutes.RUN) {
                            popUpTo(LearnRunRoutes.FIRST_ASSESSMENT_START) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                    onBack = { navController.popBackOrStageHome() },
                    onSetNextGoal = { navController.navigate(LearnRunRoutes.nextGoal()) },
                    modifier = Modifier.testTag("run_start_assessment_first"),
                )
            }
            composable(LearnRunRoutes.REASSESSMENT_START) {
                PreRunStart(
                    entry = PreRunRoute.assessment(MeasurementType.REASSESSMENT),
                    reader = planReader,
                    profiles = profiles,
                    stages = stages,
                    accountId = stageAccountId,
                    drafts = preRunDrafts,
                    weather = preRunWeather,
                    clock = preRunClock,
                    ids = preRunIds,
                    controller = preRunController,
                    gps = preRunGps,
                    gpsMonitor = preRunGpsMonitor,
                    permissions = permissionStateProvider,
                    watchStatus = preRunWatchStatus,
                    onWatchSettings = { navController.navigate(LearnRunRoutes.settingsItem(SettingsItem.WATCH)) },
                    onRequestWatchPermission = requestWatchPermission,
                    onOpenRun = {
                        navController.navigate(LearnRunRoutes.RUN) {
                            popUpTo(LearnRunRoutes.REASSESSMENT_START) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                    onBack = { navController.popBackOrStageHome() },
                    onSetNextGoal = { navController.navigate(LearnRunRoutes.nextGoal()) },
                    modifier = Modifier.testTag("run_start_assessment_reassessment"),
                )
            }
            composable(LearnRunRoutes.RUN) {
                if (runScreen != null) {
                    val scope = rememberCoroutineScope()
                    val discardedMessage = stringResource(R.string.run_discarded_short)
                    val restTimeoutMessage = stringResource(R.string.run_discarded_short_rest_timeout)
                    val backBlockedMessage = stringResource(R.string.run_back_blocked)
                    // 달리는 중(일시정지 포함)에는 시스템 뒤로가기로 나가지 않는다. 실수로 나가면 기록이 끊기므로 화면 안 일시정지·종료로만
                    // 나간다(019 QA 하단 탭 없는 화면 표). 누를 때만 짧게 안내하고, 연달아 눌러도 안내가 쌓이지 않게 앞 안내는 거둔다.
                    var backBlockedHint by remember { mutableStateOf<Job?>(null) }
                    BackHandler {
                        backBlockedHint?.cancel()
                        backBlockedHint = scope.launch { snackbarHostState.showSnackbar(backBlockedMessage) }
                    }
                    runScreen(
                        { runId ->
                            navController.navigate(LearnRunRoutes.runResult(runId)) {
                                popUpTo(LearnRunRoutes.RUN) { inclusive = true }
                            }
                        },
                        { restTimeout ->
                            // 워밍업 3분을 못 채운 기록은 저장하지 않았다. 결과 화면 없이 홈으로 돌아가 알린다(009 FR-006, 2026-11-06).
                            // 이 화면 scope는 홈으로 가며 취소돼 안내가 바로 사라지므로 화면 밖 noticeScope에서 띄운다(2026-11-16).
                            navController.goStageHome()
                            val message = if (restTimeout) restTimeoutMessage else discardedMessage
                            noticeScope.launch { snackbarHostState.showSnackbar(message) }
                        },
                        { runId ->
                            // 측정은 009 결과를 거치면 그 화면이 하단 탭 있는 화면이라 한 프레임 탭과 아래 여백이 생겨 검게 깜빡인다(019 FR-013, QA-08).
                            // 003 결과로 바로 가고, 009가 하던 결과 열람 기록만 남긴다.
                            scope.launch { markResultSeen(runId) }
                            val id = Id.parse(runId).getOrNull()
                            // runId는 006이 만든 값이라 늘 읽힌다. 못 읽으면 009가 "기록을 찾을 수 없어요"로 받아 주도록 예전 경로로 보낸다.
                            navController.navigate(id?.let(AssessmentRoutes::result) ?: LearnRunRoutes.runResult(runId)) {
                                popUpTo(LearnRunRoutes.RUN) { inclusive = true }
                            }
                        },
                    )
                } else {
                    DestinationPlaceholder(title = stringResource(R.string.run_title), onBack = { navController.popBackOrStageHome() })
                }
            }
            // 009 결과 화면. resultScreen이 없으면(화면 뼈대 테스트) 009 자리 표시 화면이다.
            // 닫기는 들어온 경로와 측정 기록 여부로 정한다(FR-037, T047 closeReport). 측정 기록은 003 결과 route로 넘긴다.
            reportGraph(
                resultScreen =
                    resultScreen?.let { screen ->
                        { runId ->
                            CompositionLocalProvider(LocalNavIslandInset provides tabInset) {
                                LaunchedEffect(runId, recordsOwner, resultSeen) { markResultSeen(runId) }
                                screen(
                                    runId,
                                    { navController.closeReport(runId, isAssessment = false, routes = reportExitRoutes) },
                                    { id -> navController.closeReport(id, isAssessment = true, routes = reportExitRoutes) },
                                    { navController.navigate(ReportRoutes.metrics(runId)) },
                                    { navController.navigate(LearnRunRoutes.settingsItem(SettingsItem.CONSENT)) },
                                )
                            }
                        }
                    },
                metricsScreen =
                    metricsScreen?.let { screen ->
                        { runId ->
                            CompositionLocalProvider(LocalNavIslandInset provides tabInset) {
                                screen(runId) { navController.popBackStack() }
                            }
                        }
                    },
            )
            // 003 측정 결과·사다리 제안·실력 측정.
            assessmentGraph(
                repository = assessment,
                navigation =
                    AssessmentNavigation(
                        toProposal = { reservationId ->
                            navController.navigate(AssessmentRoutes.recommend(reservationId)) {
                                popUpTo(AssessmentRoutes.RESULT) { inclusive = true }
                            }
                        },
                        // 재측정이 지금 여정 1단계 이상이면 수준 안내로 간다. 결과 화면은 뒤로 가기에 남기지 않는다(T127).
                        toLevel = { runId ->
                            navController.navigate(AssessmentRoutes.level(runId)) {
                                popUpTo(AssessmentRoutes.RESULT) { inclusive = true }
                            }
                        },
                        // 004 다음 목표 대기 중 재측정은 수준 판단 없이 다음 목표 정하기로 측정을 넘긴다(003 T115, 004 contracts §6).
                        toNextGoal = { measurementId ->
                            navController.navigate(LearnRunRoutes.nextGoal(measurementId)) {
                                popUpTo(AssessmentRoutes.RESULT) { inclusive = true }
                            }
                        },
                        // 실력 측정 진입(assessment/reassess)은 뒤로 가기에 남기지 않는다.
                        toMeasurementStart = {
                            val type =
                                if (
                                    navController.currentDestination?.route == AssessmentRoutes.REASSESS ||
                                    todayPlan?.readiness == StageReadiness.READY
                                ) {
                                    MeasurementType.REASSESSMENT
                                } else {
                                    MeasurementType.FIRST
                                }
                            navController.navigateToMeasurementStart(type)
                        },
                        onFinished = {
                            navController.navigate(LearnRunRoutes.STAGE) {
                                popUpTo(navController.homeRootId())
                                launchSingleTop = true
                            }
                        },
                        runRouteMap = assessmentRouteMap,
                        // 결과·수준 안내를 그냥 닫으면 홈으로 간다(019 FR-011). 첫 실행 흐름은 앞 화면을 모두 지우고 와서 뒤에 화면이 없다.
                        onClose = { navController.goStageHome() },
                    ),
            )
            // 스위치 항목(음성 안내·목표 달성 시 자동 종료)은 메인에서 바로 바꿔 따로 route가 없다.
            visibleSettingsItems().filter { !it.toggle }.forEach { item ->
                composable(LearnRunRoutes.settingsItem(item)) {
                    val onBack: () -> Unit = { navController.popBackStack() }
                    when {
                        // 계정은 프로필 화면 하나에서 닉네임·로그아웃·기록 초기화·계정 삭제를 한다(디자인 177~180).
                        accountScreen != null && item.group == SettingsGroup.ACCOUNT -> {
                            accountScreen(item, onBack) {
                                navController.navigate(LearnRunRoutes.ONBOARDING) {
                                    popUpTo(navController.homeRootId()) { inclusive = true }
                                }
                            }
                        }

                        item == SettingsItem.CONSENT && consentSettings != null -> {
                            consentSettings(onBack)
                        }

                        // 012 설정 > 달리기 알림(FR-021).
                        item == SettingsItem.NOTIFICATION && notificationSettings != null -> {
                            notificationSettings(onBack)
                        }

                        // 013 워치·Health Connect 연결(US1).
                        item == SettingsItem.WATCH && watchSettings != null -> {
                            watchSettings(onBack)
                        }

                        // 019 FR-012: 앱 안 처리방침 화면. 권한 저장소 없이도 그린다.
                        item == SettingsItem.PRIVACY_POLICY -> {
                            PrivacyPolicyScreen(onBack = onBack)
                        }

                        permissionStateProvider == null -> {
                            DestinationPlaceholder(title = stringResource(item.title), onBack = { navController.popBackOrStageHome() })
                        }

                        // 권한 상태 안의 "기록이 끊겨요"도 설정 목록의 같은 항목 route로 보낸다.
                        item == SettingsItem.PERMISSION -> {
                            PermissionSettingsRoute(
                                provider = permissionStateProvider,
                                onOpenBatteryGuide = { navController.navigate(LearnRunRoutes.settingsItem(SettingsItem.BATTERY)) },
                                onBack = onBack,
                            )
                        }

                        // 002 설정 "운동 목표"·"주간 빈도". 두 행은 각자 자기 항목만 보이는 화면을 연다.
                        item == SettingsItem.GOAL || item == SettingsItem.WEEKLY_FREQUENCY -> {
                            GoalSettingsRoute(
                                viewModel = hiltViewModel(),
                                onBack = onBack,
                                onReassess = { navController.navigate(AssessmentRoutes.REASSESS) },
                                section =
                                    if (item == SettingsItem.GOAL) GoalSettingsSection.GOAL else GoalSettingsSection.WEEKLY_FREQUENCY,
                                onJourneyReplaced = { navController.goStageHome() },
                            )
                        }

                        // 설정에서 다시 연 배터리 안내는 끝나면 이전 화면으로 돌아간다(FR-011).
                        item == SettingsItem.BATTERY -> {
                            BatteryGuideRoute(provider = permissionStateProvider, onFinished = onBack, onBack = onBack, fromSettings = true)
                        }

                        else -> {
                            DestinationPlaceholder(title = stringResource(item.title), onBack = { navController.popBackOrStageHome() })
                        }
                    }
                }
            }
        }
        // Scaffold 본문은 왼쪽 위에 놓이므로 가로로만 가운데에 맞춘다.
        if (hideBottomBar) {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .wrapContentWidth(Alignment.CenterHorizontally)
                        .statusBarsPadding()
                        .testTag(NavigationTestTags.TOP_SNACKBAR),
            )
        }
        if (coverStartup) StartupLoading(navHostArea)
    }
    if (graphUnavailable) {
        com.learnrun.core.designsystem.component.LearnRunAlertDialog(
            title = "지표 그래프",
            message = "지표 그래프 화면은 아직 준비 중이에요",
            confirmText = "확인",
            onConfirm = { graphUnavailable = false },
        )
    }
    // 알림 진입 신호는 진행 중 달리기가 있을 때만 쓴다. 끝난 달리기의 알림이나 Activity 재생성으로 빈 달리기 화면에 가지 않게 한다.
    // 달리기가 없어졌는데 달리기 화면에 남아 있으면 빠져나온다(결과 이동은 runScreen이 먼저 한다).
    LaunchedEffect(runRequested, openRunSignal) {
        val route = navController.currentDestination?.route ?: return@LaunchedEffect
        when {
            runRequested && route != LearnRunRoutes.RUN && route != LearnRunRoutes.SIGNUP -> {
                navController.navigate(LearnRunRoutes.RUN) { launchSingleTop = true }
            }

            !runRequested && route == LearnRunRoutes.RUN -> {
                if (!navController.popBackStack()) {
                    navController.navigate(LearnRunRoutes.STAGE) { popUpTo(navController.graph.id) { inclusive = true } }
                }
            }
        }
    }
    // 진행 중 달리기가 있으면 달리기 화면이 먼저다. 로그인 전이나 첫 신호(0)에는 움직이지 않는다.
    LaunchedEffect(openPreRunSignal) {
        val route = navController.currentDestination?.route ?: return@LaunchedEffect
        if (openPreRunSignal > 0 && signedIn && !runRequested && route != LearnRunRoutes.SIGNUP) {
            navController.navigate(LearnRunRoutes.stageRunStart()) { launchSingleTop = true }
        }
    }
    // 상세 화면이 들어올 때 읽음을 남기고, Room에 아직 없으면 단건 조회를 한다(WeeklyReportDetailViewModel).
    // 앱이 꺼진 상태에서 알림을 누르면 그래프가 준비되기 전에 신호가 오므로 현재 route가 생긴 뒤 처리한다. 처리한 신호는
    // 보낸 쪽(MainActivity)에서 비우게 해, 처리 여부를 화면 상태에 남기지 않는다(재생성 뒤 새 신호를 놓치지 않게).
    LaunchedEffect(openWeeklyReportSignal, currentRoute) {
        val signal = openWeeklyReportSignal ?: return@LaunchedEffect
        val route = currentRoute ?: return@LaunchedEffect
        // 달리는 중이거나 로그인 전이면 이동하지 않고 버린다.
        if (signedIn && !runRequested && route != LearnRunRoutes.SIGNUP && weeklyReports != null) {
            navController.navigate(RecordsDestinations.weekly(signal.weekStart)) { launchSingleTop = true }
        }
        onWeeklyReportSignalHandled()
    }
    LaunchedEffect(signedIn) {
        // 처음부터 세션이 없으면 시작 화면이 이미 가입 화면이다. 그래프가 아직 없을 때(route null)도 건드리지 않는다.
        val route = navController.currentDestination?.route
        if (!signedIn && route != null) {
            // popUpTo는 현재 스택만 비운다. 다른 탭에 저장된 결과·상세 스택도 계정과 함께 버린다.
            navController.clearSavedAccountStacks()
        }
        if (!signedIn && route != null && route != LearnRunRoutes.SIGNUP) {
            navController.navigate(LearnRunRoutes.SIGNUP) {
                popUpTo(navController.graph.id) { inclusive = true }
            }
        }
    }
}

@Composable
private fun LearnRunBottomBar(
    tabs: List<TopLevelDestination>,
    navController: NavHostController,
    tabSwitch: TabSwitch,
    onMeasured: (Dp) -> Unit,
    onReselectRoot: () -> Unit = {},
    onTabEntered: (TopLevelDestination) -> Unit = {},
    shownDestination: NavDestination? = null,
) {
    val density = LocalDensity.current
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = shownDestination ?: backStackEntry?.destination
    val selectedIndex = tabs.selectedTabIndex(currentDestination)
    val tapGate = remember(navController) { TabTapGate() }
    val items =
        tabs.map { tab ->
            LearnRunNavItem(
                label = stringResource(tab.label),
                icon = tab.navIcon(),
                testTag = NavigationTestTags.tab(tab),
                labelTestTag = NavigationTestTags.BOTTOM_TAB,
            )
        }
    // 홈에서 단계 시트·잠긴 단계 안내·전체 여정이 떠 있으면 메뉴를 숨겨 그 화면이 아래까지 덮게 한다.
    // 메뉴는 홈 위 레이어라 내려가는 동안 올라오는 시트 위에 겹쳐 보이므로, 숨길 때는 움직임 없이 바로 뺀다.
    // 앨범 하루 시트도 같은 방식으로 메뉴를 숨긴다(S15P31E104-665).
    val covered =
        (StageHomeChrome.coversBottomBar && currentDestination?.route == LearnRunRoutes.STAGE) ||
            (AlbumChrome.coversBottomBar && currentDestination?.route == RecordsDestinations.ALBUM)
    val motion = LearnRunTheme.motion
    // 메뉴가 없던 전체 화면(측정 수준 안내 등)에서 넘어오면 메뉴가 새로 생긴다. 이때도 아래에서 들어오게 하고,
    // 다 들어오기 전에는 탭을 받지 않는다. 앞 화면의 넓은 하단 버튼을 연달아 누른 손가락이 바로 아래 '기록' 탭을
    // 눌러 엉뚱한 탭으로 가지 않게 한다(S15P31E104-583).
    val visibility = remember { MutableTransitionState(false) }
    SideEffect { visibility.targetState = !covered }
    AnimatedVisibility(
        visibleState = visibility,
        enter = slideInVertically(motion.enter.tween()) { it } + fadeIn(motion.enter.tween()),
        exit = ExitTransition.None,
    ) {
        LearnRunNavIsland(
            items = items,
            selectedIndex = selectedIndex,
            onSelect = { index ->
                // 메뉴가 다 들어오기 전 탭은 받지 않는다(S15P31E104-583).
                // 앞 탭 전환이 끝나기 전 탭도 받지 않는다. 두 손가락으로 두 탭을 같이 누르면 두 navigate가 한 프레임 안에 불려
                // 두 탭 화면이 겹쳐 보이거나 전환 중에 멈췄다(S15P31E104-644). 아일랜드는 NavHost 밖이라 617 터치 막기가 닿지 않는다.
                if (visibility.isIdle && visibility.currentState && tapGate.accept(navController.isNavigationSettled())) {
                    val tab = tabs[index]
                    // 고른 탭은 그린 시점 값이 아니라 지금 back stack으로 다시 구한다. 같은 프레임 안 두 번째 탭이
                    // 이미 바뀐 화면을 모른 채 '다시 누름'으로 처리되면 탭 전환이 아닌 crossfade로 되돌아갔다.
                    val selected = tabs.selectedTabIndex(navController.currentDestination)
                    // 이미 탭 첫 화면에서 같은 탭을 다시 누르면 맨 위로 올린다. 하위 화면이면 지금처럼 첫 화면으로 돌아간다.
                    if (isRootReselect(index, selected, navController.currentDestination?.route, tab.rootRoute)) onReselectRoot()
                    // 다른 탭으로 옮기면 그 탭 화면의 등장 애니메이션을 다시 재생한다. 같은 탭 다시 누름은 그대로 둔다.
                    if (index != selected) onTabEntered(tab)
                    navController.selectTab(tab, reselected = index == selected, tabSwitch = tabSwitch)
                    tapGate.onNavigated()
                }
            },
            modifier =
                Modifier
                    .onSizeChanged { onMeasured(with(density) { it.height.toDp() }) }
                    .testTag(NavigationTestTags.NAV_ISLAND)
                    .navigationBarsPadding()
                    .padding(horizontal = LearnRunTheme.spacing.xl)
                    .padding(top = LearnRunTheme.spacing.sm, bottom = LearnRunTheme.spacing.xxl),
        )
    }
}

/** 탭별로 하단 탭으로 새로 연 횟수. [LocalTabEntranceKey]로 탭 화면에 넘겨 등장 애니메이션을 다시 재생한다. */
@Stable
internal class TabEntrances(
    initial: IntArray = IntArray(TopLevelDestination.entries.size),
) {
    private val counts = initial.map { mutableIntStateOf(it) }

    operator fun get(tab: TopLevelDestination): Int = counts[tab.ordinal].intValue

    fun enter(tab: TopLevelDestination) {
        counts[tab.ordinal].intValue += 1
    }

    companion object {
        val Saver: Saver<TabEntrances, IntArray> =
            Saver(save = { tabs -> IntArray(tabs.counts.size) { tabs.counts[it].intValue } }, restore = { TabEntrances(it) })
    }
}

// 시작 덮개가 덮고 있는 동안 홈에 주는 등장 key. 덮개가 걷히면 실제 key로 바뀌어 다시 재생한다.
private const val STARTUP_COVERED_ENTRANCE = -1

// 설정 하위 화면(settings/xxx)에 있어도 설정 탭을 선택 상태로 둔다.
private fun List<TopLevelDestination>.selectedTabIndex(currentDestination: NavDestination?): Int =
    indexOfFirst { tab ->
        currentDestination?.hierarchy?.any { destination ->
            val route = destination.route ?: return@any false
            route == tab.route || route.startsWith("${tab.route}/")
        } == true
    }

// 하단 탭을 눌러 가려는 탭 첫 화면. 다른 화면으로 바뀌면(뒤로 가기·다른 이동) 바로 지워서 그 전환은 기본 crossfade를 쓴다.
// NavHost는 다음 composition에서 전환을 고르므로 그때까지 값이 남아 있어야 한다. 그래서 효과가 아니라 목적지 변경으로 지운다.
private class TabSwitch {
    private var targetRoute: String? = null

    fun start(route: String) {
        targetRoute = route
    }

    fun onDestinationChanged(route: String?) {
        if (route != targetRoute) targetRoute = null
    }

    fun isInstant(scope: AnimatedContentTransitionScope<NavBackStackEntry>): Boolean =
        targetRoute != null &&
            scope.targetState.destination.route == targetRoute &&
            scope.initialState.destination.route in LearnRunRoutes.UNDER_NAV_ISLAND
}

// 탭 첫 화면. 기록 탭은 nested graph라 graph route가 아니라 시작 화면 route다.

/** 지금 탭의 첫 화면에서 같은 탭을 다시 눌렀을 때만 참이다. 하위 화면에서 누르면 첫 화면으로 돌아가므로 맨 위로 신호를 보내지 않는다. */
internal fun isRootReselect(
    index: Int,
    selectedIndex: Int,
    currentRoute: String?,
    rootRoute: String,
): Boolean = index == selectedIndex && currentRoute == rootRoute

private val TopLevelDestination.rootRoute: String
    get() = if (this == TopLevelDestination.RECORDS) RecordsDestinations.LIST else route

// 다른 탭으로 가면 navigateToTab 규칙대로 그 탭 첫 화면을 새로 연다.
// 이미 고른 탭을 다시 누르면 그 탭 첫 화면으로 돌아가고, 첫 화면이면 아무것도 하지 않는다.
private fun NavHostController.selectTab(
    tab: TopLevelDestination,
    reselected: Boolean,
    tabSwitch: TabSwitch,
) {
    if (!reselected) {
        tabSwitch.start(tab.rootRoute)
        navigateToTab(tab)
        return
    }
    if (currentDestination?.route == tab.rootRoute || popBackStack(tab.rootRoute, inclusive = false)) return
    // 첫 화면이 back stack에 없으면(링크로 하위 화면만 연 경우) 첫 화면을 새로 연다.
    navigate(tab.rootRoute) {
        popUpTo(homeRootId())
        launchSingleTop = true
    }
}

/** 로그아웃 때 탭별로 보관한 결과·상세 화면과 ViewModel을 함께 버린다. */
internal fun NavController.clearSavedAccountStacks() {
    fun clear(graph: androidx.navigation.NavGraph) {
        for (destination in graph) {
            if (destination is androidx.navigation.NavGraph) clear(destination)
            clearBackStack(destination.id)
        }
    }
    clear(graph)
}

/**
 * 탭·홈 이동이 popUpTo로 비울 기준 화면. 홈(STAGE)이 back stack에 있으면 홈이고, 없으면 그래프 자체다.
 * 그래프 시작 화면은 처음 그릴 때 로그인 여부로 정해진다. 앱을 켠 뒤 가입하면 시작 화면(가입)이 back stack에서 빠져
 * popUpTo(시작 화면)가 무시되고, 탭을 오갈 때마다 화면이 쌓였다(S15P31E104-584).
 * `currentBackStack`은 라이브러리 밖에서 쓸 수 없는 API(RestrictedApi)라, 공개 API인 [NavController.getBackStackEntry]로 찾는다.
 */
internal fun NavController.homeRootId(): Int =
    try {
        getBackStackEntry(LearnRunRoutes.STAGE).destination.id
    } catch (_: IllegalArgumentException) {
        graph.id
    }

/**
 * 하단 탭 이동. 어느 탭이든 그 탭 첫 화면을 맨 위부터 새로 연다(S15P31E104-619).
 * 전에는 탭별 화면과 스크롤을 저장했다가 되살려, 기록 탭 아래까지 내렸다 다른 탭에 다녀오면 아래에서 시작했다.
 * 저장하지 않으니 버린 스택이 쌓이지 않는다. 기록 탭 ViewModel은 recordsOwner에 있어 데이터는 남는다.
 */
internal fun NavController.navigateToTab(tab: TopLevelDestination) {
    navigate(tab.route) {
        popUpTo(homeRootId())
        launchSingleTop = true
    }
}

// 하단 메뉴 아일랜드는 lucide 아이콘만 쓴다.
@DrawableRes
private fun TopLevelDestination.navIcon(): Int =
    when (this) {
        TopLevelDestination.STAGE -> DesignR.drawable.ic_lucide_house
        TopLevelDestination.RECORDS -> DesignR.drawable.ic_lucide_chart_column
        TopLevelDestination.SETTINGS -> DesignR.drawable.ic_lucide_settings
    }

/**
 * 앱을 켤 때 기록 탭 카드와 온보딩 판정을 기다리는 동안 NavHost와 하단 탭을 앱 바탕색으로 덮고 터치를 막는다.
 * 감싸는 레이아웃을 바꾸지 않고 그리기·입력만 가로채 NavHost 구성은 그대로 둔다. 가운데 읽는 중 표시는 [StartupLoading]이 그린다.
 */
private fun Modifier.startupCover(
    show: Boolean,
    color: androidx.compose.ui.graphics.Color,
): Modifier =
    if (!show) {
        this
    } else {
        drawWithContent { drawRect(color) }
            .pointerInput(
                Unit,
            ) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } } }
    }

/** 시작 덮개 위 가운데 읽는 중 표시. 홈 계획을 읽을 때(`StageHomeLoadStatus`)와 같은 모양이다. */
@Composable
private fun StartupLoading(modifier: Modifier = Modifier) {
    val description = stringResource(com.learnrun.feature.stage.R.string.stage_loading)
    Box(modifier.fillMaxSize().testTag(NavigationTestTags.STARTUP_LOADING), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            modifier = Modifier.semantics { contentDescription = description },
            color = LearnRunTheme.colors.primaryText,
        )
    }
}

/** NavHost 범위에서 만든 기록 탭 화면 모델. 탭을 떠나도 계정이 바뀌기 전까지 구독을 이어 간다. */
private class RecordsTabModels(
    val account: Id,
    val list: RecordsListViewModel,
    val summary: SummaryViewModel,
)

// 기록 탭 카드를 기다리는 시작 로딩 화면의 최대 시간.
private const val STARTUP_LOADING_MAX_MILLIS = 3_000L

@Composable
private fun StagePlanLoading() {
    WhiteGlassTheme {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val description = stringResource(com.learnrun.feature.stage.R.string.stage_loading)
            CircularProgressIndicator(Modifier.testTag("stage_loading").semantics { contentDescription = description })
        }
    }
}

@Composable
private fun AssessmentLockedSlot(
    assessment: AssessmentRepository?,
    onStart: () -> Unit,
    onPending: (PendingAssessment) -> Unit,
) {
    val pendingFlow = remember(assessment) { assessment?.observePending() ?: flowOf(null) }
    val pending by pendingFlow.collectAsState(initial = null)
    LockedStageHome(onStart, pending?.let { next -> { onPending(next) } })
}

/** 선택할 측정 결과가 실제로 저장된 경우에만 003의 결과 경로를 연다. 누락된 ID는 추측하지 않는다. */
@Composable
private fun PendingSelectionRedirect(
    assessment: AssessmentRepository?,
    onPending: (PendingAssessment) -> Unit,
    onBack: () -> Unit,
) {
    val lookup by produceState<Pair<Boolean, PendingAssessment?>>(false to null, assessment) {
        if (assessment == null) {
            value = true to null
        } else {
            assessment.observePending().collect { value = true to it }
        }
    }
    LaunchedEffect(lookup) { lookup.second?.let(onPending) }
    if (!lookup.first || lookup.second != null) {
        StagePlanLoading()
    } else {
        Column(Modifier.padding(LearnRunSpacing.screenHorizontal)) {
            Text("선택할 측정 결과를 불러오지 못했어요. 홈으로 돌아가 다시 시도해 주세요")
            LearnRunTextButton("뒤로", onBack)
        }
    }
}

// 005 시작 화면. slot에는 004·003 화면 조각을 넣고, 각 조각이 보이는 조건은 005 상태가 정한다.
// ViewModel은 back stack 항목마다 하나이며, 재진입 시에는 초안 저장소의 보존·만료 규칙을 다시 적용한다.
@Composable
private fun PreRunStart(
    entry: PreRunEntry,
    reader: TodayRunPlanReader,
    profiles: ProfileRepository?,
    stages: StageRepository?,
    accountId: Id?,
    drafts: PreRunDraftRepository?,
    weather: WeatherRepository?,
    clock: Clock,
    ids: IdGenerator,
    controller: RunSessionController?,
    gps: Flow<GpsStatus>,
    gpsMonitor: PreRunGpsMonitor?,
    permissions: PermissionStateProvider?,
    watchStatus: WatchStatusProvider?,
    onWatchSettings: () -> Unit,
    onOpenRun: () -> Unit,
    onBack: () -> Unit,
    onSetNextGoal: () -> Unit,
    modifier: Modifier = Modifier,
    onRequestWatchPermission: (suspend () -> Boolean)? = null,
) {
    val requestScope = rememberCoroutineScope()
    val profileFlow = remember(profiles) { profiles?.observe() ?: flowOf(null) }
    val stageFlow = remember(stages) { stages?.observe() ?: flowOf(null) }
    // production은 013의 실제 연결 상태를 주입한다. 테스트 등 port가 없는 진입만 미페어링으로 본다.
    val watchFlow = remember(watchStatus) { watchStatus?.observe() ?: flowOf(WatchStatus.NOT_PAIRED) }
    val viewModel =
        viewModel(key = "prerun-$accountId") {
            PreRunViewModel(
                entry,
                ObservePreRunState(
                    reader,
                    profiles = profileFlow,
                    stages = stageFlow,
                    watchStatuses = watchFlow,
                ),
                if (accountId != null && drafts != null) PreRunDraftSession(accountId, entry, drafts, clock, ids) else null,
                startRun = if (controller != null && drafts != null) StartRun(controller, drafts, profiles) else null,
                profiles = profileFlow,
                gps = gps,
                // 저장소가 없으면(테스트·미로그인) 날씨 없이 시작할 수 있게 실패로 둔다.
                weather = weather?.forecasts() ?: flowOf(WindForecast.Unavailable),
                gpsMonitor = gpsMonitor,
                onGpsQuality = { Log.d("PreRun", "출발 준비 GPS 정확도=${it.accuracyMeters}m") },
                onMetric = { Log.i("PreRunMetric", it.toString()) },
                onOpenRun = { event ->
                    if (event.cleanupError != null) {
                        Log.w("PreRun", "달리기는 시작됐지만 준비 초안 정리에 실패했습니다: ${event.cleanupError}")
                    }
                    if (event.profileSaveError != null) Log.w("PreRun", "달리기는 시작됐지만 방식 기본값 저장에 실패했습니다: ${event.profileSaveError}")
                    onOpenRun()
                },
            )
        }
    val leave = { viewModel.leave(onBack) }
    val permissionScope = rememberCoroutineScope()
    val permissionLauncher =
        rememberPermissionActionLauncher { action, canAskAgain ->
            permissionScope.launch {
                permissions?.onActionResult(action, canAskAgain)
                viewModel.restartGps()
            }
        }
    val locationSettingsLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            permissionScope.launch {
                permissions?.refresh()
                viewModel.restartGps()
            }
        }
    BackHandler(onBack = leave)
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(viewModel, lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> viewModel.resume()
                    Lifecycle.Event.ON_STOP -> viewModel.stop()
                    else -> Unit
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    PreRunDestination(
        viewModel = viewModel,
        slots =
            PreRunSlots(
                selectionPanel = { plan, selection, onSelectionChange ->
                    RunSelectionPanel(
                        plan = plan,
                        selection = selection,
                        onSelectionChange = onSelectionChange,
                        onSetNextGoal = onSetNextGoal,
                    )
                },
                assessmentGuide = { FirstAssessmentGuideCard(plan = it) },
                // 017 US5: 출발 전 지도에 지금 위치를 카카오맵(못 쓰면 지도 배경 없는 화면)으로 보인다.
                map = { dot, tag, description, location, mapModifier -> PreRunLocationMap(dot, tag, description, location, mapModifier) },
            ),
        onBack = leave,
        onPermission = { kind ->
            if (kind == PermissionCardKind.LOCATION_OFF) {
                locationSettingsLauncher.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            } else {
                permissionScope.launch {
                    // 준비 화면은 위치 권한만 복구한다. 백그라운드·동작·알림 권한 흐름을 새로 시작하지 않는다.
                    val next = permissions?.requestNext()
                    if (next == PermissionAction.RequestForegroundLocation || next == PermissionAction.OpenAppSettings) {
                        val action = if (next == PermissionAction.OpenAppSettings) permissions?.openSettings() ?: next else next
                        permissionLauncher.launch(action)
                    } else {
                        viewModel.restartGps()
                    }
                }
            }
        },
        onWatchSettings = onWatchSettings,
        // 워치 앱을 열지 못하면(워치가 막 끊겼거나 node를 못 찾음) 아무 반응 없이 두지 않고 설정 워치 항목으로 보낸다.
        onRequestWatchPermission = {
            val request = onRequestWatchPermission
            if (request == null) {
                onWatchSettings()
            } else {
                requestScope.launch { if (!request()) onWatchSettings() }
            }
        },
        modifier = modifier,
    )
}

// 잠금 문구와 측정 시작·선택 이어가기 버튼은 003 StageLockedContent가 제공한다(FR-016).
// 제목·문구·버튼을 한 묶음으로 하단 메뉴 위 영역의 세로 가운데에 둔다. 제목만 위에 떨어져 가운데가 비던 배치를 고쳤다(2026-11-16).
@Composable
private fun LockedStageHome(
    onStart: () -> Unit,
    onContinueSelection: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .padding(bottom = LocalNavIslandInset.current)
                .padding(LearnRunSpacing.screenHorizontal)
                .testTag(NavigationTestTags.STAGE_LOCKED),
        verticalArrangement = Arrangement.spacedBy(LearnRunSpacing.element, alignment = Alignment.CenterVertically),
    ) {
        // 기록 탭 카드처럼 제목과 안내가 차례로 올라온다(S15P31E104-644). 하위 화면에서 돌아오면 끝난 모습이다.
        val entrance = rememberStaggeredEntrance()
        Text(
            text = stringResource(R.string.stage_locked_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.staggeredEnter(entrance, 0),
        )
        StageLockedContent(
            onStart = onStart,
            onContinueSelection = onContinueSelection,
            modifier = Modifier.staggeredEnter(entrance, 1),
        )
    }
}

// 담당 feature가 화면을 만들기 전까지 쓰는 자리 표시 화면. [onBack]을 주면 위에 뒤로 키를 두고 시스템 뒤로가기도 같은 곳으로 보낸다
// (019 FR-010, 막다른 화면 금지). 하단 탭 첫 화면 자리 표시(기록·친구 홈)만 [onBack] 없이 쓴다.
@Composable
private fun DestinationPlaceholder(
    title: String,
    modifier: Modifier = Modifier,
    tag: String = NavigationTestTags.PLACEHOLDER,
    onBack: (() -> Unit)? = null,
) {
    if (onBack != null) BackHandler(onBack = onBack)
    Column(
        modifier = modifier.fillMaxSize().statusBarsPadding().testTag(tag),
        verticalArrangement = Arrangement.spacedBy(LearnRunSpacing.element),
    ) {
        if (onBack != null) {
            LearnRunTopBar(
                title = title,
                onBack = onBack,
                backButtonModifier = Modifier.testTag(NavigationTestTags.PLACEHOLDER_BACK),
            )
        }
        Column(
            modifier = Modifier.padding(LearnRunSpacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(LearnRunSpacing.element),
        ) {
            if (onBack == null) Text(text = title, style = MaterialTheme.typography.headlineMedium)
            Text(
                text = stringResource(R.string.destination_placeholder_message),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 하단 탭 없는 화면의 공용 뒤로(019 FR-010). 첫 실행 흐름(가입 → 온보딩 → 권한 → 배터리 안내 → 측정 모드)이나 알림으로 연 화면은
 * 앞 화면을 모두 지우고 오므로 뒤에 화면이 없을 수 있다. 그때 popBackStack()만 부르면 백스택이 비어 버리므로 스테이지 홈으로 보낸다.
 * 화면 안 뒤로 키와 `BackHandler`가 같이 이 함수를 불러 두 길이 같은 곳으로 가게 한다.
 */
internal fun NavController.popBackOrStageHome() {
    if (previousBackStackEntry != null) {
        popBackStack()
    } else {
        goStageHome()
    }
}

/**
 * 측정 준비 화면으로 간다(003 다시 재기·재측정 진입). 재측정 진입 화면과 측정 결과 화면은 뒤로 가기에 남기지 않는다.
 * 이미 측정 준비 화면이면 다시 가지 않는다. 결과 화면의 다시 재기를 빠르게 여러 번 누르면 첫 이동 뒤에도 결과 화면이 잠깐 남아
 * 같은 준비 화면이 누른 만큼 쌓였다(019 QA, S20 울트라에서 10번 → 10개).
 */
internal fun NavController.navigateToMeasurementStart(type: MeasurementType) {
    val current = currentDestination?.route
    if (current == LearnRunRoutes.FIRST_ASSESSMENT_START || current == LearnRunRoutes.REASSESSMENT_START) return
    navigate(LearnRunRoutes.assessmentStart(type)) {
        popUpTo(if (current == AssessmentRoutes.RESULT) AssessmentRoutes.RESULT else AssessmentRoutes.REASSESS) { inclusive = true }
        launchSingleTop = true
    }
}

// 005 워치 전달 뒤 "홈으로". 알림이나 첫 실행 흐름으로 열렸어도 뒤에 쌓인 화면을 모두 지우고 스테이지 홈만 남긴다.
internal fun NavController.goStageHome() {
    navigate(LearnRunRoutes.STAGE) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}

/** 018 주간 리포트 알림 진입 신호. 같은 주 알림을 연달아 눌러도 다른 값이 되도록 [serial]을 올린다. */
data class OpenWeeklyReportSignal(
    val weekStart: LocalDate,
    val serial: Int,
)

/** 하단 탭이 보이던 마지막 화면. 탭을 숨기는 화면으로 넘어간 뒤에도 어느 화면에서 왔는지 안다(S15P31E104-683). */
private class LastBarRoute {
    var route: String? = null
    var destination: NavDestination? = null
}
