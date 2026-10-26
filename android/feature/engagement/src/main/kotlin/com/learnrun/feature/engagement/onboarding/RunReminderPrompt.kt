package com.learnrun.feature.engagement.onboarding

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunPrimaryButton
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.LearnRunToggle
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.engagement.R
import com.learnrun.feature.engagement.settings.ALL_DAYS
import com.learnrun.feature.engagement.settings.ReminderDayChips
import com.learnrun.feature.engagement.settings.ReminderEveryDayChip
import com.learnrun.feature.engagement.settings.ReminderTimeButton
import com.learnrun.feature.engagement.settings.ReminderTimePickerDialog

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
 * 002는 이 composable을 알림 slot에 넣고 [onDone]·[onSkip]에서 온보딩을 끝낸다. 진행 표시·뒤로는 002 화면 틀이 그린다.
 */
@Composable
fun RunReminderPrompt(
    viewModel: RunReminderPromptViewModel,
    onDone: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    requestNotificationPermission: ((Boolean) -> Unit) -> Unit = rememberNotificationPermissionRequest(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(LearnRunTheme.colors.screen)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = LearnRunTheme.spacing.screenHorizontal, vertical = LearnRunTheme.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.section),
    ) {
        Text(
            text = stringResource(R.string.engagement_prompt_title),
            style = LearnRunTheme.typography.display,
            color = LearnRunTheme.colors.textPrimary,
        )
        Text(
            text = stringResource(R.string.engagement_prompt_body),
            style = LearnRunTheme.typography.body,
            color = LearnRunTheme.colors.textSecondary,
        )
        LearnRunCard {
            LearnRunToggle(
                label = stringResource(R.string.engagement_reminder_title),
                checked = state.enabled,
                onCheckedChange = viewModel::setEnabled,
                modifier = Modifier.testTag(RunReminderPromptTestTags.TOGGLE),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.engagement_prompt_time),
                    style = LearnRunTheme.typography.label,
                    color = LearnRunTheme.colors.textPrimary,
                )
                ReminderTimeButton(state.time, { pickingTime = true }, Modifier.testTag(RunReminderPromptTestTags.TIME))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.engagement_prompt_days),
                    style = LearnRunTheme.typography.label,
                    color = LearnRunTheme.colors.textPrimary,
                )
                ReminderEveryDayChip(
                    selected = state.days == ALL_DAYS,
                    onClick = viewModel::selectEveryDay,
                    modifier = Modifier.testTag(RunReminderPromptTestTags.EVERY_DAY),
                )
            }
            ReminderDayChips(days = state.days, onDayToggle = viewModel::toggleDay, dayTag = RunReminderPromptTestTags::day)
            if (state.daysRequired) {
                Text(
                    text = stringResource(R.string.engagement_reminder_days_required),
                    style = LearnRunTheme.typography.bodySmall,
                    color = LearnRunTheme.colors.cautionText,
                )
            }
        }
        if (state.saveFailed) {
            Text(
                text = stringResource(R.string.engagement_reminder_save_failed),
                style = LearnRunTheme.typography.bodySmall,
                color = LearnRunTheme.colors.cautionText,
            )
        }
        LearnRunPrimaryButton(
            text = stringResource(R.string.engagement_prompt_next),
            onClick = { viewModel.next(requestNotificationPermission, onDone, onSkip) },
            enabled = !state.saving,
            modifier = Modifier.fillMaxWidth().testTag(RunReminderPromptTestTags.NEXT),
        )
        LearnRunTextButton(
            text = stringResource(R.string.engagement_prompt_skip),
            onClick = onSkip,
            modifier = Modifier.align(Alignment.CenterHorizontally).testTag(RunReminderPromptTestTags.SKIP),
        )
    }
    if (pickingTime) {
        ReminderTimePickerDialog(
            initial = state.time,
            onConfirm = {
                pickingTime = false
                viewModel.setTime(it)
            },
            onDismiss = { pickingTime = false },
        )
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
