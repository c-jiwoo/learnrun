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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import com.learnrun.core.designsystem.component.enterUp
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
 * 002는 이 composable을 알림 slot에 넣고 [onDone]·[onSkip]에서 온보딩을 끝낸다. 진행 표시·뒤로·디오라마는 002 화면 틀 [frame]이 그린다.
 * "다음"·"건너뛰기"는 틀의 아래 버튼 칸에, 제목은 내용 칸에, 입력 카드는 제목 아래 남는 공간 가운데(가운데 칸)에 넣는다.
 * 알림을 켜면 장면 가로등 옆에 고른 시각 말풍선을 띄운다.
 * [modifier]는 틀(화면 전체)에 붙는다.
 */
@Composable
fun RunReminderPrompt(
    viewModel: RunReminderPromptViewModel,
    onDone: () -> Unit,
    onSkip: () -> Unit,
    frame: @Composable (
        modifier: Modifier,
        actions: @Composable ColumnScope.() -> Unit,
        content: @Composable ColumnScope.() -> Unit,
        centered: @Composable ColumnScope.() -> Unit,
    ) -> Unit,
    modifier: Modifier = Modifier,
    requestNotificationPermission: ((Boolean) -> Unit) -> Unit = rememberNotificationPermissionRequest(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    frame(
        modifier,
        {
            RunReminderPromptActions(
                saving = state.saving,
                onNext = { viewModel.next(requestNotificationPermission, onDone, onSkip) },
                onSkip = onSkip,
            )
        },
        {
            // 꺼져 있을 때는 시각 말풍선을 띄우지 않는다. 켜기 전 기본값(오전 7:00)이 정해진 알림처럼 보이지 않게 한다.
            FirstRunReminderBell(text = if (state.enabled) formatReminderTime(state.time) else null) {
                RunReminderPromptHeading()
            }
        },
    ) {
        RunReminderPromptCard(
            state = state,
            onEnabledChange = viewModel::setEnabled,
            onTimeClick = { pickingTime = true },
            onDayToggle = viewModel::toggleDay,
            onEveryDay = viewModel::selectEveryDay,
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

/** 알림 안내 제목. 002 화면 틀의 내용 칸(디오라마 바로 아래)에 넣는다. 질문 1~3처럼 올라오며 나타난다. */
@Composable
fun RunReminderPromptHeading(modifier: Modifier = Modifier) {
    FirstRunHeading(
        title = stringResource(R.string.engagement_prompt_title),
        titleStyle = LearnRunTheme.typography.headlineLarge,
        modifier = modifier.enterUp(),
    )
}

/**
 * 알림 안내 입력 카드와 저장 실패 안내. 002 화면 틀의 가운데 칸에 그대로 넣을 수 있게 상태만 받는다. 질문 1~3처럼 제목 다음 차례로 올라오며 나타난다.
 * 켠 채 요일 없이 "다음"을 누르면([RunReminderPromptUiState.daysRequired]) 요일 키를 강조하고 카드 아래에 주의 띠를 붙인다.
 */
@Composable
fun RunReminderPromptCard(
    state: RunReminderPromptUiState,
    onEnabledChange: (Boolean) -> Unit,
    onTimeClick: () -> Unit,
    onDayToggle: (Int) -> Unit,
    onEveryDay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.lg)) {
        LearnRunCard(
            Modifier.fillMaxWidth().enterUp(delayMillis = LearnRunTheme.motion.staggerMillis),
            contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, top = spacing.xs, bottom = spacing.md),
        ) {
            val switchLabel = stringResource(R.string.engagement_prompt_switch)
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
            // 안내는 조작했을 때만 띄운다. 처음부터 띠를 두던 시안 210:2와 달리, 켠 채 요일 없이 "다음"을 눌렀을 때만 보인다.
            if (state.daysRequired) {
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

/** "다음" 키캡과 "건너뛰기" 링크. 002 화면 틀의 아래 버튼 칸에 넣어 질문 1~3의 "다음"과 같은 자리에 둔다. 저장 중에는 "다음"을 잠근다. */
@Composable
fun RunReminderPromptActions(
    saving: Boolean,
    onNext: () -> Unit,
    onSkip: () -> Unit,
) {
    LearnRunKeycapButton(
        text = stringResource(R.string.engagement_prompt_next),
        onClick = onNext,
        enabled = !saving,
        modifier = Modifier.testTag(RunReminderPromptTestTags.NEXT),
    )
    LearnRunTextLink(
        text = stringResource(R.string.engagement_prompt_skip),
        onClick = onSkip,
        color = LearnRunTheme.colors.textSecondary,
        modifier = Modifier.testTag(RunReminderPromptTestTags.SKIP),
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
