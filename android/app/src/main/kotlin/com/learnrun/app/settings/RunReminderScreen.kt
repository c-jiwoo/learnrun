package com.learnrun.app.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import com.learnrun.app.R
import com.learnrun.core.designsystem.component.LearnRunCard
import com.learnrun.core.designsystem.component.LearnRunCautionButton
import com.learnrun.core.designsystem.component.LearnRunKeycapButton
import com.learnrun.core.designsystem.component.LearnRunNoteTone
import com.learnrun.core.designsystem.component.LearnRunRoundIconButton
import com.learnrun.core.designsystem.component.LearnRunSettingsNote
import com.learnrun.core.designsystem.component.LearnRunSettingsPage
import com.learnrun.core.designsystem.component.LearnRunSheet
import com.learnrun.core.designsystem.component.LearnRunSwitch
import com.learnrun.core.designsystem.component.LearnRunToggleKey
import com.learnrun.core.designsystem.component.diorama.SettingsObjectKind
import com.learnrun.core.designsystem.theme.LearnRunTheme
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import com.learnrun.core.designsystem.R as DesignR

object RunReminderTestTags {
    const val SWITCH = "run_reminder_switch"
    const val TIME = "run_reminder_time"
    const val EVERY_DAY = "run_reminder_every_day"
    const val PERMISSION = "run_reminder_permission"

    fun day(day: DayOfWeek) = "run_reminder_day_${day.name}"
}

// 시간 시트에서 한 번에 옮기는 분.
private const val TIME_STEP_MINUTES = 30L

/**
 * 설정 > 알림 > 시간·요일(디자인 182~185). 012 spec이 알림 저장소를 만들기 전까지 켜기·시간·요일은 화면 안 상태다.
 * [initial]이 null이면 [SettingsDemo.reminderOff]에서 시작한다. 요일을 고르지 않고 켜려 하면 켜지 않고 요일 칸을 강조한다.
 * 알림 권한이 없으면 위에 권한 안내를 두고, 켜 둔 상태여도 지금은 보내지 못한다고 알린다.
 */
@Composable
fun RunReminderScreen(
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    initial: RunReminderSettings? = null,
    onOpenPermissionSettings: () -> Unit = {},
    now: LocalDateTime? = null,
    startWithDaysError: Boolean = false,
) {
    var settings by remember { mutableStateOf(initial ?: SettingsDemo.reminderOff) }
    var daysError by remember { mutableStateOf(startWithDaysError) }
    var pickingTime by remember { mutableStateOf(false) }
    val clock = now ?: SettingsDemo.now
    val sunny = settings.enabled && settings.permissionGranted
    val headerKind =
        when {
            !settings.permissionGranted -> SettingsObjectKind.ClockMuted
            settings.enabled -> SettingsObjectKind.ClockOn
            else -> SettingsObjectKind.ClockOff
        }
    LearnRunSettingsPage(
        title = stringResource(R.string.reminder_title),
        onBack = onBack,
        backContentDescription = stringResource(R.string.settings_back),
        modifier = modifier,
        headerObject = headerKind,
        warm = sunny,
        overlay = {
            TimeSheet(
                visible = pickingTime,
                time = settings.time,
                onChange = { settings = settings.copy(time = it) },
                onDismiss = { pickingTime = false },
            )
        },
    ) {
        if (!settings.permissionGranted) {
            LearnRunSettingsNote(
                title = stringResource(R.string.reminder_denied_title),
                text = AnnotatedString(stringResource(R.string.reminder_denied_message)),
                icon = DesignR.drawable.ic_lucide_bell_off,
                tone = LearnRunNoteTone.WARNING,
            ) {
                LearnRunCautionButton(
                    text = stringResource(R.string.reminder_denied_action),
                    onClick = onOpenPermissionSettings,
                    modifier = Modifier.padding(top = LearnRunTheme.spacing.md).testTag(RunReminderTestTags.PERMISSION),
                )
            }
        }
        SwitchCard(
            settings = settings,
            daysError = daysError,
            clock = clock,
            onCheckedChange = { on ->
                if (on && settings.days.isEmpty()) {
                    daysError = true
                } else {
                    daysError = false
                    settings = settings.copy(enabled = on)
                }
            },
        )
        TimeCard(time = settings.time, onClick = { pickingTime = true })
        DaysCard(
            days = settings.days,
            error = daysError,
            onChange = { days ->
                daysError = false
                settings = settings.copy(days = days, enabled = settings.enabled && days.isNotEmpty())
            },
        )
        when {
            sunny && settings.days.isNotEmpty() -> PreviewCard(settings, clock)
            settings.permissionGranted -> {
                LearnRunSettingsNote(
                    text = AnnotatedString(stringResource(R.string.reminder_info)),
                    icon = DesignR.drawable.ic_lucide_info,
                )
            }
        }
    }
}

@Composable
private fun SwitchCard(
    settings: RunReminderSettings,
    daysError: Boolean,
    clock: LocalDateTime,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val title = stringResource(R.string.reminder_switch)
    val (note, color, warn) =
        when {
            daysError -> Triple(stringResource(R.string.reminder_note_days), colors.cautionText, true)
            settings.enabled && !settings.permissionGranted -> Triple(stringResource(R.string.reminder_note_denied), colors.cautionText, true)
            settings.enabled -> Triple(nextText(settings, clock), colors.primaryText, false)
            else -> Triple(stringResource(R.string.reminder_note_off), colors.textSecondary, false)
        }
    LearnRunCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(spacing.lg)) {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.md), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(text = title, style = LearnRunTheme.typography.title, color = colors.textPrimary)
                Row(Modifier.padding(top = spacing.xxs), horizontalArrangement = Arrangement.spacedBy(spacing.xxs)) {
                    if (warn) {
                        Icon(
                            painter = painterResource(DesignR.drawable.ic_lucide_triangle_alert),
                            contentDescription = null,
                            tint = color,
                            modifier = Modifier.padding(top = spacing.xxs / 2).size(LearnRunTheme.sizes.iconSmall),
                        )
                    }
                    AnimatedContent(targetState = note, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "reminderNote") {
                        Text(
                            text = it,
                            style = if (warn || settings.enabled) LearnRunTheme.typography.labelSmall else LearnRunTheme.typography.caption,
                            color = color,
                        )
                    }
                }
            }
            LearnRunSwitch(
                checked = settings.enabled,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.semantics { contentDescription = title }.testTag(RunReminderTestTags.SWITCH),
            )
        }
    }
}

@Composable
private fun TimeCard(
    time: LocalTime,
    onClick: () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    LearnRunCard(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = spacing.lg, end = spacing.md, top = spacing.md, bottom = spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(text = stringResource(R.string.reminder_time), style = LearnRunTheme.typography.title, color = colors.textPrimary)
                Text(
                    text = stringResource(R.string.reminder_time_note),
                    style = LearnRunTheme.typography.caption,
                    color = colors.textSecondary,
                )
            }
            val label = stringResource(R.string.reminder_time_change, timeText(time))
            LearnRunToggleKey(
                selected = false,
                onClick = onClick,
                large = true,
                modifier = Modifier.semantics { contentDescription = label }.testTag(RunReminderTestTags.TIME),
            ) {
                TimeLabel(time)
                Icon(
                    painter = painterResource(DesignR.drawable.ic_lucide_chevron_down),
                    contentDescription = null,
                    tint = colors.textDisabled,
                    modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
                )
            }
        }
    }
}

/** "오전" 작은 글자와 큰 숫자 시각. */
@Composable
private fun TimeLabel(time: LocalTime) {
    val colors = LearnRunTheme.colors
    val hour = (time.hour % HALF_DAY).let { if (it == 0) HALF_DAY else it }
    Text(
        text = stringResource(if (time.hour < HALF_DAY) R.string.settings_time_am else R.string.settings_time_pm),
        style = LearnRunTheme.typography.label,
        color = colors.textSecondary,
    )
    AnimatedContent(targetState = hour to time.minute, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "reminderTime") {
        Text(
            text = stringResource(R.string.reminder_clock, it.first, it.second),
            style = LearnRunTheme.typography.numberMedium.copy(fontSize = LearnRunTheme.typography.headline.fontSize),
            color = colors.textPrimary,
        )
    }
}

@Composable
private fun DaysCard(
    days: Set<DayOfWeek>,
    error: Boolean,
    onChange: (Set<DayOfWeek>) -> Unit,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val all = DayOfWeek.entries.toSet()
    LearnRunCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(spacing.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.reminder_days),
                style = LearnRunTheme.typography.title,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            val every = days == all
            Text(
                text = stringResource(R.string.reminder_every_day),
                style = LearnRunTheme.typography.label,
                color = if (every) colors.onAccent else colors.textStrong,
                modifier =
                    Modifier
                        .clip(LearnRunTheme.shapes.pill)
                        .background(if (every) colors.primary.brush() else SolidColor(colors.surfaceSunken))
                        .toggleable(value = every, role = Role.Checkbox, onValueChange = { onChange(if (it) all else emptySet()) })
                        .padding(horizontal = spacing.section, vertical = spacing.sm)
                        .testTag(RunReminderTestTags.EVERY_DAY),
            )
        }
        Row(Modifier.padding(top = spacing.md), horizontalArrangement = Arrangement.spacedBy(spacing.xs)) {
            DayOfWeek.entries.forEach { day ->
                val on = day in days
                LearnRunToggleKey(
                    selected = on,
                    onClick = { onChange(if (on) days - day else days + day) },
                    error = error,
                    checkbox = true,
                    modifier = Modifier.weight(1f).testTag(RunReminderTestTags.day(day)),
                ) {
                    Text(text = day.getDisplayName(TextStyle.SHORT, Locale.KOREAN), style = LearnRunTheme.typography.label)
                }
            }
        }
    }
}

/** 켜 두면 다음에 올 알림을 미리 보여 준다. */
@Composable
private fun PreviewCard(
    settings: RunReminderSettings,
    clock: LocalDateTime,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val next = nextReminder(settings, clock)
    LearnRunCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(spacing.lg)) {
        Text(
            text =
                stringResource(
                    R.string.reminder_preview_title,
                    next.monthValue,
                    next.dayOfMonth,
                    next.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.KOREAN),
                ),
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
                            text = stringResource(R.string.reminder_preview_app),
                            style = LearnRunTheme.typography.micro,
                            color = colors.textStrong,
                            modifier = Modifier.weight(1f),
                        )
                        Text(text = timeText(settings.time), style = LearnRunTheme.typography.caption, color = colors.textSecondary)
                    }
                    Text(
                        text = stringResource(R.string.reminder_preview_body),
                        style = LearnRunTheme.typography.label,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = stringResource(R.string.reminder_preview_memory, SettingsDemo.MONTH_AGO_KM),
                        style = LearnRunTheme.typography.caption,
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }
}

/** 시간 고르기 시트. 30분씩 앞뒤로 옮긴다. */
@Composable
private fun TimeSheet(
    visible: Boolean,
    time: LocalTime,
    onChange: (LocalTime) -> Unit,
    onDismiss: () -> Unit,
) {
    val spacing = LearnRunTheme.spacing
    if (visible) BackHandler(onBack = onDismiss)
    LearnRunSheet(visible = visible, onDismissRequest = onDismiss) {
        Text(
            text = stringResource(R.string.reminder_time),
            style = LearnRunTheme.typography.headline,
            color = LearnRunTheme.colors.textPrimary,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = spacing.xl),
            horizontalArrangement = Arrangement.spacedBy(spacing.xl, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LearnRunRoundIconButton(
                icon = DesignR.drawable.ic_lucide_minus,
                contentDescription = stringResource(R.string.reminder_time_earlier),
                onClick = { onChange(time.minusMinutes(TIME_STEP_MINUTES)) },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                TimeLabel(time)
            }
            LearnRunRoundIconButton(
                icon = DesignR.drawable.ic_lucide_plus,
                contentDescription = stringResource(R.string.reminder_time_later),
                onClick = { onChange(time.plusMinutes(TIME_STEP_MINUTES)) },
            )
        }
        LearnRunKeycapButton(text = stringResource(R.string.reminder_time_done), onClick = onDismiss)
    }
}

@Composable
private fun nextText(
    settings: RunReminderSettings,
    clock: LocalDateTime,
): String {
    val next = nextReminder(settings, clock)
    return stringResource(
        R.string.reminder_note_next,
        next.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.KOREAN),
        timeText(settings.time),
    )
}

/** [clock] 뒤로 가장 먼저 오는 고른 요일의 알림 시각. 요일이 없으면 내일이다. */
internal fun nextReminder(
    settings: RunReminderSettings,
    clock: LocalDateTime,
): LocalDateTime {
    if (settings.days.isEmpty()) return clock.toLocalDate().plusDays(1).atTime(settings.time)
    return (0L..DayOfWeek.entries.size)
        .map { clock.toLocalDate().plusDays(it).atTime(settings.time) }
        .first { it.dayOfWeek in settings.days && it.isAfter(clock) }
}

private const val HALF_DAY = 12
