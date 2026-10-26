package com.learnrun.feature.engagement.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.learnrun.core.designsystem.component.LearnRunChoiceButton
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.feature.engagement.R
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

// 알림 설정 화면과 온보딩 알림 안내가 같이 쓰는 시간·요일 입력(시안 183:2·210:2).

private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("a h:mm", Locale.KOREAN)
private val NEXT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE a h:mm", Locale.KOREAN)
private val PREVIEW_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("M월 d일 EEEE", Locale.KOREAN)

/** "오전 7:00" */
internal fun formatReminderTime(time: LocalTime): String = TIME.format(time)

/** "화요일 오후 7:00" */
internal fun formatNextReminder(at: ZonedDateTime): String = NEXT.format(at)

/** "10월 20일 화요일" */
internal fun formatPreviewDate(date: java.time.LocalDate): String = PREVIEW_DATE.format(date)

internal val ALL_DAYS: Set<Int> = (1..7).toSet()

/** 시간 값을 누르면 [onClick]으로 선택기를 연다. */
@Composable
internal fun ReminderTimeButton(
    time: LocalTime,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier =
            modifier
                .heightIn(min = LearnRunTheme.sizes.touchTarget)
                .clip(LearnRunTheme.shapes.inset)
                .background(LearnRunTheme.colors.field)
                .clickable(onClick = onClick)
                .padding(horizontal = LearnRunTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatReminderTime(time),
            style = LearnRunTheme.typography.numberSmall,
            color = LearnRunTheme.colors.textPrimary,
        )
    }
}

/** "매일"과 월~일 칩. 요일은 ISO 1(월)~7(일)이다. */
@Composable
internal fun ReminderDayChips(
    days: Set<Int>,
    onDayToggle: (Int) -> Unit,
    dayTag: (Int) -> String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
    ) {
        ALL_DAYS.forEach { day ->
            LearnRunChoiceButton(
                text = DayOfWeek.of(day).getDisplayName(TextStyle.SHORT, Locale.KOREAN),
                selected = day in days,
                onClick = { onDayToggle(day) },
                multiple = true,
                modifier = Modifier.weight(1f).testTag(dayTag(day)),
            )
        }
    }
}

@Composable
internal fun ReminderEveryDayChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LearnRunChoiceButton(
        text = stringResource(R.string.engagement_reminder_every_day),
        selected = selected,
        onClick = onClick,
        accent = false,
        modifier = modifier,
    )
}

/** 시간 선택기. 확인을 눌러야 값이 바뀐다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReminderTimePickerDialog(
    initial: LocalTime,
    onConfirm: (LocalTime) -> Unit,
    onDismiss: () -> Unit,
) {
    val state = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onConfirm(LocalTime.of(state.hour, state.minute)) }) {
                Text(stringResource(R.string.engagement_reminder_time_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.engagement_reminder_time_cancel)) }
        },
        text = { TimePicker(state = state) },
    )
}
