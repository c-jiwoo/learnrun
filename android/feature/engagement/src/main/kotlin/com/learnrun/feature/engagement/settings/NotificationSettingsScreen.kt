package com.learnrun.feature.engagement.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunSecondaryButton
import com.learnrun.core.designsystem.component.LearnRunTextButton
import com.learnrun.core.designsystem.component.LearnRunToggle
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.engagement.ReminderBlockedReason
import com.learnrun.core.domain.engagement.ReminderPreview
import com.learnrun.feature.engagement.R
import java.time.LocalTime
import java.time.ZonedDateTime

object NotificationSettingsTestTags {
    const val TOGGLE = "engagement_reminder_toggle"
    const val TIME = "engagement_reminder_time"
    const val EVERY_DAY = "engagement_reminder_every_day"
    const val NEXT = "engagement_reminder_next"
    const val PREVIEW = "engagement_reminder_preview"
    const val PERMISSION_BANNER = "engagement_reminder_permission_banner"
    const val EXACT = "engagement_reminder_exact"

    fun day(day: Int) = "engagement_reminder_day_$day"
}

/**
 * 알림 설정 화면 상태. [time]은 저장 전에도 선택기에 보이는 값이고 초깃값은 07:00이다(FR-020).
 * [daysRequired]는 요일 없이 켜려 했을 때 안내다(FR-021).
 */
data class NotificationSettingsUiState(
    val enabled: Boolean,
    val time: LocalTime,
    val days: Set<Int>,
    val nextAt: ZonedDateTime?,
    val blockedReason: ReminderBlockedReason?,
    val exactAllowed: Boolean,
    val preview: ReminderPreview?,
    val daysRequired: Boolean,
    val saveFailed: Boolean = false,
) {
    companion object {
        val DEFAULT_TIME: LocalTime = LocalTime.of(7, 0)

        fun initial() =
            NotificationSettingsUiState(
                enabled = false,
                time = DEFAULT_TIME,
                days = emptySet(),
                nextAt = null,
                blockedReason = null,
                exactAllowed = true,
                preview = null,
                daysRequired = false,
            )
    }
}

/**
 * 설정 > 달리기 알림(012 FR-017·FR-020·FR-021·FR-026, 시안 182~185:2). 바꿀 때마다 바로 저장한다.
 * 알림 기기는 저장한 기기라 기기를 고르는 UI는 두지 않는다. 시안의 알람 시계 그림은 에셋이 없어 넣지 않았다.
 */
@Composable
fun NotificationSettingsScreen(
    state: NotificationSettingsUiState,
    onEnabledChange: (Boolean) -> Unit,
    onTimeClick: () -> Unit,
    onDayToggle: (Int) -> Unit,
    onEveryDay: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .background(LearnRunTheme.colors.screen)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = LearnRunTheme.spacing.screenHorizontal, vertical = LearnRunTheme.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.section),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            IconButton(onClick = onBack) {
                Icon(
                    painter = painterResource(R.drawable.ic_engagement_chevron_left),
                    contentDescription = stringResource(R.string.engagement_reminder_back),
                    tint = LearnRunTheme.colors.textStrong,
                    modifier = Modifier.size(LearnRunTheme.sizes.icon),
                )
            }
            Text(
                text = stringResource(R.string.engagement_reminder_title),
                style = LearnRunTheme.typography.headline,
                color = LearnRunTheme.colors.textPrimary,
            )
        }
        if (state.enabled && state.blockedReason == ReminderBlockedReason.NO_PERMISSION) {
            PermissionBanner(onOpenNotificationSettings)
        }
        LearnRunCard {
            LearnRunToggle(
                label = stringResource(R.string.engagement_reminder_title),
                checked = state.enabled,
                onCheckedChange = onEnabledChange,
                modifier = Modifier.testTag(NotificationSettingsTestTags.TOGGLE),
            )
            StatusLines(state)
            if (state.enabled && !state.exactAllowed && state.nextAt != null) {
                Text(
                    text = stringResource(R.string.engagement_reminder_inexact),
                    style = LearnRunTheme.typography.bodySmall,
                    color = LearnRunTheme.colors.textSecondary,
                )
                LearnRunTextButton(
                    text = stringResource(R.string.engagement_reminder_exact_action),
                    onClick = onOpenExactAlarmSettings,
                    modifier = Modifier.testTag(NotificationSettingsTestTags.EXACT),
                )
            }
        }
        LearnRunCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
                    Text(
                        text = stringResource(R.string.engagement_reminder_time_title),
                        style = LearnRunTheme.typography.title,
                        color = LearnRunTheme.colors.textPrimary,
                    )
                    Text(
                        text = stringResource(R.string.engagement_reminder_time_hint),
                        style = LearnRunTheme.typography.caption,
                        color = LearnRunTheme.colors.textSecondary,
                    )
                }
                ReminderTimeButton(state.time, onTimeClick, Modifier.testTag(NotificationSettingsTestTags.TIME))
            }
        }
        LearnRunCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.engagement_reminder_days_title),
                    style = LearnRunTheme.typography.title,
                    color = LearnRunTheme.colors.textPrimary,
                )
                ReminderEveryDayChip(
                    selected = state.days == ALL_DAYS,
                    onClick = onEveryDay,
                    modifier = Modifier.testTag(NotificationSettingsTestTags.EVERY_DAY),
                )
            }
            ReminderDayChips(days = state.days, onDayToggle = onDayToggle, dayTag = NotificationSettingsTestTags::day)
        }
        if (state.enabled) state.preview?.let { PreviewCard(it) }
    }
}

@Composable
private fun StatusLines(state: NotificationSettingsUiState) {
    val next = state.nextAt
    when {
        state.daysRequired -> {
            StatusText(stringResource(R.string.engagement_reminder_days_required), LearnRunTheme.colors.cautionText)
        }

        !state.enabled -> {
            StatusText(stringResource(R.string.engagement_reminder_off), LearnRunTheme.colors.textSecondary)
        }

        else -> {
            blockedText(state.blockedReason)?.let { StatusText(stringResource(it), LearnRunTheme.colors.cautionText) }
            if (next != null) {
                Text(
                    text = stringResource(R.string.engagement_reminder_next, formatNextReminder(next)),
                    style = LearnRunTheme.typography.label,
                    color = LearnRunTheme.colors.primaryText,
                    modifier = Modifier.testTag(NotificationSettingsTestTags.NEXT),
                )
            }
        }
    }
    if (state.saveFailed) StatusText(stringResource(R.string.engagement_reminder_save_failed), LearnRunTheme.colors.cautionText)
}

private fun blockedText(reason: ReminderBlockedReason?): Int? =
    when (reason) {
        ReminderBlockedReason.NO_PERMISSION -> R.string.engagement_reminder_no_permission
        ReminderBlockedReason.WEEK_DONE -> R.string.engagement_reminder_week_done
        ReminderBlockedReason.NO_STAGE -> R.string.engagement_reminder_no_stage
        ReminderBlockedReason.NOT_NOTIFICATION_DEVICE -> R.string.engagement_reminder_other_device
        ReminderBlockedReason.NO_DAYS -> R.string.engagement_reminder_days_required
        ReminderBlockedReason.DISABLED, null -> null
    }

@Composable
private fun StatusText(
    text: String,
    color: Color,
) {
    Text(text = text, style = LearnRunTheme.typography.bodySmall, color = color)
}

@Composable
private fun PermissionBanner(onOpenNotificationSettings: () -> Unit) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(LearnRunTheme.colors.warningBackground, LearnRunTheme.shapes.card)
                .padding(LearnRunTheme.spacing.cardPadding)
                .testTag(NotificationSettingsTestTags.PERMISSION_BANNER),
        verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            Icon(
                painter = painterResource(R.drawable.ic_engagement_bell_off),
                contentDescription = null,
                tint = LearnRunTheme.colors.warningText,
                modifier = Modifier.size(LearnRunTheme.sizes.icon),
            )
            Text(
                text = stringResource(R.string.engagement_reminder_permission_title),
                style = LearnRunTheme.typography.label,
                color = LearnRunTheme.colors.warningText,
            )
        }
        Text(
            text = stringResource(R.string.engagement_reminder_permission_body),
            style = LearnRunTheme.typography.bodySmall,
            color = LearnRunTheme.colors.warningText,
        )
        LearnRunSecondaryButton(
            text = stringResource(R.string.engagement_reminder_permission_action),
            onClick = onOpenNotificationSettings,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** "이렇게 와요" 미리보기(FR-021, 시안 183:2). 알림 한 덩어리로 두고 돌아보기용 버튼은 없다(FR-018). */
@Composable
private fun PreviewCard(preview: ReminderPreview) {
    LearnRunCard(modifier = Modifier.testTag(NotificationSettingsTestTags.PREVIEW)) {
        Text(
            text = stringResource(R.string.engagement_reminder_preview_title, formatPreviewDate(preview.fireDate)),
            style = LearnRunTheme.typography.label,
            color = LearnRunTheme.colors.textSecondary,
        )
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(LearnRunTheme.colors.surface, LearnRunTheme.shapes.inset)
                    .padding(LearnRunTheme.spacing.md),
            verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = stringResource(R.string.engagement_reminder_app_name),
                    style = LearnRunTheme.typography.caption,
                    color = LearnRunTheme.colors.textSecondary,
                )
                Text(
                    text = formatReminderTime(preview.fireTime),
                    style = LearnRunTheme.typography.caption,
                    color = LearnRunTheme.colors.textSecondary,
                )
            }
            Text(text = preview.title, style = LearnRunTheme.typography.label, color = LearnRunTheme.colors.textPrimary)
            preview.body?.let {
                Text(text = it, style = LearnRunTheme.typography.bodySmall, color = LearnRunTheme.colors.textSecondary)
            }
        }
    }
}
