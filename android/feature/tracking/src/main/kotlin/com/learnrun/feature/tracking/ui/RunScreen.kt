package com.learnrun.feature.tracking.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunBanner
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunConfirmDialog
import com.learnrun.core.designsystem.component.LearnRunControlDock
import com.learnrun.core.designsystem.component.LearnRunControlToggle
import com.learnrun.core.designsystem.component.LearnRunControlTone
import com.learnrun.core.designsystem.component.LearnRunHoldButton
import com.learnrun.core.designsystem.component.LearnRunMapHandle
import com.learnrun.core.designsystem.component.LearnRunPlayButton
import com.learnrun.core.designsystem.component.LearnRunProgressBar
import com.learnrun.core.designsystem.component.LearnRunRunPill
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.LearnRunVoiceBubble
import com.learnrun.core.designsystem.component.RunMap
import com.learnrun.core.designsystem.component.RunMapDefaults
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.component.RunMapRoute
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.assessment.model.AssessmentHudState
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.report.ShortRunPolicy
import com.learnrun.core.domain.tracking.MetronomeView
import com.learnrun.core.domain.tracking.PaceState
import com.learnrun.core.domain.tracking.PolicyView
import com.learnrun.core.domain.tracking.RecoveryDecision
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.tracking.paceGapSeconds
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.map.KakaoMapAvailability
import com.learnrun.feature.tracking.R
import com.learnrun.feature.tracking.ui.map.KakaoRunMapRenderer
import com.learnrun.feature.tracking.ui.map.LiveRouteMap
import com.learnrun.feature.tracking.ui.map.LiveRouteMapArgs
import com.learnrun.feature.tracking.ui.map.kakaoRunMapRenderer
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToLong
import com.learnrun.core.designsystem.R as DesignR

object RunScreenTags {
    const val REMAINING = "run_remaining"
    const val DISTANCE = "run_distance"
    const val CURRENT_PACE = "run_current_pace"
    const val AVERAGE_PACE = "run_average_pace"
    const val CADENCE = "run_cadence"
    const val HEART_RATE = "run_heart_rate"
    const val PAUSE = "run_pause"
    const val FINISH = "run_finish"
    const val STATUS = "run_status"
    const val RECOVERY = "run_recovery"
    const val METRONOME = "run_metronome"
    const val METRONOME_SUGGESTION = "run_metronome_suggestion"
    const val COACHING_MUTE = "run_coaching_mute"
    const val VOICE = "run_voice"
    const val MAP_HANDLE = "run_map_handle"
    const val MAP_EXPANDED = "run_map_expanded"
    const val MAP_LOCATE = "run_map_locate"
    const val PAUSED_CARD = "run_paused_card"
    const val GOAL_CARD = "run_goal_card"
    const val GOAL_FINISH = "run_goal_finish"
    const val END_CONFIRM = "run_end_confirm"
    const val END_CONTINUE = "run_end_continue"
    const val END_HOLD = "run_end_hold"
    const val LOCATION_LOST = "run_location_lost"
    const val GPS_BANNER = "run_gps_banner"
    const val FINISH_RETRY = "run_finish_retry"
    const val SCROLL = "run_scroll"
    const val BOTTOM_BAR = "run_bottom_bar"
    const val DOCK_BACKDROP = "run_dock_backdrop"
}

/**
 * 아래 조작 독·버튼 뒤 바탕(S15P31E104-678). 독은 늘 카드 위에 떠 있다.
 * [FADE]는 독 위쪽부터 화면 아래까지 화면 바탕색으로 서서히 흐려 뒤로 지나가는 카드를 눌러 준다. [NONE]은 바탕 없이 독만 뜬다.
 * 기본값은 [RunScreen]의 `dockBackdrop` 인자에서 바꾼다.
 */
enum class DockBackdrop {
    FADE,
    NONE,
}

/** 화면 안에서만 바꾸는 보기. 엔진 상태와 따로 둔다. */
enum class RunPanel {
    /** 지도 아래 카드와 조작 독. */
    LIVE,

    /** 지도를 화면 가득 펼치고 아래 시트에 남은 시간·페이스만. */
    MAP,

    /** 목표 전에 종료를 길게 눌렀을 때 한 번 더 묻는다. */
    END_CONFIRM,
}

/**
 * app 모듈이 쓰는 달리기 화면 진입점. [onFinished]로 009 결과 화면에 runId를 넘기고, 워밍업 3분을 못 채워 저장하지 않은 run은 [onDiscarded]로 알린다.
 * [onDiscarded]의 restTimeout은 버티기 쉬는 시간 제한(30초)으로 저절로 끝났는지다(006 FR-044).
 * [assessmentSlot]은 003 측정 정보와 단일 탭 종료를 연결하며, 다른 feature 모듈을 직접 참조하지 않는다.
 * 측정 run이 끝나면 [onAssessmentFinished]가 있을 때 그쪽으로 넘긴다. app은 009 결과를 거치지 않고 003 측정 결과로 바로 간다(019 FR-013).
 */
@Composable
fun RunRoute(
    viewModel: RunViewModel,
    onFinished: (RunId) -> Unit,
    modifier: Modifier = Modifier,
    onDiscarded: (restTimeout: Boolean) -> Unit = {},
    policySlot: @Composable (PolicyView) -> Unit = {},
    assessmentSlot: (@Composable (AssessmentHudState, onStop: () -> Unit) -> Unit)? = null,
    onAssessmentFinished: ((RunId) -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // 카카오맵은 플래그·앱 키·SDK 초기화·ARM 기기가 모두 맞을 때만 쓴다(009 research 5절). release는 001 결정 전까지 늘 대체 화면이다.
    val kakaoMap: KakaoRunMapRenderer? = remember { kakaoRunMapRenderer.takeIf { KakaoMapAvailability.current() } }
    LaunchedEffect(viewModel) {
        viewModel.finished.collect {
            val toAssessment = onAssessmentFinished?.takeIf { _ -> viewModel.isAssessmentRun(it) }
            if (toAssessment != null) toAssessment(it) else onFinished(it)
            viewModel.onFinishedShown(it)
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.discarded.collect {
            onDiscarded(viewModel.isRestTimeoutDiscard(it))
            viewModel.onDiscardedShown(it)
        }
    }
    RunScreen(
        state = state,
        onPause = viewModel::pause,
        onResume = viewModel::resume,
        onFinish = viewModel::finish,
        onRecover = viewModel::recover,
        onDismissNotice = viewModel::dismiss,
        onSetMetronome = viewModel::setMetronome,
        modifier = modifier,
        onCoachingMutedChange = viewModel::setCoachingMuted,
        policySlot = policySlot,
        onOpenLocationSettings = {
            context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        },
        assessmentSlot = assessmentSlot,
        kakaoMap = kakaoMap,
        onMapError = viewModel::onMapError,
    )
}

/**
 * 달리기 화면(FR-002·FR-003, T047). 위쪽에 지도, 그 아래 카드에 남은 시간 또는 남은 거리를 가장 크게 보여 준다.
 * 코칭 음소거·메트로놈·일시정지·종료는 아래 조작 독에 있고, 종료는 1.5초 길게 눌러야 한다. 목표 전이면 한 번 더 묻는다.
 * 지도 아래 손잡이를 누르거나 당기면 지도를 펼친다. 정책 화면 값은 [policySlot]으로 그린다.
 *
 * snapshot에 아직 없는 연속 구간·멈춘 시간 등은 [extras]로 받고, null이면 [RunDemo] 값을 쓴다.
 * 코칭 음소거는 이번 달리기 동안만 화면에 두는 상태이고, 바뀔 때 [onCoachingMutedChange]를 부른다.
 * 측정 달리기는 큰 숫자·게이지 대신 [assessmentSlot]을 그리고, 길게 눌러 종료 대신 그 안의 전용 버튼으로 끝낸다.
 * [dockBackdrop]은 아래 독 뒤 흐림 띠다. 바탕 없이 독만 띄우려면 기본값을 [DockBackdrop.NONE]으로 바꾼다.
 */
@Composable
fun RunScreen(
    state: RunUiState,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onRecover: (RecoveryDecision) -> Unit,
    onDismissNotice: (RunNotice) -> Unit,
    modifier: Modifier = Modifier,
    onSetMetronome: (Boolean) -> Unit = {},
    policySlot: @Composable (PolicyView) -> Unit = {},
    gaugeSlot: @Composable (RunSessionSnapshot) -> Unit = {
        PaceGauge(it.targetPace, it.currentPaceSecPerKm, it.paceState, waiting = it.signalLost)
    },
    extraSlot: @Composable (RunSessionSnapshot) -> Unit = {},
    extras: RunExtras? = null,
    onCoachingMutedChange: (Boolean) -> Unit = {},
    onOpenLocationSettings: () -> Unit = {},
    initialPanel: RunPanel = RunPanel.LIVE,
    initialCoachingMuted: Boolean = false,
    assessmentSlot: (@Composable (AssessmentHudState, onStop: () -> Unit) -> Unit)? = null,
    kakaoMap: KakaoRunMapRenderer? = null,
    onMapError: () -> Unit = {},
    dockBackdrop: DockBackdrop = DockBackdrop.FADE,
) {
    val values = extras ?: RunDemo.extras
    var panel by rememberSaveable { mutableStateOf(initialPanel) }
    var coachingMuted by rememberSaveable { mutableStateOf(initialCoachingMuted || state.snapshot?.coachingMuted == true) }
    // 엔진 값이 바뀌면(이어 달리기로 복원, 다른 화면에서 바꿈) 따른다. 처음 값은 [initialCoachingMuted]를 둔다.
    val engineMuted = state.snapshot?.coachingMuted
    var seenEngineMuted by remember { mutableStateOf(engineMuted) }
    if (engineMuted != seenEngineMuted) {
        seenEngineMuted = engineMuted
        if (engineMuted != null) coachingMuted = engineMuted
    }
    // 자동 종료를 끈 러닝의 목표 도달 카드(006 FR-025, 2026-11-17). "계속 달리기"를 눌렀으면 다시 띄우지 않는다.
    var goalSeen by rememberSaveable { mutableStateOf(false) }
    val snapshot = state.snapshot
    val assessment = (snapshot?.policyView as? AssessmentHudState)?.takeIf { assessmentSlot != null }
    val stopAssessment: () -> Unit = { if (snapshot?.state != RunSessionState.FINISHING) onFinish() }
    // 아래에 뜬 조작 독·버튼이 화면 아래에서 차지하는 높이(내비게이션 바·아래 여백 포함). 글자 크기·기기마다 달라 실제로 잰다.
    var bottomBarPx by remember { mutableIntStateOf(0) }
    val bottomBarModifier = Modifier.onSizeChanged { bottomBarPx = it.height }.testTag(RunScreenTags.BOTTOM_BAR)

    Box(modifier = modifier.fillMaxSize().background(LearnRunTheme.colors.screen)) {
        if (snapshot != null) {
            val view =
                when {
                    state.locationLost -> RunView.LOST
                    snapshot.goalCompleted && snapshot.continuesAfterGoal && !goalSeen -> RunView.GOAL
                    panel == RunPanel.END_CONFIRM -> RunView.END
                    panel == RunPanel.MAP -> RunView.MAP
                    else -> RunView.LIVE
                }
            val motion = LearnRunTheme.motion
            AnimatedContent(
                targetState = view,
                transitionSpec = { fadeIn(motion.short.tween()) togetherWith fadeOut(motion.short.tween()) },
                label = "runView",
            ) { current ->
                if (current == RunView.MAP) {
                    ExpandedMap(
                        state,
                        snapshot,
                        values,
                        onCollapse = { panel = RunPanel.LIVE },
                        kakaoMap = kakaoMap,
                        onMapError = onMapError,
                    )
                } else {
                    RunBody(
                        state = state,
                        snapshot = snapshot,
                        view = current,
                        values = values,
                        coachingMuted = coachingMuted,
                        onExpandMap = { panel = RunPanel.MAP },
                        onDismissNotice = onDismissNotice,
                        policySlot = policySlot,
                        gaugeSlot = gaugeSlot,
                        extraSlot = extraSlot,
                        assessmentContent = assessment?.let { hud -> { assessmentSlot?.invoke(hud, stopAssessment) } },
                        kakaoMap = kakaoMap,
                        onMapError = onMapError,
                        bottomReserve = with(LocalDensity.current) { bottomBarPx.toDp() },
                    )
                }
            }
            if (snapshot.state != RunSessionState.FINISHING) {
                if (dockBackdrop == DockBackdrop.FADE && view != RunView.MAP && bottomBarPx > 0) {
                    DockFade(
                        height = with(LocalDensity.current) { bottomBarPx.toDp() },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
                when (view) {
                    RunView.LIVE -> {
                        ControlDock(
                            snapshot = snapshot,
                            coachingMuted = coachingMuted,
                            onCoachingMuted = {
                                coachingMuted = it
                                onCoachingMutedChange(it)
                            },
                            onPause = onPause,
                            onResume = onResume,
                            onFinish = { if (needsEndConfirm(snapshot)) panel = RunPanel.END_CONFIRM else onFinish() },
                            onSetMetronome = onSetMetronome,
                            showFinish = assessment == null,
                            modifier =
                                Modifier
                                    .align(
                                        Alignment.BottomCenter,
                                    ).then(bottomBarModifier)
                                    .navigationBarsPadding()
                                    .padding(bottom = LearnRunTheme.spacing.lg),
                        )
                    }

                    RunView.GOAL -> {
                        GoalActions(
                            onFinish = onFinish,
                            onContinue = { goalSeen = true },
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }

                    RunView.END -> {
                        EndConfirmActions(
                            onContinue = { panel = RunPanel.LIVE },
                            onFinish = onFinish,
                            modifier = Modifier.align(Alignment.BottomCenter).then(bottomBarModifier),
                        )
                    }

                    RunView.LOST -> {
                        LocationLostActions(
                            onShowResult = onFinish,
                            onOpenSettings = onOpenLocationSettings,
                            modifier = Modifier.align(Alignment.BottomCenter).then(bottomBarModifier),
                        )
                    }

                    RunView.MAP -> {}
                }
            }
        }
        if (snapshot?.state == RunSessionState.FINISHING || state.closingRecovery != null) {
            FinishSaveCard(
                saving = finishSavingText(snapshot),
                failed = state.finishSaveError != null,
                onRetry = onFinish,
                modifier =
                    Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(LearnRunTheme.spacing.lg),
            )
        }
    }
    state.recovery?.let { prompt ->
        LearnRunConfirmDialog(
            title = stringResource(R.string.run_recovery_title),
            message = stringResource(R.string.run_recovery_message, km(prompt.distanceMeters)),
            confirmText = stringResource(R.string.run_recovery_resume),
            dismissText = stringResource(R.string.run_recovery_finish),
            onConfirm = { onRecover(RecoveryDecision.RESUME) },
            onDismiss = { onRecover(RecoveryDecision.FINISH) },
            modifier = Modifier.testTag(RunScreenTags.RECOVERY),
            // 뒤로가기·바깥 탭은 답이 아니다. 닫히지 않고 계속 묻는다. 답이 없으면 24시간 뒤 APP_EXIT로 닫는다(RunRecovery).
            onDismissRequest = {},
        )
    }
}

/**
 * 종료 중 아래 띠 문구(2026-11-16). 3분 미만이라 저장하지 않는 종료(009 FR-006)는 저장한다고 하지 않고,
 * 목표를 채운 러닝은 채웠다고 함께 알린다. 이어 달리기 복구로 닫는 중([snapshot]이 null)은 저장 문구다.
 */
internal fun finishSavingText(snapshot: RunSessionSnapshot?): Int =
    when {
        snapshot == null -> R.string.run_finish_saving
        snapshot.goalCompleted -> R.string.run_finish_saving_goal
        ShortRunPolicy.discardsBeforeGoal(snapshot.kind, snapshot.movingMs) -> R.string.run_finish_ending
        else -> R.string.run_finish_saving
    }

@Composable
private fun FinishSaveCard(
    saving: Int,
    failed: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LearnRunCard(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
        Text(
            text = stringResource(if (failed) R.string.run_finish_save_failed else saving),
            style = LearnRunTheme.typography.body,
            color = LearnRunTheme.colors.textPrimary,
        )
        if (failed) {
            LearnRunTextLink(
                text = stringResource(R.string.run_finish_retry),
                onClick = onRetry,
                modifier = Modifier.testTag(RunScreenTags.FINISH_RETRY),
            )
        }
    }
}

/** 지도 아래 첫 카드 묶음. 조작 독 또는 아래 버튼과 함께 바뀐다. */
internal enum class RunView {
    LIVE,
    MAP,
    GOAL,
    END,
    LOST,
}

// 목표가 있는 달리기에서 아직 목표를 채우지 않았으면 끝내기 전에 한 번 더 묻는다(006 FR-040).
// 첫 측정·재측정도 실수로 측정을 날리지 않게 묻는다.
internal fun needsEndConfirm(snapshot: RunSessionSnapshot): Boolean = snapshot.remaining != null && !snapshot.goalCompleted

@Composable
private fun RunBody(
    state: RunUiState,
    snapshot: RunSessionSnapshot,
    view: RunView,
    values: RunExtras,
    coachingMuted: Boolean,
    onExpandMap: () -> Unit,
    onDismissNotice: (RunNotice) -> Unit,
    policySlot: @Composable (PolicyView) -> Unit,
    gaugeSlot: @Composable (RunSessionSnapshot) -> Unit,
    extraSlot: @Composable (RunSessionSnapshot) -> Unit,
    assessmentContent: (@Composable () -> Unit)?,
    kakaoMap: KakaoRunMapRenderer?,
    onMapError: () -> Unit,
    bottomReserve: Dp,
) {
    val spacing = LearnRunTheme.spacing
    val sizes = LearnRunTheme.sizes
    val streak = streakOf(snapshot, values)
    // 조작 독은 내용 위에 떠 있다. 스크롤 영역은 화면 끝까지 두고, 독 자리는 내용 끝 빈칸([bottomReserve])으로 비워 마지막 카드를 독 위로 올려 볼 수 있게 한다.
    // 처음 화면에서 아래 카드 일부가 독 뒤에 걸치는 건 스크롤로 보면 된다. 영역을 독 위에서 자르면 독 뒤에 네모난 띠가 생겼다(635 → 678).
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                // 바탕만 상태 표시줄 뒤까지 칠하고 지도·카드는 그 아래에서 시작한다(S15P31E104-676).
                .statusBarsPadding()
                .testTag(RunScreenTags.SCROLL)
                .verticalScroll(rememberScrollState()),
    ) {
        Box {
            RunMapHeader(state, snapshot, streak, view, kakaoMap, onMapError)
            Column(
                // 첫 카드가 지도 아래쪽 흐린 띠에 살짝 걸치게 올린다.
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(top = sizes.runMap - spacing.xl)
                        .padding(horizontal = spacing.screenHorizontal),
                verticalArrangement = Arrangement.spacedBy(spacing.section),
            ) {
                state.notices.forEach { notice -> NoticeCard(notice, onDismiss = { onDismissNotice(notice) }) }
                when (view) {
                    RunView.GOAL -> {
                        GoalCard(snapshot, streak)
                    }

                    RunView.END -> {
                        EndConfirmCard(snapshot, streak)
                    }

                    RunView.LOST -> {
                        LocationLostCard(snapshot, streak)
                    }

                    else -> {
                        if (assessmentContent != null) {
                            assessmentContent()
                            StatsCard(liveStats(snapshot, streak, cadenceLow = state.metronomeSuggested))
                        } else {
                            LiveCards(state, snapshot, streak, values, policySlot, gaugeSlot)
                        }
                        extraSlot(snapshot)
                    }
                }
            }
            MapHandle(onExpandMap, Modifier.align(Alignment.TopCenter).padding(top = sizes.runMap - sizes.touchTarget))
            if (view == RunView.LIVE) {
                VoiceOverlay(
                    line = voiceLineOf(state, snapshot, coachingMuted),
                    modifier =
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(
                                top = sizes.runMap - sizes.touchTarget - spacing.xs,
                                start = spacing.screenHorizontal,
                                end = spacing.screenHorizontal,
                            ),
                )
                if (snapshot.signalLost && snapshot.state == RunSessionState.RUNNING) {
                    LearnRunBanner(
                        title = stringResource(R.string.run_gps_weak_title),
                        body = stringResource(R.string.run_gps_weak_body),
                        icon = DesignR.drawable.ic_lucide_signal_low,
                        modifier =
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = sizes.runMap - sizes.touchTarget - spacing.xxl * 2, end = spacing.screenHorizontal)
                                .testTag(RunScreenTags.GPS_BANNER),
                    )
                }
            }
        }
        // 아래 조작 독·버튼이 차지한 높이에 카드 그림자 몫을 더해 비워 둔다. 잰 높이에 내비게이션 바와 아래 여백이 들어 있다.
        Spacer(Modifier.height(bottomReserve + spacing.lg))
    }
}

/** 지도 아래 손잡이. 누르거나 아래로 당기면 지도를 펼친다. */
@Composable
private fun MapHandle(
    onExpand: () -> Unit,
    modifier: Modifier,
) {
    LearnRunMapHandle(
        contentDescription = stringResource(R.string.run_map_expand),
        onClick = onExpand,
        modifier =
            modifier
                .testTag(RunScreenTags.MAP_HANDLE)
                .pointerInput(Unit) {
                    detectVerticalDragGestures { _, dragAmount -> if (dragAmount > 0) onExpand() }
                },
    )
}

/** 달리는 중·멈춤 카드. 정책 화면 값이 있으면 [policySlot]을 위에 둔다. */
@Composable
private fun LiveCards(
    state: RunUiState,
    snapshot: RunSessionSnapshot,
    streak: Streak?,
    values: RunExtras,
    policySlot: @Composable (PolicyView) -> Unit,
    gaugeSlot: @Composable (RunSessionSnapshot) -> Unit,
) {
    val paused = snapshot.state == RunSessionState.PAUSED
    if (paused) {
        PausedCard(snapshot, streak)
        PausedNotice(snapshot, streak)
        StatsCard(pausedStats(snapshot))
        return
    }
    snapshot.policyView?.let { policySlot(it) }
    RemainingCard(snapshot, streak)
    PaceCard(snapshot, gaugeSlot)
    StatsCard(liveStats(snapshot, streak, cadenceLow = state.metronomeSuggested))
}

/** 지금까지 달린 경로와 지금 위치. 점 색과 말풍선으로 달리는 중·멈춤·GPS 약함·목표 달성을 구분한다. */
@Composable
private fun RunMapHeader(
    state: RunUiState,
    snapshot: RunSessionSnapshot,
    streak: Streak?,
    view: RunView,
    kakaoMap: KakaoRunMapRenderer?,
    onMapError: () -> Unit,
) {
    val current = state.routeCurrent
    val dot = runMapDot(snapshot, current, locationLost = view == RunView.LOST)
    // 지도 말풍선도 큰 숫자·아래 지표와 같은 움직인 시간을 보인다(019 FR-007).
    val moving = clock(snapshot.movingMs)
    val tag =
        when {
            dot == RunMapDot.PAUSE -> {
                stringResource(R.string.run_map_paused)
            }

            dot == RunMapDot.GOAL -> {
                stringResource(R.string.run_map_goal, clock(streak?.goalMs ?: snapshot.movingMs))
            }

            // 끊긴 동안에도 움직인 시간은 늘므로 신호가 끊긴 순간의 값에 고정한다(S15P31E104-602).
            dot == RunMapDot.LOST -> {
                stringResource(R.string.run_map_lost, clock(snapshot.signalLostAtMovingMs ?: snapshot.movingMs))
            }

            else -> {
                stringResource(R.string.run_map_now, moving)
            }
        }
    val screen = LearnRunTheme.colors.screen
    Box(Modifier.fillMaxWidth().height(LearnRunTheme.sizes.runMap)) {
        // 실제로 달린 길과 지금 위치(017). 거리만으로 가상 경로를 만들지 않는다.
        LiveRouteMap(
            args =
                LiveRouteMapArgs(
                    route = state.route,
                    dot = dot,
                    tag = tag,
                    contentDescription = stringResource(R.string.run_map_description, km(snapshot.distanceMeters)),
                    showHeading = runMapShowsHeading(dot, current),
                ),
            kakao = kakaoMap,
            mapFailed = state.mapFailed,
            onMapError = onMapError,
            modifier = Modifier.fillMaxSize(),
        )
        // 첫 카드가 걸치는 아래쪽을 화면 배경색으로 흐리게 덮는다. 카카오 지도·대체 화면 모두 띠가 없어
        // 카드가 선명한 지도를 덮는 것처럼 보였다(S15P31E104-679). 지도가 가려진다고 비워 둔 아래 여백만 덮어 로고와 지금 위치는 그대로 보인다.
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(RunMapDefaults.PadBottom)
                .background(Brush.verticalGradient(listOf(screen.copy(alpha = 0f), screen))),
        )
    }
}

/** 연속 구간 진행. 시간 축 달리기에서만 구한다. */
internal class Streak(
    val segment: Int,
    val goalMs: Long,
    val currentMs: Long,
    val bestMs: Long,
)

/**
 * 연속 목표는 엔진 snapshot의 [RunSessionSnapshot.continuousGoalMs]만 쓴다. 없으면 연속 조건이 없는 달리기로 보고 null이다.
 * 화면 뼈대용 값으로 채우지 않는다(S15P31E104-488). 미리보기는 snapshot에 연속 목표를 넣어 그린다.
 */
internal fun streakOf(
    snapshot: RunSessionSnapshot,
    values: RunExtras,
): Streak? {
    val remaining = snapshot.remaining as? Remaining.Time ?: return null
    val goal = snapshot.continuousGoalMs ?: return null
    // 엔진이 지금 연속 구간 값을 주면 그대로 쓴다. 없으면 시간 축 남은 시간(지금 연속 구간 기준)을 목표에서 빼 구한다.
    // 남은 시간 0은 목표를 한 번 채웠다는 뜻이다. 그 뒤 일시정지·멈춤으로 구간이 끊겨도 달성은 취소되지 않으므로(FR-038)
    // 진행 막대와 이어 달린 시간을 목표에 둔다. 0으로 돌리면 "남은 시간 00:00"과 빈 막대가 함께 보인다.
    val current =
        if (remaining.ms == 0L) goal else (snapshot.currentContinuousMs ?: (goal - remaining.ms)).coerceIn(0, goal)
    val best = snapshot.maxContinuousMs ?: current
    return Streak(values.streakSegment, goal, current, maxOf(best, current))
}

/**
 * 가장 크게 보여 줄 남은 값과 연속 구간 진행. 멈춤(판정 제외)이면 오른쪽에 상태 태그를 둔다.
 * 연속 목표는 진행 막대 오른쪽 끝 시간이 알려 주므로 위 줄에 따로 쓰지 않는다(2026-11-16).
 */
@Composable
private fun RemainingCard(
    snapshot: RunSessionSnapshot,
    streak: Streak?,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    val unit = stringResource(R.string.run_distance_unit)
    val (label, value) =
        when (val remaining = snapshot.remaining) {
            is Remaining.Time -> stringResource(R.string.run_remaining_time) to clock(remaining.ms)
            is Remaining.Distance -> stringResource(R.string.run_remaining_distance) to "${km(remaining.meters)} $unit"
            null -> stringResource(R.string.run_moving_time) to clock(snapshot.movingMs)
        }
    LearnRunCard(modifier = Modifier.fillMaxWidth(), contentPadding = runCardPadding(bottom = spacing.section)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(text = label, color = colors.textSecondary, style = typography.labelSmall, modifier = Modifier.weight(1f))
            if (snapshot.stopped) {
                // 버티기는 멈춘 동안 자동 종료까지 남은 초를 같이 보인다(006 FR-044).
                val restSeconds = restSeconds(snapshot)
                LearnRunTag(
                    text =
                        restSeconds?.let { stringResource(R.string.run_stopped_rest, it) }
                            ?: stringResource(R.string.run_stopped),
                    tone = LearnRunTagTone.NEUTRAL,
                    modifier = Modifier.testTag(RunScreenTags.STATUS),
                )
            }
        }
        NumberText(
            text = withUnit(value, unit, typography.title),
            color = colors.textPrimary,
            style = typography.numberHero,
            modifier = Modifier.padding(top = spacing.xxs).testTag(RunScreenTags.REMAINING),
        )
        // 늘리기는 남은 시간만 보인다. 남은 거리와 이어 달린 시간 막대는 빼고(2026-11-17, S15P31E104-685),
        // 막대는 남은 시간과 같은 값을 거꾸로 보여 줄 뿐이다. 버티기 시간 고정은 막대를 그대로 둔다.
        if (streak != null && snapshot.journeyKind != com.learnrun.core.domain.model.stage.JourneyKind.EXTEND) {
            LearnRunProgressBar(streak.currentMs.toFloat() / streak.goalMs, Modifier.padding(top = spacing.sm))
            ProgressCaption(stringResource(R.string.run_streak_progress, clock(streak.currentMs)), clock(streak.goalMs))
        }
    }
}

/** 진행 막대 아래 왼쪽 설명과 오른쪽 목표. */
@Composable
internal fun ProgressCaption(
    start: String,
    end: String,
) {
    val colors = LearnRunTheme.colors
    Row(modifier = Modifier.fillMaxWidth().padding(top = LearnRunTheme.spacing.xxs)) {
        Text(text = start, color = colors.textSecondary, style = LearnRunTheme.typography.caption, modifier = Modifier.weight(1f))
        Text(text = end, color = colors.textSecondary, style = LearnRunTheme.typography.caption)
    }
}

/** 달리기 카드 안쪽 여백. 좌우는 카드 기본, 위아래는 조금 좁게 둔다. 아래 줄이 작은 글자면 [bottom]을 조금 넓힌다. */
@Composable
internal fun runCardPadding(bottom: Dp = LearnRunTheme.spacing.md): PaddingValues {
    val spacing = LearnRunTheme.spacing
    return PaddingValues(start = spacing.cardPadding, end = spacing.cardPadding, top = spacing.md, bottom = bottom)
}

/**
 * 현재 페이스와 상태 태그, 오른쪽에 목표 범위, 아래에 느림·범위·빠름 게이지([gaugeSlot]).
 * 범위 밖이면 카드 테두리를 그 페이스 색으로 두르고 오른쪽에 목표와의 차이를 초로 보인다.
 */
@Composable
private fun PaceCard(
    snapshot: RunSessionSnapshot,
    gaugeSlot: @Composable (RunSessionSnapshot) -> Unit,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val spacing = LearnRunTheme.spacing
    val waiting = snapshot.signalLost && snapshot.currentPaceSecPerKm == null
    val off =
        when (snapshot.paceState) {
            PaceState.SLOW -> colors.paceSlow
            PaceState.FAST -> colors.paceFast
            else -> null
        }
    val paceColor =
        when (snapshot.paceState) {
            PaceState.SLOW -> colors.paceSlow.text
            PaceState.IN_RANGE -> colors.paceInRange.line
            PaceState.FAST -> colors.paceFast.text
            null -> if (snapshot.currentPaceSecPerKm == null) colors.paused else colors.textPrimary
        }
    val border =
        if (off != null) {
            Modifier.border(LearnRunTheme.sizes.selectionBorder, off.background, LearnRunTheme.shapes.card)
        } else {
            Modifier
        }
    LearnRunCard(modifier = Modifier.fillMaxWidth().then(border), contentPadding = runCardPadding(bottom = spacing.section)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                Text(text = stringResource(R.string.run_current_pace), color = colors.textSecondary, style = typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    NumberText(
                        text =
                            when {
                                waiting -> stringResource(R.string.run_pace_waiting)
                                else -> paceText(snapshot.currentPaceSecPerKm) ?: stringResource(R.string.run_no_value)
                            },
                        color = paceColor,
                        style = typography.numberLarge,
                        modifier = Modifier.alignByBaseline().testTag(RunScreenTags.CURRENT_PACE),
                    )
                    if (waiting) {
                        LearnRunRunPill(text = stringResource(R.string.run_pace_waiting_tag), modifier = Modifier.alignByBaseline())
                    } else {
                        PaceStateTag(snapshot.paceState, Modifier.alignByBaseline())
                    }
                }
            }
            // 목표 범위는 아래 게이지 가운데에 있어 여기에 다시 쓰지 않는다. 범위 밖일 때만 목표와의 차이를 보인다(2026-11-16).
            val gap = off?.let { paceGap(snapshot) }
            if (off != null && gap != null) {
                Text(text = gap, color = off.text, style = typography.label, modifier = Modifier.padding(bottom = spacing.xxs))
            }
        }
        Box(modifier = Modifier.padding(top = spacing.sm)) { gaugeSlot(snapshot) }
    }
}

/** 범위 밖일 때 목표 범위 끝까지의 차이. "17초 늦춰요"·"4분 13초 당겨요". 60초가 넘으면 분·초로 쓴다. */
@Composable
private fun paceGap(snapshot: RunSessionSnapshot): String? {
    val target = snapshot.targetPace ?: return null
    val pace = snapshot.currentPaceSecPerKm ?: return null
    // 확정 상태(10초 연속)와 지금 페이스가 어긋나면 차이를 말하지 않는다. 범위 안인데 "1초 늦춰요"가 나오지 않게 한다(S15P31E104-574).
    val gap = paceGapSeconds(pace, target, snapshot.paceState) ?: return null
    // 차이가 있으면 상태는 빠름·느림 중 하나다.
    return stringResource(
        if (snapshot.paceState == PaceState.FAST) R.string.run_pace_slow_down else R.string.run_pace_speed_up,
        durationText(gap * MS_PER_SECOND_GAP),
    )
}

private const val MS_PER_SECOND_GAP = 1_000L

internal class Stat(
    val label: String,
    val value: String?,
    val tag: String?,
    val unit: String? = null,
    val dim: Boolean = false,
    val alert: Boolean = false,
)

/** 달리는 중 보조 지표 6칸: 평균 페이스·거리·케이던스 / 경과 시간·최고 연속·심박. */
@Composable
private fun liveStats(
    snapshot: RunSessionSnapshot,
    streak: Streak?,
    cadenceLow: Boolean,
): List<Stat> {
    val unit = stringResource(R.string.run_distance_unit)
    val gpsWeak = snapshot.signalLost
    return buildList {
        add(Stat(stringResource(R.string.run_average_pace), paceText(snapshot.averagePaceSecPerKm), RunScreenTags.AVERAGE_PACE))
        add(
            Stat(
                label = stringResource(if (gpsWeak) R.string.run_distance_paused else R.string.run_distance),
                value = "${km(snapshot.distanceMeters)} $unit",
                tag = RunScreenTags.DISTANCE,
                unit = unit,
                dim = gpsWeak,
            ),
        )
        add(
            Stat(
                label =
                    if (cadenceLow) {
                        stringResource(R.string.run_cadence_target, snapshot.metronome.targetSpm)
                    } else {
                        stringResource(R.string.run_cadence_spm)
                    },
                value = snapshot.cadenceSpm?.roundToLong()?.toString(),
                tag = RunScreenTags.CADENCE,
                alert = cadenceLow,
            ),
        )
        add(Stat(stringResource(R.string.run_moving_time), clock(snapshot.movingMs), null))
        // 쉬지 않고 달리는 동안은 최고 연속이 지금 연속·이동 시간과 같아 숨긴다. 구간이 끊겨 지금 구간이 최고보다 짧을 때만 보인다(2026-11-16).
        if (streak != null && streak.bestMs > streak.currentMs) {
            add(Stat(stringResource(R.string.run_best_streak), clock(streak.bestMs), null))
        }
        add(heartRate(snapshot))
    }
}

@Composable
private fun heartRate(snapshot: RunSessionSnapshot): Stat {
    val bpm = snapshot.heartRateBpm
    return if (bpm != null) {
        Stat(stringResource(R.string.run_heart_rate), bpm.toString(), RunScreenTags.HEART_RATE)
    } else {
        val label =
            if (snapshot.mode != RunMode.PHONE_WATCH) {
                R.string.run_heart_rate_none
            } else {
                when (snapshot.watchStatus) {
                    WatchStatus.DISCONNECTED -> R.string.run_heart_rate_disconnected
                    WatchStatus.NOT_PAIRED -> R.string.run_heart_rate_none
                    WatchStatus.NO_PERMISSION -> R.string.run_heart_rate_permission
                    else -> R.string.run_heart_rate_waiting
                }
            }
        Stat(stringResource(label), null, RunScreenTags.HEART_RATE, dim = true)
    }
}

/** 멈춘 동안 보조 지표: 거리·평균 페이스·움직인 시간. 일시정지·멈춤 동안 늘지 않는다. */
@Composable
private fun pausedStats(snapshot: RunSessionSnapshot): List<Stat> {
    val unit = stringResource(R.string.run_distance_unit)
    return listOf(
        Stat(stringResource(R.string.run_distance), "${km(snapshot.distanceMeters)} $unit", RunScreenTags.DISTANCE, unit),
        Stat(stringResource(R.string.run_average_pace), paceText(snapshot.averagePaceSecPerKm), RunScreenTags.AVERAGE_PACE),
        Stat(stringResource(R.string.run_moving_time), clock(snapshot.movingMs), null),
    )
}

/** 보조 지표 카드. 3칸씩 줄을 바꾼다. */
@Composable
internal fun StatsCard(stats: List<Stat>) {
    val spacing = LearnRunTheme.spacing
    LearnRunCard(modifier = Modifier.fillMaxWidth(), contentPadding = runCardPadding()) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            stats.chunked(STATS_PER_ROW).forEach { row ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
                    row.forEach { StatCell(it, Modifier.weight(1f)) }
                    repeat(STATS_PER_ROW - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

private const val STATS_PER_ROW = 3

@Composable
private fun StatCell(
    stat: Stat,
    modifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
        val value = stat.value
        NumberText(
            text =
                if (value == null) {
                    buildAnnotatedString { append(stringResource(R.string.run_no_value)) }
                } else {
                    withUnit(value, stat.unit, typography.labelSmall)
                },
            color =
                when {
                    value == null || stat.dim -> colors.paused
                    stat.alert -> colors.cautionText
                    else -> colors.textPrimary
                },
            style = typography.numberStat,
            maxLines = 1,
            modifier = if (stat.tag != null) Modifier.testTag(stat.tag) else Modifier,
        )
        Text(
            text = stat.label,
            color = if (stat.dim) colors.textDisabled else colors.textSecondary,
            style = typography.caption,
            maxLines = 1,
        )
    }
}

/** 마지막 음성 안내. 말풍선 글과 왼쪽 동그라미 색·아이콘. */
private class VoiceLine(
    val text: String,
    val icon: Int,
    val badge: Color,
    val tag: String,
)

/**
 * 지도 위에 띄울 마지막 음성 안내. 코칭을 끈 직후, 케이던스 하락(008 요청), 빠름 순서로 고른다.
 * 느림은 음성이 없으니(FR-018) 말풍선도 없다. 멈춤·GPS 약함 동안은 띄우지 않는다.
 */
@Composable
private fun voiceLineOf(
    state: RunUiState,
    snapshot: RunSessionSnapshot,
    coachingMuted: Boolean,
): VoiceLine? {
    val colors = LearnRunTheme.colors
    if (snapshot.state != RunSessionState.RUNNING || snapshot.signalLost) return null
    return when {
        coachingMuted -> {
            VoiceLine(stringResource(R.string.run_voice_muted), DesignR.drawable.ic_lucide_volume_x, colors.danger.end, RunScreenTags.VOICE)
        }

        state.metronomeSuggested -> {
            // 메트로놈이 꺼져 있으면 켜 보라고, 켜져 있으면 박자에 맞추라고 한다. 켜기는 조작 독 메트로놈 키로 한다.
            val text = stringResource(if (snapshot.metronome.enabled) R.string.run_voice_cadence else R.string.metronome_suggestion)
            VoiceLine(text, DesignR.drawable.ic_lucide_volume_1, colors.primary.end, RunScreenTags.METRONOME_SUGGESTION)
        }

        snapshot.paceState == PaceState.FAST -> {
            VoiceLine(
                stringResource(R.string.run_voice_fast),
                DesignR.drawable.ic_lucide_volume_1,
                colors.paceFast.line,
                RunScreenTags.VOICE,
            )
        }

        else -> {
            null
        }
    }
}

/** 마지막 음성 안내 말풍선. 안내가 바뀌거나 사라질 때 살짝 흐려졌다 나타난다. */
@Composable
private fun VoiceOverlay(
    line: VoiceLine?,
    modifier: Modifier,
) {
    val motion = LearnRunTheme.motion
    AnimatedContent(
        targetState = line,
        transitionSpec = { fadeIn(motion.medium.tween()) togetherWith fadeOut(motion.short.tween()) },
        contentKey = { it?.text },
        modifier = modifier,
        label = "voice",
    ) { current ->
        if (current != null) {
            LearnRunVoiceBubble(text = current.text, icon = current.icon, badge = current.badge, modifier = Modifier.testTag(current.tag))
        }
    }
}

/** "1.54 km"처럼 끝의 단위만 작은 글자로 줄인다. 글 내용은 그대로다. */
internal fun withUnit(
    value: String,
    unit: String?,
    unitStyle: TextStyle,
) = buildAnnotatedString {
    if (unit == null || !value.endsWith(" $unit")) {
        append(value)
        return@buildAnnotatedString
    }
    append(value.removeSuffix(unit))
    withStyle(SpanStyle(fontFamily = unitStyle.fontFamily, fontSize = unitStyle.fontSize, fontWeight = unitStyle.fontWeight)) {
        append(unit)
    }
}

/** 독 뒤 흐림 띠. 독 위쪽 [LearnRunTheme.spacing] xl 위에서 투명하게 시작해 화면 아래에서 바탕색이 된다. 터치는 받지 않아 뒤 카드가 그대로 스크롤된다. */
@Composable
private fun DockFade(
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val screen = LearnRunTheme.colors.screen
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(height + LearnRunTheme.spacing.xl)
                .background(Brush.verticalGradient(listOf(screen.copy(alpha = 0f), screen)))
                .testTag(RunScreenTags.DOCK_BACKDROP),
    )
}

/** 아래 조작 독: 코칭 음소거, 메트로놈 켜기·끄기, 일시정지·다시 달리기, 길게 눌러 종료. */
@Composable
private fun ControlDock(
    snapshot: RunSessionSnapshot,
    coachingMuted: Boolean,
    onCoachingMuted: (Boolean) -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    onSetMetronome: (Boolean) -> Unit,
    modifier: Modifier,
    showFinish: Boolean = true,
) {
    LearnRunControlDock(modifier = modifier) {
        LearnRunControlToggle(
            checked = coachingMuted,
            onCheckedChange = onCoachingMuted,
            icon = if (coachingMuted) DesignR.drawable.ic_lucide_volume_x else DesignR.drawable.ic_lucide_volume_2,
            contentDescription = stringResource(if (coachingMuted) R.string.run_coaching_unmute else R.string.run_coaching_mute),
            checkedTone = LearnRunControlTone.MUTED,
            modifier = Modifier.testTag(RunScreenTags.COACHING_MUTE),
        )
        MetronomeToggle(snapshot.metronome, onSetMetronome)
        if (snapshot.state == RunSessionState.PAUSED) {
            LearnRunPlayButton(
                playing = false,
                contentDescription = stringResource(R.string.run_resume),
                onClick = onResume,
                modifier = Modifier.testTag(RunScreenTags.PAUSE),
            )
        } else {
            LearnRunPlayButton(
                playing = true,
                contentDescription = stringResource(R.string.run_pause),
                onClick = onPause,
                enabled = snapshot.state == RunSessionState.RUNNING,
                modifier = Modifier.testTag(RunScreenTags.PAUSE),
            )
        }
        // 측정은 assessmentSlot 안의 전용 버튼으로 끝낸다.
        if (showFinish) {
            LearnRunHoldButton(
                icon = DesignR.drawable.ic_lucide_square,
                contentDescription = stringResource(R.string.run_finish_hold),
                holdMillis = TrackingTokens.FINISH_HOLD_MS,
                onHoldComplete = onFinish,
                enabled = snapshot.state != RunSessionState.FINISHING,
                releaseHint = stringResource(R.string.run_finish_hold_hint),
                modifier = Modifier.testTag(RunScreenTags.FINISH),
            )
        }
    }
}

/** 메트로놈 키. 켜져 있으면 흰 키, 꺼 두면 빨간 키에 빗금 아이콘으로 꺼진 것을 눈에 띄게 한다. */
@Composable
private fun MetronomeToggle(
    metronome: MetronomeView,
    onSet: (Boolean) -> Unit,
) {
    LearnRunControlToggle(
        checked = !metronome.enabled,
        onCheckedChange = { off -> onSet(!off) },
        icon = if (metronome.enabled) DesignR.drawable.ic_lucide_metronome else DesignR.drawable.ic_lucide_metronome_off,
        contentDescription =
            stringResource(
                if (metronome.enabled) R.string.metronome_turn_off_description else R.string.metronome_turn_on_description,
                metronome.targetSpm,
            ),
        checkedTone = LearnRunControlTone.MUTED,
        modifier = Modifier.testTag(RunScreenTags.METRONOME),
    )
}

@Composable
private fun NoticeCard(
    notice: RunNotice,
    onDismiss: () -> Unit,
) {
    val text =
        when (notice) {
            RunNotice.NOTIFICATION_OFF -> stringResource(R.string.run_notice_notification)
            RunNotice.CADENCE_UNAVAILABLE -> stringResource(R.string.run_notice_cadence)
            RunNotice.VOICE_UNAVAILABLE -> stringResource(R.string.run_notice_voice)
            RunNotice.WATCH_START_FAILED -> stringResource(R.string.run_notice_watch_start_failed)
            RunNotice.WATCH_DISCONNECTED -> stringResource(R.string.run_notice_watch_disconnected)
        }
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = spacing.cardPadding, end = spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            Text(
                text = text,
                color = LearnRunTheme.colors.textPrimary,
                style = LearnRunTheme.typography.bodySmall,
                modifier = Modifier.weight(1f).padding(vertical = spacing.md),
            )
            LearnRunTextLink(text = stringResource(R.string.run_notice_close), onClick = onDismiss)
        }
    }
}

internal fun km(meters: Double): String = String.format(Locale.US, "%.2f", meters / 1_000)

/** 1:05:09 또는 09:54. 남은 시간은 초를 올려 0이 되기 전에는 00:00을 보이지 않는다. */
internal fun clock(ms: Long): String {
    val seconds = ceil(ms / 1_000.0).toLong()
    val h = seconds / 3_600
    val m = seconds % 3_600 / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
}

internal fun minutes(ms: Long): Int = (ms / 60_000).toInt()
