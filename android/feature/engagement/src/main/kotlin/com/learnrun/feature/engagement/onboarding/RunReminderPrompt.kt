package com.learnrun.feature.engagement.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunSoftIconTile
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.FirstRunHeading
import com.learnrun.core.designsystem.component.diorama.FirstRunReminderBell
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.engagement.R
import com.learnrun.feature.engagement.settings.ALL_DAYS
import com.learnrun.feature.engagement.settings.ReminderDayChips
import com.learnrun.feature.engagement.settings.ReminderEveryDayChip
import com.learnrun.feature.engagement.settings.ReminderTimeButton
import com.learnrun.feature.engagement.settings.ReminderTimeSheet
import com.learnrun.feature.engagement.settings.formatReminderTime
import com.learnrun.core.designsystem.R as DesignR

object RunReminderPromptTestTags {
    const val TOGGLE = "engagement_prompt_toggle"
    const val TIME = "engagement_prompt_time"
    const val EVERY_DAY = "engagement_prompt_every_day"
    const val NEXT = "engagement_prompt_next"
    const val SKIP = "engagement_prompt_skip"

    fun day(day: Int) = "engagement_prompt_day_$day"
}

/**
 * 002 온보딩 마지막 단계에 들어가는 달리기 알림 안내(012 FR-020, 시안 210:2). 제목은 spec 문구 "달리기 알림을 받을까요?"다.
 * 002는 이 composable을 알림 slot에 넣고 [onDone]·[onSkip]에서 온보딩을 끝낸다. 진행 표시·뒤로·디오라마는 002 화면 틀이 그린다.
 * 002가 화면 틀 [frame]을 넘기면 "다음"·"건너뛰기"를 틀의 아래 버튼 칸에, 제목과 카드를 내용 칸에 넣고 알림 장면에 고른 시각 말풍선을 띄운다.
 * [frame]이 없으면(012 단독 화면) 틀 없이 그린다.
 */
@Composable
fun RunReminderPrompt(
    viewModel: RunReminderPromptViewModel,
    onDone: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    requestNotificationPermission: ((Boolean) -> Unit) -> Unit = rememberNotificationPermissionRequest(),
    frame: (@Composable (actions: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) -> Unit)? = null,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    if (frame != null) {
        frame(
            {
                RunReminderPromptActions(
                    saving = state.saving,
                    onNext = { viewModel.next(requestNotificationPermission, onDone, onSkip) },
                    onSkip = onSkip,
                )
            },
        ) {
            FirstRunReminderBell(text = formatReminderTime(state.time), modifier = modifier) {
                RunReminderPromptForm(
                    state = state,
                    onEnabledChange = viewModel::setEnabled,
                    onTimeClick = { pickingTime = true },
                    onDayToggle = viewModel::toggleDay,
                    onEveryDay = viewModel::selectEveryDay,
                    alignToDesign = false,
                )
            }
        }
    } else {
        RunReminderPromptStandalone(
            state = state,
            onTimeClick = { pickingTime = true },
            viewModel = viewModel,
            onNext = { viewModel.next(requestNotificationPermission, onDone, onSkip) },
            onSkip = onSkip,
            modifier = modifier,
        )
    }
    if (pickingTime) {
        ReminderTimeSheet(
            initial = state.time,
            onConfirm = {
                pickingTime = false
                viewModel.setTime(it)
            },
            onDismiss = { pickingTime = false },
        )
    }
}

/** 002 화면 틀 없이 그리는 알림 안내. 내용은 스크롤하고 "다음"·"건너뛰기"는 화면 아래에 둔다. */
@Composable
private fun RunReminderPromptStandalone(
    state: RunReminderPromptUiState,
    onTimeClick: () -> Unit,
    viewModel: RunReminderPromptViewModel,
    onNext: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LearnRunTheme.spacing
    Column(modifier.fillMaxSize()) {
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = spacing.screenHorizontal, vertical = spacing.lg),
        ) {
            RunReminderPromptForm(
                state = state,
                onEnabledChange = viewModel::setEnabled,
                onTimeClick = onTimeClick,
                onDayToggle = viewModel::toggleDay,
                onEveryDay = viewModel::selectEveryDay,
            )
        }
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = spacing.xl, end = spacing.xl, bottom = spacing.xl),
            verticalArrangement = Arrangement.spacedBy(spacing.xxs),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RunReminderPromptActions(saving = state.saving, onNext = onNext, onSkip = onSkip)
        }
    }
}

/**
 * 알림 안내의 제목과 입력 카드. 002 화면 틀(첫 실행 틀)의 내용 칸에 그대로 넣을 수 있게 상태만 받는다.
 * [alignToDesign]이면 틀 없이 그릴 때 제목과 카드를 시안 자리까지 내린다. 002 화면 틀 안에서는 디오라마 바로 아래에서 시작한다.
 * 요일을 고르지 않았으면 카드 아래에 주의 띠를 붙이고, 그대로 켜고 "다음"을 누르면([RunReminderPromptUiState.daysRequired]) 요일 키를 강조한다.
 */
@Composable
fun RunReminderPromptForm(
    state: RunReminderPromptUiState,
    onEnabledChange: (Boolean) -> Unit,
    onTimeClick: () -> Unit,
    onDayToggle: (Int) -> Unit,
    onEveryDay: () -> Unit,
    modifier: Modifier = Modifier,
    alignToDesign: Boolean = true,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.lg)) {
        FirstRunHeading(
            title = stringResource(R.string.engagement_prompt_title),
            message = stringResource(R.string.engagement_prompt_body),
            titleStyle = LearnRunTheme.typography.headlineLarge,
            // 시안 설명은 14sp다. 본문 굵기에 label 크기를 쓴다.
            messageStyle = LearnRunTheme.typography.body.copy(fontSize = LearnRunTheme.typography.label.fontSize),
            // spec 제목은 한 줄이라 시안 두 줄 제목의 둘째 줄 자리에 오도록 위를 비운다.
            modifier = if (alignToDesign) Modifier.padding(top = spacing.xxl + spacing.sm) else Modifier,
        )
        LearnRunCard(
            // 남은 첫째 줄 높이만큼 카드를 내려 시안 카드 자리에 맞춘다.
            Modifier.fillMaxWidth().then(if (alignToDesign) Modifier.padding(top = spacing.sm) else Modifier),
            contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, top = spacing.xs, bottom = spacing.md),
        ) {
            val switchLabel = stringResource(R.string.engagement_reminder_title)
            PromptRow(DesignR.drawable.ic_lucide_bell, switchLabel) {
                LearnRunSwitch(
                    checked = state.enabled,
                    onCheckedChange = onEnabledChange,
                    modifier = Modifier.semantics { contentDescription = switchLabel }.testTag(RunReminderPromptTestTags.TOGGLE),
                )
            }
            HorizontalDivider(color = colors.line)
            PromptRow(DesignR.drawable.ic_lucide_alarm_clock, stringResource(R.string.engagement_prompt_time)) {
                ReminderTimeButton(state.time, onTimeClick, Modifier.testTag(RunReminderPromptTestTags.TIME), large = false)
            }
            HorizontalDivider(color = colors.line)
            Row(Modifier.padding(top = spacing.section), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.engagement_prompt_days),
                    style = LearnRunTheme.typography.title,
                    color = colors.textPrimary,
                    modifier = Modifier.weight(1f),
                )
                ReminderEveryDayChip(
                    selected = state.days == ALL_DAYS,
                    onClick = onEveryDay,
                    modifier = Modifier.testTag(RunReminderPromptTestTags.EVERY_DAY),
                )
            }
            ReminderDayChips(
                days = state.days,
                onDayToggle = onDayToggle,
                dayTag = RunReminderPromptTestTags::day,
                error = state.daysRequired,
                modifier = Modifier.padding(top = spacing.md),
            )
            // 요일을 고르기 전에도 미리 알려 둔다(시안 210:2). 요일 없이 "다음"을 누르면 요일 키에 주의 테두리가 더해진다.
            if (state.days.isEmpty() || state.daysRequired) {
                WarningBand(stringResource(R.string.engagement_reminder_days_required), Modifier.padding(top = spacing.md))
            }
        }
        if (state.saveFailed) {
            Text(
                text = stringResource(R.string.engagement_reminder_save_failed),
                style = LearnRunTheme.typography.bodySmall,
                color = colors.cautionText,
                modifier = Modifier.padding(horizontal = spacing.sm),
            )
        }
    }
}

/** "다음" 키캡과 "건너뛰기" 링크. 002 화면 틀의 아래 버튼 칸에 넣는다. 저장 중에는 "다음"을 잠근다. */
@Composable
fun RunReminderPromptActions(
    saving: Boolean,
    onNext: () -> Unit,
    onSkip: () -> Unit,
) {
    // 시안은 건너뛰기 링크를 화면 아래 가장자리에 붙여 둔다. 자리는 그대로 두고 그리는 위치만 내린다.
    val drop = Modifier.offset(y = LearnRunTheme.spacing.lg)
    LearnRunKeycapButton(
        text = stringResource(R.string.engagement_prompt_next),
        onClick = onNext,
        enabled = !saving,
        modifier = drop.testTag(RunReminderPromptTestTags.NEXT),
    )
    LearnRunTextLink(
        text = stringResource(R.string.engagement_prompt_skip),
        onClick = onSkip,
        color = LearnRunTheme.colors.textSecondary,
        modifier = drop.testTag(RunReminderPromptTestTags.SKIP),
    )
}

/** 카드 한 줄: 옅은 아이콘 타일, 이름, 오른쪽 조작. */
@Composable
private fun PromptRow(
    @DrawableRes icon: Int,
    label: String,
    trailing: @Composable () -> Unit,
) {
    val colors = LearnRunTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = LearnRunTheme.sizes.settingsRow),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LearnRunSoftIconTile(icon = icon, background = colors.surfaceTint, lip = colors.cardLip, tint = colors.primaryText)
        Text(text = label, style = LearnRunTheme.typography.title, color = colors.textPrimary, modifier = Modifier.weight(1f))
        trailing()
    }
}

/** 주의 띠. 아래에 주의 색 lip을 깐다. */
@Composable
private fun WarningBand(
    text: String,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.segmentOption
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.warningLip)
                .padding(bottom = LearnRunTheme.elevation.option.lip)
                .clip(shape)
                .background(colors.warningBackground)
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(DesignR.drawable.ic_lucide_info),
            contentDescription = null,
            tint = colors.warningText,
            modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
        )
        Text(text = text, style = LearnRunTheme.typography.labelSmall, color = colors.warningText)
    }
}

/** API 33 이상이면 `POST_NOTIFICATIONS`를 묻고, 그 아래는 묻지 않고 허용으로 넘긴다. */
@Composable
private fun rememberNotificationPermissionRequest(): ((Boolean) -> Unit) -> Unit {
    var pending by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            pending?.invoke(granted)
            pending = null
        }
    return remember(launcher) {
        { onResult ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pending = onResult
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                onResult(true)
            }
        }
    }
}
