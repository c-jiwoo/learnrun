package com.learnrun.feature.engagement.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunCautionButton
import com.learnrun.core.designsystem.component.LearnRunSettingsNote
import com.learnrun.core.designsystem.component.LearnRunSettingsPage
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.component.LearnRunTextLink
import com.learnrun.core.designsystem.component.diorama.SettingsObjectKind
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.engagement.ReminderBlockedReason
import com.learnrun.core.domain.engagement.ReminderPreview
import com.learnrun.feature.engagement.R
import java.time.LocalTime
import java.time.ZonedDateTime
import com.learnrun.core.designsystem.R as DesignR

object NotificationSettingsTestTags {
    const val TOGGLE = "engagement_reminder_toggle"
    const val DAYS = "engagement_reminder_days"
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
 * [activationPending]이면 선택은 저장 중이고, route는 다음 예정·미리보기가 준비될 때까지 꺼짐 화면을 유지한다.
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
    val activationPending: Boolean = false,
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
 * 알림 기기는 저장한 기기라 기기를 고르는 UI는 두지 않는다. 머리 알람 시계는 켜면 주황, 권한이 없으면 금지 표시가 붙는다.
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
    val noPermission = state.enabled && state.blockedReason == ReminderBlockedReason.NO_PERMISSION
    val preview = state.preview?.takeIf { state.enabled }
    LearnRunSettingsPage(
        title = stringResource(R.string.engagement_reminder_title),
        onBack = onBack,
        backContentDescription = stringResource(R.string.engagement_reminder_back),
        modifier = modifier,
        headerObject =
            when {
                noPermission -> SettingsObjectKind.ClockMuted
                state.enabled -> SettingsObjectKind.ClockOn
                else -> SettingsObjectKind.ClockOff
            },
    ) {
        if (noPermission) PermissionBanner(onOpenNotificationSettings)
        SwitchCard(state, onEnabledChange, onOpenExactAlarmSettings)
        TimeCard(state.time, onTimeClick)
        DaysCard(state, onDayToggle, onEveryDay)
        when {
            preview != null -> {
                PreviewCard(preview)
            }

            !noPermission -> {
                LearnRunSettingsNote(
                    text = AnnotatedString(stringResource(R.string.engagement_reminder_info)),
                    icon = DesignR.drawable.ic_lucide_info,
                )
            }
        }
    }
}

@Composable
private fun SwitchCard(
    state: NotificationSettingsUiState,
    onEnabledChange: (Boolean) -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val title = stringResource(R.string.engagement_reminder_title)
    LearnRunCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = spacing.lg, vertical = spacing.md)) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                // 카드 높이를 유지할 공간만 측정한다. 공간 계산용 글자는 화면·접근성에 노출하지 않는다.
                Column(
                    modifier = Modifier.clearAndSetSemantics {}.drawWithContent {},
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                ) {
                    Text(text = title, style = LearnRunTheme.typography.title)
                    Text(
                        text = stringResource(R.string.engagement_reminder_next, ""),
                        style = LearnRunTheme.typography.labelSmall,
                        minLines = 2,
                    )
                }
                Column(
                    modifier = Modifier.align(Alignment.CenterStart),
                    verticalArrangement = Arrangement.spacedBy(spacing.xxs),
                ) {
                    Text(text = title, style = LearnRunTheme.typography.title, color = colors.textPrimary)
                    StatusLines(state)
                }
            }
            LearnRunSwitch(
                checked = state.enabled,
                onCheckedChange = onEnabledChange,
                modifier = Modifier.semantics { contentDescription = title }.testTag(NotificationSettingsTestTags.TOGGLE),
            )
        }
        if (state.enabled && !state.exactAllowed && state.nextAt != null) {
            Text(
                text = stringResource(R.string.engagement_reminder_inexact),
                style = LearnRunTheme.typography.caption,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = spacing.sm),
            )
            LearnRunTextLink(
                text = stringResource(R.string.engagement_reminder_exact_action),
                onClick = onOpenExactAlarmSettings,
                modifier = Modifier.testTag(NotificationSettingsTestTags.EXACT),
            )
        }
    }
}

@Composable
private fun StatusLines(state: NotificationSettingsUiState) {
    val colors = LearnRunTheme.colors
    val next = state.nextAt
    when {
        state.daysRequired -> {
            StatusText(stringResource(R.string.engagement_reminder_days_required), colors.cautionText, warn = true)
        }

        !state.enabled -> {
            Unit
        }

        else -> {
            blockedText(state.blockedReason)?.let { StatusText(stringResource(it), colors.cautionText, warn = true) }
            if (next != null) {
                Text(
                    text = stringResource(R.string.engagement_reminder_next, formatNextReminder(next)),
                    style = LearnRunTheme.typography.labelSmall,
                    color = colors.primaryText,
                    modifier = Modifier.testTag(NotificationSettingsTestTags.NEXT),
                )
            }
        }
    }
    if (state.saveFailed) StatusText(stringResource(R.string.engagement_reminder_save_failed), colors.cautionText, warn = true)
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

/** 주의 안내 한 줄. 앞에 경고 아이콘을 둔다. */
@Composable
private fun StatusText(
    text: String,
    color: Color,
    warn: Boolean,
) {
    val spacing = LearnRunTheme.spacing
    Row(horizontalArrangement = Arrangement.spacedBy(spacing.xxs)) {
        if (warn) {
            Icon(
                painter = painterResource(DesignR.drawable.ic_lucide_triangle_alert),
                contentDescription = null,
                tint = color,
                modifier = Modifier.padding(top = spacing.xxs / 2).size(LearnRunTheme.sizes.iconSmall),
            )
        }
        Text(text = text, style = LearnRunTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun TimeCard(
    time: LocalTime,
    onTimeClick: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = spacing.lg, end = spacing.md, top = spacing.section, bottom = spacing.section),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.engagement_reminder_time_title),
                    style = LearnRunTheme.typography.title,
                    color = colors.textPrimary,
                )
                Text(
                    text = stringResource(R.string.engagement_reminder_time_hint),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                )
            }
            ReminderTimeButton(time, onTimeClick, Modifier.testTag(NotificationSettingsTestTags.TIME))
        }
    }
}

@Composable
private fun DaysCard(
    state: NotificationSettingsUiState,
    onDayToggle: (Int) -> Unit,
    onEveryDay: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    val status = if (state.enabled) "" else stringResource(R.string.engagement_reminder_days_off_accessibility)
    LearnRunCard(
        Modifier.fillMaxWidth().testTag(NotificationSettingsTestTags.DAYS).semantics {
            if (status.isNotEmpty()) stateDescription = status
        },
        contentPadding = PaddingValues(spacing.lg),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.engagement_reminder_days_title),
                style = LearnRunTheme.typography.title,
                color = LearnRunTheme.colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            ReminderEveryDayChip(
                selected = state.days == ALL_DAYS,
                muted = !state.enabled,
                onClick = onEveryDay,
                modifier = Modifier.testTag(NotificationSettingsTestTags.EVERY_DAY),
            )
        }
        ReminderDayChips(
            days = state.days,
            onDayToggle = onDayToggle,
            dayTag = NotificationSettingsTestTags::day,
            error = state.daysRequired,
            muted = !state.enabled && !state.daysRequired,
            modifier = Modifier.padding(top = spacing.md),
        )
    }
}

/** 알림 권한 안내(시안 185:2). 주의 면 아래에 주의 lip을 깔아 카드처럼 띄운다. */
@Composable
private fun PermissionBanner(onOpenNotificationSettings: () -> Unit) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.card
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.cautionLip)
                .padding(bottom = LearnRunTheme.elevation.option.lip)
                .clip(shape)
                .background(colors.cautionSurface)
                .padding(start = spacing.lg, end = spacing.lg, top = spacing.md, bottom = spacing.sm)
                .testTag(NotificationSettingsTestTags.PERMISSION_BANNER),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Icon(
            painter = painterResource(DesignR.drawable.ic_lucide_bell_off),
            contentDescription = null,
            tint = colors.cautionText,
            modifier = Modifier.size(LearnRunTheme.sizes.icon),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.engagement_reminder_permission_title),
                style = LearnRunTheme.typography.label,
                color = colors.cautionText,
            )
            Text(
                text = stringResource(R.string.engagement_reminder_permission_body),
                style = LearnRunTheme.typography.bodySmall,
                color = colors.warningText,
            )
            LearnRunCautionButton(
                text = stringResource(R.string.engagement_reminder_permission_action),
                onClick = onOpenNotificationSettings,
                // 시안 띠 안 키는 보조 키보다 낮다. 터치 영역 높이에 맞춘다.
                modifier = Modifier.padding(top = spacing.sm).height(LearnRunTheme.sizes.touchTarget),
            )
        }
    }
}

/** "이렇게 와요" 미리보기(FR-021, 시안 183:2). 알림 한 덩어리로 두고 돌아보기용 버튼은 없다(FR-018). */
@Composable
private fun PreviewCard(preview: ReminderPreview) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        modifier = Modifier.fillMaxWidth().testTag(NotificationSettingsTestTags.PREVIEW),
        contentPadding = PaddingValues(spacing.lg),
    ) {
        Text(
            text = stringResource(R.string.engagement_reminder_preview_title, formatPreviewDate(preview.fireDate)),
            style = LearnRunTheme.typography.labelSmall,
            color = colors.textSecondary,
        )
        LearnRunCard(Modifier.fillMaxWidth().padding(top = spacing.md), contentPadding = PaddingValues(spacing.md)) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.md)) {
                Box(
                    Modifier
                        .size(LearnRunTheme.sizes.touchTarget - spacing.md)
                        .clip(LearnRunTheme.shapes.checkbox)
                        .background(colors.primary.brush()),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(DesignR.drawable.ic_lucide_person_running),
                        contentDescription = null,
                        tint = colors.onAccent,
                        modifier = Modifier.size(LearnRunTheme.sizes.icon),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Row {
                        Text(
                            text = stringResource(R.string.engagement_reminder_app_name),
                            style = LearnRunTheme.typography.micro,
                            color = colors.textStrong,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = formatReminderTime(preview.fireTime),
                            style = LearnRunTheme.typography.caption,
                            color = colors.textSecondary,
                        )
                    }
                    Text(text = preview.title, style = LearnRunTheme.typography.label, color = colors.textPrimary)
                    preview.body?.let {
                        Text(text = it, style = LearnRunTheme.typography.caption, color = colors.textSecondary)
                    }
                }
            }
        }
    }
}
