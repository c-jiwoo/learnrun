package com.learnrun.feature.prerun

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.learnrun.core.designsystem.component.LearnRunAlertDialog
import com.learnrun.core.domain.assessment.model.AssessmentPlan
import com.learnrun.core.domain.interval.IntervalPlan
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.prerun.PreRunPhrases
import com.learnrun.core.domain.prerun.model.PermissionCardKind
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.feature.prerun.section.PreRunMapSlot

/** 시작 화면 진입 경로(prerun-handoff §1). route 문자열은 app 모듈 `LearnRunRoutes`가 갖는다. */
sealed interface PreRunEntry {
    /**
     * 스테이지 홈·알림(012)에서 진입. [challengeTarget]은 홈에서 고른 기록 도전 단계다(004 FR-019).
     * null이면 오늘의 기본 선택(주간 기본 배치)을 쓴다. 시작 화면에서는 기록 도전을 새로 고르지 않는다.
     */
    data class Stage(
        val challengeTarget: Int? = null,
    ) : PreRunEntry

    /** 003 잠금 화면(FIRST)·재측정(REASSESSMENT)에서 진입. */
    data class Assessment(
        val type: MeasurementType,
    ) : PreRunEntry
}

object PreRunRoute {
    fun stage(challengeTarget: Int? = null): PreRunEntry = PreRunEntry.Stage(challengeTarget)

    fun assessment(type: MeasurementType): PreRunEntry = PreRunEntry.Assessment(type)
}

/**
 * 다른 feature 화면 조각을 받는 자리(prerun-handoff §6). feature/prerun은 다른 feature 모듈을 참조하지 않고 app 모듈이 채운다.
 * - [selectionPanel]: 004 `RunSelectionPanel`. 스테이지 모드
 * - [intervalSection]: 007 `IntervalPlanSection`. 선택 종류가 INTERVAL일 때 오늘의 달리기 카드 안에 들어가므로 카드 틀 없이 그린다
 * - [assessmentGuide]: 003 `FirstAssessmentGuideCard`. 측정 모드, 화면 맨 위
 */
data class PreRunSlots(
    val selectionPanel: @Composable (plan: TodayRunPlan, selection: RunSelection, onSelectionChange: (RunSelection) -> Unit) -> Unit,
    val intervalSection: @Composable (plan: IntervalPlan) -> Unit,
    val assessmentGuide: @Composable (plan: AssessmentPlan) -> Unit,
    // 017 US5 출발 전 지도. app이 지금 위치를 카카오맵(못 쓰면 지도 배경 없는 화면)에 그린다. null이면 가상 격자 지도다.
    val map: PreRunMapSlot? = null,
)

/** app 모듈이 등록하는 시작 화면 destination. [viewModel]은 app이 진입 경로와 port로 만들어 넘긴다. */
@Composable
fun PreRunDestination(
    viewModel: PreRunViewModel,
    slots: PreRunSlots,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onPermission: (PermissionCardKind) -> Unit = {},
    onWatchSettings: () -> Unit = {},
    // 워치로 보낸 뒤 "홈으로". 알림으로 들어왔어도 스테이지 홈으로 가도록 app이 뒤로 가기와 따로 넘긴다.
    onHome: () -> Unit = onBack,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(viewModel, lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.collectGps() }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val painNotice by viewModel.painNotice.collectAsStateWithLifecycle()
    val windNotice by viewModel.windNotice.collectAsStateWithLifecycle()
    val checkInAdvance by viewModel.checkInAdvance.collectAsStateWithLifecycle()
    val gpsJumpNotice by viewModel.gpsJumpNotice.collectAsStateWithLifecycle()
    val watchSent by viewModel.watchSent.collectAsStateWithLifecycle()
    val autoPauseEnabled by viewModel.autoPauseEnabled.collectAsStateWithLifecycle()
    val mapLocation by viewModel.mapLocation.collectAsStateWithLifecycle()
    PreRunScreen(
        state = state,
        slots = slots,
        onSelectionChange = viewModel::onSelectionChange,
        onBack = onBack,
        modifier = modifier,
        onPain = viewModel::onPain,
        onPainArea = viewModel::onPainArea,
        onFatigue = viewModel::onFatigue,
        onConfirmCheckIn = viewModel::confirmCheckIn,
        onPrimaryAction = viewModel::start,
        checkInAdvance = checkInAdvance,
        gpsJumpNotice = gpsJumpNotice,
        onPermission = onPermission,
        onToggleRunMode = viewModel::toggleRunMode,
        onRunMode = viewModel::onRunMode,
        onPhonePosition = viewModel::onPhonePosition,
        onAutoPause = viewModel::onAutoPause,
        onWatchSettings = onWatchSettings,
        watchSent = watchSent,
        autoPauseEnabled = autoPauseEnabled,
        mapLocation = mapLocation,
        onHome = onHome,
    )
    if (painNotice) LearnRunAlertDialog("오늘은 가볍게 가요", PreRunPhrases.text(PreRunPhrases.PAIN_NOTICE), "확인", viewModel::dismissPainNotice)
    // 두 안내가 겹치면 통증 안내를 먼저 보여 준다.
    if (windNotice && !painNotice) {
        LearnRunAlertDialog("바람이 강해요", PreRunPhrases.text(PreRunPhrases.STRONG_WIND_NOTICE), "확인", viewModel::dismissWindNotice)
    }
}
