package com.learnrun.feature.prerun

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.prerun.PainArea
import com.learnrun.core.domain.prerun.PreRunPhrases
import com.learnrun.core.domain.prerun.model.PreRunPrimaryAction
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.feature.prerun.section.CheckInSection
import com.learnrun.feature.prerun.section.RunModeSummary
import com.learnrun.feature.prerun.section.TodayRunCard
import com.learnrun.feature.prerun.section.WeatherSection

object PreRunTestTags {
    const val SCREEN = "prerun_screen"
    const val LOADING = "prerun_loading"
    const val ASSESSMENT_GUIDE = "prerun_assessment_guide"
    const val MAP = "prerun_section_map"
    const val TODAY_RUN = "prerun_section_today_run"
    const val CHECK_IN = "prerun_section_check_in"
    const val RUN_MODE = "prerun_section_run_mode"
    const val PRIMARY_ACTION = "prerun_primary_action"
}

/**
 * 시작 화면 뼈대(T012). 섹션 배치는 시안 218:2·219:2를 따른다: 지도(날씨·GPS) → 오늘의 달리기 → 오늘 몸 상태 → 달리기 방식 → 하단 시작 버튼.
 * 측정 모드는 맨 위에 003 안내 카드를 두고 오늘의 달리기·몸 상태를 빼며(FR-002·FR-005), REDIRECT 모드는 app이 다른 화면으로 보낸다.
 * 섹션 내용과 카드 모양(`LearnRunCard`)은 각 User Story에서 채운다.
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
    onConfirmCheckIn: () -> Unit = {},
    checkInAdvance: Long = 0,
    onToggleRunMode: () -> Unit = {},
    onRunMode: (RunMode) -> Unit = {},
    onPhonePosition: (PhonePosition) -> Unit = {},
    onWatchSettings: () -> Unit = {},
    watchSent: Boolean = false,
) {
    val spacing = LearnRunTheme.spacing
    val runMode = remember { BringIntoViewRequester() }
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(LearnRunTheme.colors.screen)
                .padding(horizontal = spacing.screenHorizontal)
                .testTag(PreRunTestTags.SCREEN),
        verticalArrangement = Arrangement.spacedBy(spacing.section),
    ) {
        LearnRunTextButton(text = stringResource(R.string.prerun_back), onClick = onBack)
        if (state == null) {
            Text(
                text = stringResource(R.string.prerun_loading),
                style = LearnRunTheme.typography.body,
                color = LearnRunTheme.colors.textSecondary,
                modifier = Modifier.testTag(PreRunTestTags.LOADING),
            )
            return@Column
        }
        if (state.screenMode != PreRunScreenMode.STAGE && state.screenMode != PreRunScreenMode.ASSESSMENT) return@Column
        LaunchedEffect(checkInAdvance) {
            if (checkInAdvance > 0) runMode.bringIntoView()
        }
        state.error?.let { error ->
            val validation = error as? DomainError.Validation
            val message =
                when {
                    validation?.field == "pain" -> {
                        "통증 여부를 골라 주세요"
                    }

                    validation?.field == "fatigue" -> {
                        "피로도를 골라 주세요"
                    }

                    validation?.code in setOf("SELECTION_STALE", "CHALLENGE_UNAVAILABLE", "STAGE_NOT_READY") -> {
                        "달리기 계획이 바뀌었어요. 최신 목표를 확인한 뒤 다시 시작해 주세요"
                    }

                    validation?.code == "FOREGROUND_START_FAILED" -> {
                        "달리기를 시작하지 못했어요. 다시 시도해 주세요"
                    }

                    validation?.code == "NOT_ALLOWED" && validation.field == "policy" -> {
                        "이 달리기의 시작 기능이 아직 준비되지 않았어요"
                    }

                    error == DomainError.Offline -> {
                        "연결을 확인한 뒤 다시 시도해 주세요"
                    }

                    else -> {
                        "준비 정보를 확인하지 못했어요. 잠시 후 다시 시도해 주세요"
                    }
                }
            Text(
                message,
                Modifier.testTag("prerun_error"),
                color = LearnRunTheme.colors.cautionText,
                style = LearnRunTheme.typography.bodySmall,
            )
        }
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(spacing.section),
        ) {
            val stage = state.screenMode == PreRunScreenMode.STAGE
            state.assessmentPlan?.takeIf { !stage }?.let {
                Column(Modifier.testTag(PreRunTestTags.ASSESSMENT_GUIDE)) { slots.assessmentGuide(it) }
            }
            PreRunSection(R.string.prerun_section_map, PreRunTestTags.MAP) { WeatherSection(state.weather) }
            if (stage) {
                TodayRunCard(state, Modifier.testTag(PreRunTestTags.TODAY_RUN)) {
                    val plan = state.todayPlan
                    val selection = state.selection
                    if (plan != null && selection != null) slots.selectionPanel(plan, selection, onSelectionChange)
                    state.intervalPlan?.let { slots.intervalSection(it) }
                }
                CheckInSection(state.checkIn, onPain, onPainArea, onFatigue, onConfirmCheckIn, Modifier.testTag(PreRunTestTags.CHECK_IN))
            }
            Column(Modifier.bringIntoViewRequester(runMode)) {
                val summary = state.runModeSummary
                if (summary == null) {
                    PreRunSection(R.string.prerun_section_run_mode, PreRunTestTags.RUN_MODE)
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
                }
            }
        }
        if (watchSent) {
            Text(
                PreRunPhrases.text(PreRunPhrases.WATCH_START),
                Modifier.testTag("prerun_watch_sent"),
                style = LearnRunTheme.typography.body,
                color = LearnRunTheme.colors.textPrimary,
            )
        }
        PrimaryAction(action = state.primaryAction, onClick = onPrimaryAction)
    }
}

@Composable
private fun PreRunSection(
    title: Int,
    tag: String,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag(tag),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
    ) {
        Text(text = stringResource(title), style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
        content()
    }
}

@Composable
private fun PrimaryAction(
    action: PreRunPrimaryAction,
    onClick: () -> Unit,
) {
    val modifier = Modifier.padding(bottom = LearnRunTheme.spacing.lg).testTag(PreRunTestTags.PRIMARY_ACTION)
    when (action) {
        is PreRunPrimaryAction.Start -> {
            LearnRunPrimaryButton(stringResource(R.string.prerun_start), onClick, modifier, enabled = action.enabled)
        }

        is PreRunPrimaryAction.SendToWatch -> {
            LearnRunPrimaryButton(stringResource(R.string.prerun_send_to_watch), onClick, modifier, enabled = action.enabled)
        }

        // 권한 카드는 US3(T044)에서 만든다. 그 전에는 시작을 막는다는 것만 보여 준다.
        is PreRunPrimaryAction.PermissionCard -> {
            Text(
                text = stringResource(R.string.prerun_permission_required),
                style = LearnRunTheme.typography.body,
                color = LearnRunTheme.colors.textPrimary,
                modifier = modifier,
            )
        }
    }
}
