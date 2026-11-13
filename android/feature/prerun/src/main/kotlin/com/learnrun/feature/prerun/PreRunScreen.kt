package com.learnrun.feature.prerun

import android.content.pm.ApplicationInfo
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.LearnRunTagTone
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.prerun.PreRunValidator
import com.learnrun.core.domain.prerun.model.PermissionCardKind
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.feature.prerun.section.CheckInSection
import com.learnrun.feature.prerun.section.GpsStartBar
import com.learnrun.feature.prerun.section.PreRunHeader
import com.learnrun.feature.prerun.section.PreRunMapCard
import com.learnrun.feature.prerun.section.PreRunMapSlot
import com.learnrun.feature.prerun.section.RunModeSummary
import com.learnrun.feature.prerun.section.TodayRunCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object PreRunTestTags {
    const val SCREEN = "prerun_screen"
    const val PHONE_POSITION_REQUIRED = "prerun_phone_position_required"
    const val BLOCKED_START = "prerun_blocked_start"
    const val LOADING = "prerun_loading"
    const val ASSESSMENT_GUIDE = "prerun_assessment_guide"
    const val MAP = "prerun_section_map"
    const val TODAY_RUN = "prerun_section_today_run"
    const val CHECK_IN = "prerun_section_check_in"
    const val RUN_MODE = "prerun_section_run_mode"
    const val PRIMARY_ACTION = "prerun_primary_action"
}

/**
 * 시작 화면(T012, 시안 218:2·219:2). 배치: 헤더(목표·페이스) → 지도(날씨·GPS) → 오늘의 달리기 → 오늘 몸 상태 → 달리기 방식 → 하단 시작 버튼.
 * 측정 모드는 맨 위에 003 안내 카드를 두고 오늘의 달리기·몸 상태를 빼며(FR-002·FR-005), REDIRECT 모드는 app이 다른 화면으로 보낸다.
 */
@Composable
fun PreRunScreen(
    state: PreRunState?,
    slots: PreRunSlots,
    onSelectionChange: (RunSelection) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onPrimaryAction: () -> Unit = {},
    onPain: (Boolean) -> Unit = {},
    onPainArea: (PainArea) -> Unit = {},
    onFatigue: (Int) -> Unit = {},
    checkInAdvance: Long = 0,
    gpsJumpNotice: Boolean = false,
    onPermission: (PermissionCardKind) -> Unit = {},
    onToggleRunMode: () -> Unit = {},
    onRunMode: (RunMode) -> Unit = {},
    onPhonePosition: (PhonePosition) -> Unit = {},
    onWatchSettings: () -> Unit = {},
    watchSent: Boolean = false,
    mapLocation: LocationFix? = null,
    onHome: () -> Unit = onBack,
) {
    val spacing = LearnRunTheme.spacing
    val runMode = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    // 휴대폰 위치 때문에 잠긴 시작 키를 누른 횟수. 누를 때마다 이유를 잠깐 보이고 위치 선택으로 옮긴다(S15P31E104-586).
    var blockedStarts by remember { mutableIntStateOf(0) }
    var phonePositionHint by remember { mutableStateOf(false) }
    LaunchedEffect(blockedStarts) {
        if (blockedStarts == 0) return@LaunchedEffect
        phonePositionHint = true
        delay(PHONE_POSITION_HINT_MS)
        phonePositionHint = false
    }
    val context = LocalContext.current
    val debuggable = remember(context) { context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 }
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(LearnRunTheme.colors.screen)
                .testTag(PreRunTestTags.SCREEN),
    ) {
        PreRunHeader(state, onBack)
        val content = Modifier.padding(horizontal = spacing.screenHorizontal)
        if (state == null) {
            Text(
                text = stringResource(R.string.prerun_loading),
                style = LearnRunTheme.typography.body,
                color = LearnRunTheme.colors.textSecondary,
                modifier = content.padding(top = spacing.section).testTag(PreRunTestTags.LOADING),
            )
            return@Column
        }
        if (state.screenMode != PreRunScreenMode.STAGE && state.screenMode != PreRunScreenMode.ASSESSMENT) return@Column
        LaunchedEffect(checkInAdvance) {
            if (checkInAdvance > 0) runMode.bringIntoView()
        }
        state.error?.let { error ->
            Text(
                preRunErrorMessage(error, showCode = debuggable),
                content.padding(top = spacing.md).testTag("prerun_error"),
                color = LearnRunTheme.colors.cautionText,
                style = LearnRunTheme.typography.labelSmall,
            )
        }
        // 헤더는 고정하고 내용만 스크롤한다. 헤더 바로 아래에 바탕색에서 투명으로 가는 띠를 올려 스크롤되는 내용이 헤더 밑으로
        // 자연스럽게 사라지게 한다. GPS 상태와 시작 키는 내용 맨 끝에서 함께 스크롤한다(2026-11-06, 하단 고정 해제).
        Box(Modifier.weight(1f)) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .then(content)
                        .padding(top = spacing.section + spacing.sm, bottom = spacing.section),
                verticalArrangement = Arrangement.spacedBy(spacing.section),
            ) {
                ScrollContent(
                    state,
                    slots,
                    mapLocation,
                    onSelectionChange,
                    onPain,
                    onPainArea,
                    onFatigue,
                    runMode,
                    onToggleRunMode,
                    onRunMode,
                    onPhonePosition,
                    onWatchSettings,
                )
                GpsStartBar(
                    state.gps,
                    state.primaryAction,
                    gpsJumpNotice,
                    onPrimaryAction,
                    onPermission,
                    waitingForWatchStart = state.waitingForWatchStart,
                    watchSent = watchSent,
                    onLeave = onHome,
                    needsPhonePosition = state.runModeSummary?.let { it.mode == RunMode.PHONE && it.phonePosition == null } == true,
                    showPhonePositionHint = phonePositionHint,
                    onBlockedStart = {
                        blockedStarts += 1
                        scope.launch { runMode.bringIntoView() }
                    },
                    contentPadding = PaddingValues(vertical = spacing.lg),
                )
            }
            val screen = LearnRunTheme.colors.screen
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(spacing.xl)
                    .background(Brush.verticalGradient(listOf(screen, screen.copy(alpha = 0f)))),
            )
        }
    }
}

/** 지도·스테이지 정보·몸 상태·러닝 방식 카드. 스크롤되는 본문이고 GPS 상태·시작 키는 호출자가 뒤에 붙인다. */
@Composable
private fun ScrollContent(
    state: PreRunState,
    slots: PreRunSlots,
    mapLocation: LocationFix?,
    onSelectionChange: (RunSelection) -> Unit,
    onPain: (Boolean) -> Unit,
    onPainArea: (PainArea) -> Unit,
    onFatigue: (Int) -> Unit,
    runMode: BringIntoViewRequester,
    onToggleRunMode: () -> Unit,
    onRunMode: (RunMode) -> Unit,
    onPhonePosition: (PhonePosition) -> Unit,
    onWatchSettings: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    val stage = state.screenMode == PreRunScreenMode.STAGE
    state.assessmentPlan?.takeIf { !stage }?.let {
        Column(Modifier.testTag(PreRunTestTags.ASSESSMENT_GUIDE)) { slots.assessmentGuide(it) }
    }
    // 시안은 지도와 첫 카드 사이를 카드 사이보다 조금 넓게(lg) 둔다.
    PreRunMapCard(
        state.weather,
        state.gps,
        Modifier.padding(bottom = spacing.lg - spacing.section).testTag(PreRunTestTags.MAP),
        location = mapLocation,
        map = slots.map,
    )
    if (stage) {
        TodayRunCard(state, Modifier.testTag(PreRunTestTags.TODAY_RUN)) {
            val plan = state.todayPlan
            val selection = state.selection
            if (plan != null && selection != null) slots.selectionPanel(plan, selection, onSelectionChange)
        }
        CheckInSection(state.checkIn, onPain, onPainArea, onFatigue, Modifier.testTag(PreRunTestTags.CHECK_IN))
    }
    Column(Modifier.bringIntoViewRequester(runMode)) {
        val summary = state.runModeSummary
        if (summary == null) {
            LearnRunCard(Modifier.fillMaxWidth().testTag(PreRunTestTags.RUN_MODE)) {
                Text(
                    stringResource(R.string.prerun_section_run_mode),
                    style = LearnRunTheme.typography.title,
                    color = LearnRunTheme.colors.textPrimary,
                )
            }
        } else {
            RunModeSummary(
                summary,
                state.runModeOptions,
                onToggleRunMode,
                onRunMode,
                onPhonePosition,
                onWatchSettings,
                Modifier.testTag(PreRunTestTags.RUN_MODE),
            )
            if (state.watchBatteryLow) {
                LearnRunTag(
                    text = stringResource(R.string.prerun_watch_battery_low),
                    tone = LearnRunTagTone.WARNING,
                    modifier = Modifier.padding(top = spacing.sm),
                )
            }
        }
    }
}

/** [showCode]면(debug 빌드) 매핑하지 않은 오류의 기본 문구 뒤에 오류 종류와 코드를 붙여 원인을 바로 볼 수 있게 한다(S15P31E104-342). */
internal fun preRunErrorMessage(
    error: DomainError,
    showCode: Boolean,
): String {
    val validation = error as? DomainError.Validation
    return when {
        validation?.code == PreRunValidator.CHECK_IN_EXPIRED -> {
            "체크인 시간이 지났어요. 다시 확인해 주세요"
        }

        validation?.field == "pain" -> {
            "통증 여부를 골라 주세요"
        }

        validation?.field == "fatigue" -> {
            "피로도를 골라 주세요"
        }

        validation?.code in setOf("SELECTION_STALE", "CHALLENGE_UNAVAILABLE", "STAGE_NOT_READY") -> {
            "러닝 계획이 바뀌었어요. 최신 목표를 확인한 뒤 다시 시작해 주세요"
        }

        validation?.code in setOf("FOREGROUND_START_FAILED", "LOCATION_REGISTRATION_FAILED") -> {
            "러닝을 시작하지 못했어요. 다시 시도해 주세요"
        }

        validation?.code == "NOT_ALLOWED" && validation.field == "policy" -> {
            "이 러닝의 시작 기능이 아직 준비되지 않았어요"
        }

        error == DomainError.Offline -> {
            "연결을 확인한 뒤 다시 시도해 주세요"
        }

        else -> {
            "준비 정보를 확인하지 못했어요. 잠시 후 다시 시도해 주세요" + if (showCode) " (${error.debugCode()})" else ""
        }
    }
}

private fun DomainError.debugCode(): String =
    when (this) {
        is DomainError.Validation -> "VALIDATION $code" + (field?.let { " · $it" } ?: "")
        is DomainError.Conflict -> "CONFLICT $code"
        is DomainError.ConsentRequired -> "CONSENT_REQUIRED $kind"
        is DomainError.Unavailable -> "UNAVAILABLE"
        DomainError.Offline -> "OFFLINE"
        DomainError.Unauthenticated -> "UNAUTHENTICATED"
    }

/** 잠긴 시작 키를 눌렀을 때 휴대폰 위치 안내를 보이는 시간. */
private const val PHONE_POSITION_HINT_MS = 3_000L
