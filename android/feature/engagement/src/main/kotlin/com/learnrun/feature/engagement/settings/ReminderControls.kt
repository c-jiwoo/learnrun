package com.learnrun.feature.engagement.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.learnrun.core.designsystem.component.LearnRunTimeInputModalSheet
import com.learnrun.core.designsystem.component.LearnRunToggleKey
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.input.InputFilters
import com.learnrun.feature.engagement.R
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import com.learnrun.core.designsystem.R as DesignR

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

/**
 * 시간 키. 누르면 [onClick]으로 선택기를 연다. [large]면 설정 화면의 큰 키로 "오전"은 작게, 시각은 크게 쓰고(시안 183:2),
 * 아니면 온보딩 카드 줄에 들어가는 작은 키다(시안 210:2).
 */
@Composable
internal fun ReminderTimeButton(
    time: LocalTime,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = true,
) {
    val colors = LearnRunTheme.colors
    val typography = LearnRunTheme.typography
    val text = formatReminderTime(time)
    val split = text.indexOf(' ')
    val clock = if (large) typography.numberMedium.copy(fontSize = typography.headline.fontSize) else typography.title
    val half = if (large) typography.label.toSpanStyle().copy(color = colors.textSecondary) else clock.toSpanStyle()
    val content: @Composable RowScope.() -> Unit = {
        // 한 Text로 두어 화면 읽기와 테스트가 "오전 7:00"을 한 덩어리로 읽는다. 띄어쓰기는 숫자 크기로 둬 사이를 벌린다.
        Text(
            text =
                buildAnnotatedString {
                    withStyle(half) { append(text.substring(0, split)) }
                    append(text.substring(split))
                },
            style = clock,
            color = colors.textPrimary,
        )
        Icon(
            painter = painterResource(DesignR.drawable.ic_lucide_chevron_down),
            contentDescription = null,
            tint = if (large) colors.textDisabled else colors.textSecondary,
            modifier = Modifier.size(if (large) LearnRunTheme.sizes.icon else LearnRunTheme.sizes.iconSmall),
        )
    }
    if (large) {
        // 설정 화면: 흰 키캡. 높이는 작은 키와 같고 글자만 키운다.
        LearnRunToggleKey(selected = false, onClick = onClick, modifier = modifier, content = content)
    } else {
        // 온보딩 카드 줄: 옅은 회색 입력 칸.
        Row(
            modifier =
                modifier
                    .heightIn(min = LearnRunTheme.sizes.touchTarget)
                    .clip(LearnRunTheme.shapes.segmentOption)
                    .background(colors.surfaceSunken)
                    .clickable(role = Role.Button, onClick = onClick)
                    .padding(horizontal = LearnRunTheme.spacing.md),
            horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** 월~일 키. 요일은 ISO 1(월)~7(일)이다. [error]면 요일 없이 켜려 한 것이라 고르지 않은 키에 주의 테두리를 두른다. */
@Composable
internal fun ReminderDayChips(
    days: Set<Int>,
    onDayToggle: (Int) -> Unit,
    dayTag: (Int) -> String,
    modifier: Modifier = Modifier,
    error: Boolean = false,
    muted: Boolean = false,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
    ) {
        ALL_DAYS.forEach { day ->
            LearnRunToggleKey(
                selected = day in days,
                onClick = { onDayToggle(day) },
                error = error,
                checkbox = true,
                muted = muted,
                modifier = Modifier.weight(1f).testTag(dayTag(day)),
            ) {
                Text(text = DayOfWeek.of(day).getDisplayName(TextStyle.SHORT, Locale.KOREAN), style = LearnRunTheme.typography.label)
            }
        }
    }
}

/** "매일" 알약. 고르면 주요 색으로 채운다. */
@Composable
internal fun ReminderEveryDayChip(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Text(
        text = stringResource(R.string.engagement_reminder_every_day),
        style = LearnRunTheme.typography.label,
        color =
            if (muted) {
                colors.textDisabled
            } else if (selected) {
                colors.onAccent
            } else {
                colors.textStrong
            },
        modifier =
            modifier
                .clip(LearnRunTheme.shapes.pill)
                .background(
                    if (muted &&
                        selected
                    ) {
                        SolidColor(colors.keyDisabled)
                    } else if (selected) {
                        colors.primary.brush()
                    } else {
                        SolidColor(colors.surfaceSunken)
                    },
                ).toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() })
                .padding(horizontal = spacing.section, vertical = spacing.sm),
    )
}

/**
 * 알림 시간 시트. "휠 / 직접 입력" 두 탭에서 고르고, 확인을 눌러야 값이 바뀐다(019 FR-006, 012 FR-020·021 보완).
 * 직접 입력은 시 1~12, 분 00~59 밖의 숫자가 들어가지 않는다. 설정과 온보딩 알림 화면이 같이 쓴다.
 */
@Composable
internal fun ReminderTimeSheet(
    initial: LocalTime,
    onConfirm: (LocalTime) -> Unit,
    onDismiss: () -> Unit,
) {
    LearnRunTimeInputModalSheet(
        skipPartiallyExpanded = true,
        title = stringResource(R.string.engagement_reminder_time_title),
        initial = initial,
        onConfirm = onConfirm,
        onDismissRequest = onDismiss,
        hourFilter = InputFilters.hour12,
        minuteFilter = InputFilters.minute,
    )
}
