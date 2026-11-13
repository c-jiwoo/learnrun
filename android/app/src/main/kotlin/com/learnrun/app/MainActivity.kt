package com.learnrun.app

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.learnrun.app.foundation.AccountDestination
import com.learnrun.app.foundation.FoundationDependencies
import com.learnrun.app.foundation.SessionGateViewModel
import com.learnrun.app.foundation.SignupDestination
import com.learnrun.app.map.RecordedRouteMap
import com.learnrun.app.navigation.FriendsScreens
import com.learnrun.app.navigation.LearnRunNavHost
import com.learnrun.app.navigation.LearnRunOnboardingGraph
import com.learnrun.app.navigation.OpenWeeklyReportSignal
import com.learnrun.app.records.RecordFatigueCard
import com.learnrun.app.settings.SettingsSummaryViewModel
import com.learnrun.app.watch.WatchResultCoordinator
import com.learnrun.app.watch.WatchSettingsDependencies
import com.learnrun.app.watch.WatchSettingsDestination
import com.learnrun.core.data.engagement.reminder.ReminderNotifications
import com.learnrun.core.data.friends.FriendLinks
import com.learnrun.core.data.friends.FriendNotificationPublisher
import com.learnrun.core.data.weeklyreport.WeeklyReportNotificationPublisher
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.AssessmentRepository
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.friends.PendingFriendCodeStore
import com.learnrun.core.domain.onboarding.OnboardingRepository
import com.learnrun.core.domain.port.ConsentRepository
import com.learnrun.core.domain.port.PermissionStateProvider
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.StageRepository
import com.learnrun.core.domain.prerun.PreRunDraftRepository
import com.learnrun.core.domain.prerun.PreRunGpsMonitor
import com.learnrun.core.domain.prerun.WeatherRepository
import com.learnrun.core.domain.records.DistanceMilestoneRepository
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.ResultSeenRepository
import com.learnrun.core.domain.records.WeightPaceNoticeRepository
import com.learnrun.core.domain.records.WeightRecordRepository
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.WeeklyRunGuideRepository
import com.learnrun.core.domain.watch.WatchPrepSender
import com.learnrun.core.domain.watch.WatchStatusProvider
import com.learnrun.core.domain.weeklyreport.WeeklyReportRepository
import com.learnrun.feature.assessment.hud.AssessmentHud
import com.learnrun.feature.engagement.EngagementSummaryHeaderRoute
import com.learnrun.feature.engagement.EngagementSummaryViewModel
import com.learnrun.feature.engagement.HomeEngagementBarRoute
import com.learnrun.feature.engagement.PlacementSummaryCardRoute
import com.learnrun.feature.engagement.WeeklyGoalCardRoute
import com.learnrun.feature.engagement.settings.NotificationSettingsRoute
import com.learnrun.feature.feedback.AiFeedbackConsentNotice
import com.learnrun.feature.foundation.consent.ConsentSettingsRoute
import com.learnrun.feature.foundation.consent.ReconsentGate
import com.learnrun.feature.friends.add.AddFriendRoute
import com.learnrun.feature.friends.blocks.BlockedPeersRoute
import com.learnrun.feature.friends.home.FriendsHomeRoute
import com.learnrun.feature.friends.settings.FriendSettingsRoute
import com.learnrun.feature.report.ResultRoute
import com.learnrun.feature.report.ResultScreenSlots
import com.learnrun.feature.report.UpdatePerceivedExertionUseCase
import com.learnrun.feature.report.card.RecordCardHost
import com.learnrun.feature.report.charts.MetricDetailRoute
import com.learnrun.feature.stage.home.HomeProgress
import com.learnrun.feature.stage.usecase.MarkLowerStageSuggested
import com.learnrun.feature.stage.usecase.PreviewNextJourney
import com.learnrun.feature.stage.usecase.StartNextJourney
import com.learnrun.feature.tracking.engine.ActiveRunSessionHolder
import com.learnrun.feature.tracking.engine.RunSessionControllerImpl
import com.learnrun.feature.tracking.service.RunNotification
import com.learnrun.feature.tracking.settings.VoiceGuidanceSettings
import com.learnrun.feature.tracking.ui.RunRoute
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Optional
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var foundation: FoundationDependencies

    @Inject
    lateinit var permissionStateProvider: PermissionStateProvider

    @Inject
    lateinit var consents: ConsentRepository

    @Inject
    lateinit var assessment: AssessmentRepository

    // 017 측정 무효 결과 지도가 끝난 run의 저장 경로를 읽는다.
    @Inject
    lateinit var runs: RunRepository

    @Inject
    lateinit var stages: StageRepository

    @Inject
    lateinit var todayRunPlanReader: TodayRunPlanReader

    @Inject
    lateinit var preRunDrafts: PreRunDraftRepository

    @Inject
    lateinit var preRunWeather: WeatherRepository

    @Inject
    lateinit var preRunGpsMonitor: PreRunGpsMonitor

    @Inject
    lateinit var watchStatus: WatchStatusProvider

    @Inject
    lateinit var watchPrepSender: WatchPrepSender

    @Inject
    lateinit var clock: Clock

    @Inject
    lateinit var ids: IdGenerator

    @Inject
    lateinit var markLowerStageSuggested: MarkLowerStageSuggested

    @Inject
    lateinit var previewNextJourney: PreviewNextJourney

    @Inject
    lateinit var startNextJourney: StartNextJourney

    @Inject
    lateinit var runController: RunSessionControllerImpl

    @Inject
    lateinit var runReader: ActiveRunSessionHolder

    @Inject
    lateinit var voiceGuidance: VoiceGuidanceSettings

    @Inject
    lateinit var records: Optional<RecordsReadRepository>

    @Inject
    lateinit var distanceMilestones: DistanceMilestoneRepository

    @Inject
    lateinit var weightRecords: WeightRecordRepository

    @Inject
    lateinit var weightNotices: WeightPaceNoticeRepository

    @Inject
    lateinit var weeklyReports: WeeklyReportRepository

    @Inject
    lateinit var albumCards: com.learnrun.core.domain.report.card.RecordCardRepository

    @Inject
    lateinit var resultSeen: Optional<ResultSeenRepository>

    @Inject
    lateinit var recordsWeekly: WeeklyRunGuideRepository

    @Inject
    lateinit var updateRecordRpe: UpdatePerceivedExertionUseCase

    @Inject
    lateinit var watchSettings: WatchSettingsDependencies

    @Inject
    lateinit var watchResults: WatchResultCoordinator

    @Inject
    lateinit var onboarding: OnboardingRepository

    @Inject
    lateinit var pendingFriendCodes: PendingFriendCodeStore

    // MVP2 기능 플래그. 친구 링크도 이 값이 꺼져 있으면 무시한다(014 T040).
    private val featureFlags = AppFeatureFlags.forBuild()

    // 진행 중 알림을 눌러 열 때마다 1씩 오른다(006 RunNotification).
    private val openRunSignal = MutableStateFlow(0)

    // 012 하루 한 번 알림을 눌러 열 때마다 1씩 오른다(ReminderNotifications). 005 달리기 시작 화면으로 간다(FR-018).
    private val openPreRunSignal = MutableStateFlow(0)

    // 014 친구 알림을 눌러 열 때마다 1씩 오른다(FriendNotificationPublisher). 친구 탭으로 간다.
    private val openFriendsSignal = MutableStateFlow(0)

    // 018 주간 리포트 알림을 눌러 열 때마다 바뀐다(WeeklyReportNotificationPublisher). 그 주 리포트 상세로 간다.
    private val openWeeklyReportSignal = MutableStateFlow<OpenWeeklyReportSignal?>(null)
    private var weeklyReportTaps = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 디오라마 바탕은 다크 모드에서도 밝아서 내비게이션 버튼은 항상 어둡게 그린다.
        enableEdgeToEdge(navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT))
        // 3버튼 내비게이션에 시스템이 덮는 회색 막을 끈다. 탭 화면 바탕이 하단 메뉴 아일랜드 아래 내비게이션 바까지 그대로 이어진다.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        // 재생성(회전·다크모드 전환·프로세스 복원) 때는 같은 intent가 다시 오므로 처음 만들 때만 읽는다.
        if (savedInstanceState == null) {
            onOpenRunIntent(intent)
            onFriendLinkIntent(intent)
        }
        setContent {
            LearnRunTheme {
                val gate: SessionGateViewModel = hiltViewModel()
                val signedIn by gate.signedIn.collectAsStateWithLifecycle()
                val userId by gate.userId.collectAsStateWithLifecycle()
                val currentAccountId by rememberUpdatedState(userId)
                // 진행 중 달리기나 이어 달리기 질문이 있으면 달리기 화면으로 간다(006 FR-005). 계정 DB가 열린 뒤에 확인한다.
                val runSnapshot by runReader.snapshot.collectAsStateWithLifecycle()
                // 화면 밖에서 끝나 아직 결과로 보내지 않은 run도 달리기 화면으로 데려가 결과로 넘긴다(FR-004).
                val finishedRun by runReader.finishedRun.collectAsStateWithLifecycle()
                val recovery by runController.observeRecovery().collectAsStateWithLifecycle(initialValue = null)
                val closingRecovery by runController.closingRecovery.collectAsStateWithLifecycle()
                val openRun by openRunSignal.collectAsStateWithLifecycle()
                val openPreRun by openPreRunSignal.collectAsStateWithLifecycle()
                LaunchedEffect(userId) { if (userId != null) runController.checkRecovery() }
                val runRequested = runSnapshot != null || recovery != null || closingRecovery != null || finishedRun != null
                // 열린 계정의 온보딩 완료 여부. 계정이 바뀌면 같은 Flow가 새 계정 값을 낸다(002 FR-024).
                val onboardingCompleted = remember { onboarding.observeCompleted() }
                // 로그인 전후로 재동의 게이트 안팎을 옮겨도 NavHost 상태(가입 직후 온보딩 이동 등)가 그대로 남게 movableContent로 둔다.
                val navHost =
                    remember {
                        movableContentOf { isSignedIn: Boolean, running: Boolean, openSignal: Int, preRunSignal: Int ->
                            LearnRunNavHost(
                                todayRunPlanReader = todayRunPlanReader,
                                markLowerStageSuggested = markLowerStageSuggested,
                                previewNextJourney = previewNextJourney,
                                startNextJourney = startNextJourney,
                                stageAccountId = currentAccountId,
                                signedIn = isSignedIn,
                                signupScreen = { onFinished -> SignupDestination(foundation, onFinished) },
                                accountScreen = { item, onBack, onDataReset -> AccountDestination(foundation, item, onBack, onDataReset) },
                                permissionStateProvider = permissionStateProvider,
                                consentSettings = { onBack ->
                                    ConsentSettingsRoute(consents = consents, sync = foundation.sync, onBack = onBack)
                                },
                                assessment = assessment,
                                stages = stages,
                                profiles = foundation.profiles,
                                preRunDrafts = preRunDrafts,
                                preRunWeather = preRunWeather,
                                preRunGpsMonitor = preRunGpsMonitor,
                                preRunWatchStatus = watchStatus,
                                preRunWatchSender = watchPrepSender,
                                preRunController = runController,
                                preRunClock = clock,
                                preRunIds = ids,
                                records = records.orElse(null),
                                weightRecords = weightRecords,
                                weightNotices = weightNotices,
                                weeklyReports = weeklyReports,
                                weeklyConsents = consents,
                                distanceMilestones = distanceMilestones,
                                albumCards = albumCards,
                                resultSeen = resultSeen.orElse(null),
                                recordsWeekly = recordsWeekly,
                                updateRecordRpe = { runId, level -> updateRecordRpe(runId, level) },
                                runScreen = { onFinished, onDiscarded, onAssessmentFinished ->
                                    RunRoute(
                                        viewModel = hiltViewModel(),
                                        onFinished = { onFinished(it.toString()) },
                                        onDiscarded = onDiscarded,
                                        assessmentSlot = { state, onStop -> AssessmentHud(state = state, onStop = onStop) },
                                        onAssessmentFinished = { onAssessmentFinished(it.toString()) },
                                    )
                                },
                                resultScreen = { _, onClose, onOpenAssessment, onOpenDetails, onOpenConsentSettings ->
                                    // runId는 nav 인자라 hiltViewModel의 SavedStateHandle로 들어간다.
                                    ResultRoute(
                                        viewModel = hiltViewModel(),
                                        onClose = onClose,
                                        onOpenAssessment = onOpenAssessment,
                                        // "자세히 보기"는 지표 그래프 route(009 T067)로 연결한다.
                                        slots =
                                            ResultScreenSlots(
                                                onOpenDetails = onOpenDetails,
                                                aiFeedbackConsentNotice = {
                                                    AiFeedbackConsentNotice(onOpenConsentSettings)
                                                },
                                            ),
                                        // 오늘의 한 장(009 US5). 결과 화면과 같은 nav 항목이라 runId를 같이 받는다.
                                        recordCard = hiltViewModel(),
                                    )
                                },
                                // 009 지표 그래프. runId는 nav 인자라 hiltViewModel의 SavedStateHandle로 들어간다.
                                metricsScreen = { _, onBack -> MetricDetailRoute(viewModel = hiltViewModel(), onBack = onBack) },
                                assessmentRouteMap = { runId, mapModifier -> RecordedRouteMap(runs, runId, mapModifier) },
                                // 011 기록 상세가 결과 화면과 같이 보이는 경로 지도·피로도·오늘의 한 장(2026-11-06).
                                detailRouteMap = { runId, mapModifier -> RecordedRouteMap(runs, runId, mapModifier) },
                                detailFatigue = { runId -> RecordFatigueCard(runs, runId) },
                                // 상세 nav 항목의 runId 인자가 결과 화면과 같은 이름이라 hiltViewModel이 그 기록의 카드를 만든다.
                                detailRecordCard = { _, content -> RecordCardHost(viewModel = hiltViewModel(), content = content) },
                                voiceGuidance = voiceGuidance,
                                homeTopBar = { HomeEngagementBarRoute(viewModel = hiltViewModel()) },
                                homeProgress = {
                                    val summary: EngagementSummaryViewModel = hiltViewModel()
                                    val total by summary.totalXp.collectAsStateWithLifecycle()
                                    val streak by summary.streakSummary.collectAsStateWithLifecycle()
                                    HomeProgress(xp = total, streakWeeks = streak?.currentStreak ?: 0)
                                },
                                // 018 US8 첫 측정 배치 요약은 1단계 시트의 출발 버튼 위에 둔다(T137). 첫 러닝을 하려면 이 시트를 지나므로 그때 본다.
                                // 첫 기록 유지·기록 도전 러닝 전까지만 보인다.
                                homeStageSheetContent = { stage ->
                                    if (stage == 1) PlacementSummaryCardRoute(viewModel = hiltViewModel())
                                },
                                homeBottomCard = {
                                    val summary: EngagementSummaryViewModel = hiltViewModel()
                                    val reminderEnabled by summary.reminderEnabled.collectAsStateWithLifecycle()
                                    WeeklyGoalCardRoute(viewModel = summary, reminderEnabled = reminderEnabled)
                                },
                                notificationSettings = { onBack ->
                                    NotificationSettingsRoute(viewModel = hiltViewModel(), onBack = onBack)
                                },
                                recordsHeader = {
                                    EngagementSummaryHeaderRoute(
                                        viewModel = hiltViewModel(),
                                        modifier = Modifier.padding(horizontal = LearnRunTheme.spacing.screenHorizontal),
                                    )
                                },
                                watchSettings = { onBack -> WatchSettingsDestination(watchSettings, onBack) },
                                settingsSummary = {
                                    val settings: SettingsSummaryViewModel = hiltViewModel()
                                    settings.summary.collectAsStateWithLifecycle().value
                                },
                                runRequested = running,
                                openRunSignal = openSignal,
                                openPreRunSignal = preRunSignal,
                                onboardingGraph = LearnRunOnboardingGraph,
                                onboardingCompleted = onboardingCompleted,
                                featureFlags = featureFlags,
                                friends =
                                    FriendsScreens(
                                        home = { onAddFriend, onOpenSettings ->
                                            FriendsHomeRoute(
                                                viewModel = hiltViewModel(),
                                                onAddFriend = onAddFriend,
                                                onOpenSettings = onOpenSettings,
                                            )
                                        },
                                        add = { onBack -> AddFriendRoute(viewModel = hiltViewModel(), onBack = onBack) },
                                        settings = { onBack, onOpenBlocks ->
                                            FriendSettingsRoute(viewModel = hiltViewModel(), onBack = onBack, onOpenBlocks = onOpenBlocks)
                                        },
                                        blocks = { onBack -> BlockedPeersRoute(viewModel = hiltViewModel(), onBack = onBack) },
                                    ),
                                pendingFriendCodes = pendingFriendCodes,
                                openFriendsSignal = openFriendsSignal.collectAsStateWithLifecycle().value,
                                openWeeklyReportSignal = openWeeklyReportSignal.collectAsStateWithLifecycle().value,
                                onWeeklyReportSignalHandled = { openWeeklyReportSignal.value = null },
                            )
                        }
                    }
                // 저장된 세션을 확인하기 전에는 아무것도 그리지 않는다. 로그인 화면이 잠깐 보였다가 사라지지 않게 한다.
                signedIn?.let { isSignedIn ->
                    val account = userId
                    if (isSignedIn && account != null) {
                        // 동의 기록은 계정 DB에 있어 로그인한 뒤에만 묻는다. 문구가 바뀌었으면 재동의부터 묻고, 거절해도 넘어간다(FR-015).
                        ReconsentGate(
                            userId = account,
                            consents = consents,
                            sync = foundation.sync,
                        ) { navHost(true, runRequested, openRun, openPreRun) }
                    } else {
                        navHost(isSignedIn, runRequested, openRun, openPreRun)
                    }
                }
            }
        }
    }

    // 아직 보지 않은 "워치만" 결과가 있으면 앱이 앞에 올 때 결과 화면으로 보낸다(013 FR-026).
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { watchResults.showIfIdle() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        onOpenRunIntent(intent)
        onFriendLinkIntent(intent)
    }

    // 014 친구 링크(https://.../f/{code}, learnrun://friend?code=)를 받아 두면 로그인·온보딩이 끝난 뒤 NavHost가 친구 추가 화면을 연다(research R5).
    private fun onFriendLinkIntent(intent: Intent?) {
        if (!featureFlags.friendsEnabled || intent?.action != Intent.ACTION_VIEW) return
        val (code, source) = intent.dataString?.let(FriendLinks::parse) ?: return
        // 한 번 읽은 링크는 지워 재생성 때 다시 넣지 않게 한다.
        intent.data = null
        lifecycleScope.launch { pendingFriendCodes.put(code, source) }
    }

    private fun onOpenRunIntent(intent: Intent?) {
        if (onWeeklyReportIntent(intent)) return
        if (intent?.getStringExtra(FriendNotificationPublisher.EXTRA_DESTINATION) == FriendNotificationPublisher.DESTINATION_FRIENDS) {
            intent.removeExtra(FriendNotificationPublisher.EXTRA_DESTINATION)
            openFriendsSignal.value += 1
            return
        }
        if (intent?.getBooleanExtra(ReminderNotifications.EXTRA_OPEN_PRERUN, false) == true) {
            intent.removeExtra(ReminderNotifications.EXTRA_OPEN_PRERUN)
            openPreRunSignal.value += 1
            return
        }
        if (intent?.getBooleanExtra(RunNotification.EXTRA_OPEN_RUN, false) != true) return
        // 한 번 읽은 진입 신호는 지워 다시 발동하지 않게 한다.
        intent.removeExtra(RunNotification.EXTRA_OPEN_RUN)
        openRunSignal.value += 1
    }

    // 같은 extra key(destination)를 014와 같이 쓰므로 친구 분기보다 먼저 본다.
    private fun onWeeklyReportIntent(intent: Intent?): Boolean {
        if (intent?.getStringExtra(WeeklyReportNotificationPublisher.EXTRA_DESTINATION) !=
            WeeklyReportNotificationPublisher.DESTINATION_WEEKLY_REPORT
        ) {
            return false
        }
        val week =
            intent.getStringExtra(WeeklyReportNotificationPublisher.EXTRA_WEEK_START)?.let {
                runCatching { LocalDate.parse(it) }.getOrNull()
            }
        intent.removeExtra(WeeklyReportNotificationPublisher.EXTRA_DESTINATION)
        intent.removeExtra(WeeklyReportNotificationPublisher.EXTRA_WEEK_START)
        if (week != null) {
            openWeeklyReportSignal.value = OpenWeeklyReportSignal(week, ++weeklyReportTaps)
        }
        return true
    }
}
