package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme
import java.time.LocalDate
import java.time.YearMonth

object LearnRunDateWheelTestTags {
    const val YEAR = "learnrun_date_year_wheel"
    const val MONTH = "learnrun_date_month_wheel"
    const val DAY = "learnrun_date_day_wheel"
    const val CONFIRM = "learnrun_date_confirm"
}

/**
 * 연·월·일 세 열 휠(019 FR-004, 011 체중 기록 날짜). [min]~[max] 밖 날짜는 열에 나오지 않는다. 미래를 막으려면 [max]에 오늘을 넘긴다.
 * 연이나 월을 바꿔 그달에 없는 날(2월 30일)이나 범위 밖이 되면 가까운 날로 맞춘다.
 */
@Composable
fun LearnRunDateWheel(
    date: LocalDate,
    onDateChange: (LocalDate) -> Unit,
    min: LocalDate,
    max: LocalDate,
    modifier: Modifier = Modifier,
) {
    require(!min.isAfter(max)) { "범위가 잘못됐다: $min ~ $max" }
    val current = date.coerceIn(min, max)
    val years = (min.year..max.year).toList()
    val months = monthsOf(current.year, min, max)
    val days = daysOf(YearMonth.of(current.year, current.month), min, max)
    LearnRunWheelRow(modifier) {
        LearnRunWheelPicker(
            items = years.map { stringResource(R.string.date_year_item, it) },
            selectedIndex = years.indexOf(current.year),
            onSelect = { index -> onDateChange(fit(years[index], current.monthValue, current.dayOfMonth, min, max)) },
            modifier = Modifier.weight(1.4f).testTag(LearnRunDateWheelTestTags.YEAR),
            label = stringResource(R.string.date_year_label),
        )
        // 고를 수 있는 월·일 목록이 바뀌면 휠을 새로 그려 선택 줄 위치를 맞춘다.
        key(months.first(), months.last()) {
            LearnRunWheelPicker(
                items = months.map { stringResource(R.string.date_month_item, it) },
                selectedIndex = months.indexOf(current.monthValue),
                onSelect = { index -> onDateChange(fit(current.year, months[index], current.dayOfMonth, min, max)) },
                modifier = Modifier.weight(1f).testTag(LearnRunDateWheelTestTags.MONTH),
                label = stringResource(R.string.date_month_label),
            )
        }
        key(days.first(), days.last()) {
            LearnRunWheelPicker(
                items = days.map { stringResource(R.string.date_day_item, it) },
                selectedIndex = days.indexOf(current.dayOfMonth),
                onSelect = { index -> onDateChange(fit(current.year, current.monthValue, days[index], min, max)) },
                modifier = Modifier.weight(1f).testTag(LearnRunDateWheelTestTags.DAY),
                label = stringResource(R.string.date_day_label),
            )
        }
    }
}

/**
 * 창 위에 띄우는 날짜 휠 시트. 고르는 동안의 값은 시트 안에만 두고 확인을 눌러야 [onConfirm]으로 내보낸다.
 * 화면 맨 위 레이어를 둘 수 없는 곳(대화 창 위, 스크롤 화면)에서 조건문으로 넣고 뺀다.
 */
@Composable
fun LearnRunDateWheelModalSheet(
    title: String,
    initial: LocalDate,
    min: LocalDate,
    max: LocalDate,
    onConfirm: (LocalDate) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    confirmText: String = stringResource(R.string.number_wheel_confirm),
) {
    LearnRunModalSheet(onDismissRequest = onDismissRequest, modifier = modifier) {
        DateWheelPanel(title, initial, min, max, onConfirm, confirmText)
    }
}

@Composable
private fun DateWheelPanel(
    title: String,
    initial: LocalDate,
    min: LocalDate,
    max: LocalDate,
    onConfirm: (LocalDate) -> Unit,
    confirmText: String,
) {
    var epochDay by rememberSaveable { mutableLongStateOf(initial.coerceIn(min, max).toEpochDay()) }
    Column {
        Text(text = title, style = LearnRunTheme.typography.headlineSmall, color = LearnRunTheme.colors.textPrimary)
        Spacer(Modifier.height(LearnRunTheme.spacing.lg))
        LearnRunDateWheel(
            date = LocalDate.ofEpochDay(epochDay),
            onDateChange = { epochDay = it.toEpochDay() },
            min = min,
            max = max,
        )
        Spacer(Modifier.height(LearnRunTheme.spacing.xl))
        LearnRunKeycapButton(
            text = confirmText,
            onClick = { onConfirm(LocalDate.ofEpochDay(epochDay)) },
            modifier = Modifier.fillMaxWidth().testTag(LearnRunDateWheelTestTags.CONFIRM),
        )
    }
}

private fun LocalDate.coerceIn(
    min: LocalDate,
    max: LocalDate,
): LocalDate =
    when {
        isBefore(min) -> min
        isAfter(max) -> max
        else -> this
    }

/** [year]에서 고를 수 있는 월. 범위 끝 연도는 끝 달까지만이다. */
internal fun monthsOf(
    year: Int,
    min: LocalDate,
    max: LocalDate,
): List<Int> {
    val from = if (year == min.year) min.monthValue else 1
    val to = if (year == max.year) max.monthValue else 12
    return (from..to).toList()
}

/** [month]에서 고를 수 있는 날. 범위 끝 달은 끝 날까지만이다. */
internal fun daysOf(
    month: YearMonth,
    min: LocalDate,
    max: LocalDate,
): List<Int> {
    val from = if (month == YearMonth.from(min)) min.dayOfMonth else 1
    val to = if (month == YearMonth.from(max)) max.dayOfMonth else month.lengthOfMonth()
    return (from..to).toList()
}

/** 연·월·일을 범위 안의 실제 날짜로. 그달에 없는 날은 말일로, 범위 밖은 가까운 끝으로 맞춘다. */
internal fun fit(
    year: Int,
    month: Int,
    day: Int,
    min: LocalDate,
    max: LocalDate,
): LocalDate {
    val yearMonth = YearMonth.of(year, month)
    return yearMonth.atDay(day.coerceAtMost(yearMonth.lengthOfMonth())).coerceIn(min, max)
}

@Preview(name = "날짜 휠 · 오늘이 끝 · 중간")
@Composable
private fun LearnRunDateWheelPreview() {
    val today = LocalDate.of(2026, 11, 13)
    PreviewScreen {
        LearnRunDateWheel(date = today, onDateChange = {}, min = today.minusYears(5), max = today)
        LearnRunDateWheel(date = LocalDate.of(2025, 2, 28), onDateChange = {}, min = today.minusYears(5), max = today)
    }
}

@Preview(name = "날짜 휠 시트 패널")
@Composable
private fun LearnRunDateWheelPanelPreview() {
    LearnRunTheme {
        Box(Modifier.background(LearnRunTheme.colors.surface)) {
            DateWheelPanel(
                title = "측정 날짜",
                initial = LocalDate.of(2026, 11, 13),
                min = LocalDate.of(2021, 11, 13),
                max = LocalDate.of(2026, 11, 13),
                onConfirm = {},
                confirmText = "확인",
            )
        }
    }
}
