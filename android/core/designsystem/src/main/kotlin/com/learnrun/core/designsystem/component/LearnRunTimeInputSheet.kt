package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme
import java.time.LocalTime

object LearnRunTimeInputTestTags {
    const val MERIDIEM_WHEEL = "learnrun_time_meridiem_wheel"
    const val HOUR_WHEEL = "learnrun_time_hour_wheel"
    const val MINUTE_WHEEL = "learnrun_time_minute_wheel"
    const val TAB_WHEEL = "learnrun_time_tab_wheel"
    const val TAB_TYPING = "learnrun_time_tab_typing"
    const val MERIDIEM_AM = "learnrun_time_am"
    const val MERIDIEM_PM = "learnrun_time_pm"
    const val HOUR_FIELD = "learnrun_time_hour_field"
    const val MINUTE_FIELD = "learnrun_time_minute_field"
    const val CONFIRM = "learnrun_time_confirm"
}

private val HOURS_12 = (1..12).map { it.toString() }
private val MINUTES = (0..59).map { it.toString().padStart(2, '0') }

/**
 * 오전/오후·시(1~12)·분(00~59) 세 열 휠(019 FR-006, research R2). 분은 1분 단위다.
 * 열마다 [LearnRunWheelPicker]라 손을 떼면 줄에 맞춰 멈추고, 멈출 때마다 [onTimeChange]로 바뀐 시각을 알린다.
 */
@Composable
fun LearnRunTimeWheel(
    time: LocalTime,
    onTimeChange: (LocalTime) -> Unit,
    modifier: Modifier = Modifier,
) {
    val meridiems = listOf(stringResource(R.string.time_am), stringResource(R.string.time_pm))
    val pm = time.hour >= 12
    val hour12 = time.hour.toHour12()
    LearnRunWheelRow(modifier) {
        LearnRunWheelPicker(
            items = meridiems,
            selectedIndex = if (pm) 1 else 0,
            onSelect = { index -> onTimeChange(time.withHour(to24(hour12, pm = index == 1))) },
            modifier = Modifier.weight(1f).testTag(LearnRunTimeInputTestTags.MERIDIEM_WHEEL),
            label = stringResource(R.string.time_meridiem_label),
        )
        LearnRunWheelPicker(
            items = HOURS_12,
            selectedIndex = hour12 - 1,
            onSelect = { index -> onTimeChange(time.withHour(to24(index + 1, pm))) },
            modifier = Modifier.weight(1f).testTag(LearnRunTimeInputTestTags.HOUR_WHEEL),
            label = stringResource(R.string.time_hour_label),
        )
        Text(text = ":", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
        LearnRunWheelPicker(
            items = MINUTES,
            selectedIndex = time.minute,
            onSelect = { index -> onTimeChange(time.withMinute(index)) },
            modifier = Modifier.weight(1f).testTag(LearnRunTimeInputTestTags.MINUTE_WHEEL),
            label = stringResource(R.string.time_minute_label),
        )
    }
}

/**
 * 알림 시간 고르기 내용(제목·"휠 / 직접 입력" 탭·확인). 시트 안에 넣어 쓰고, 시트는 [LearnRunTimeInputSheet]나
 * [LearnRunTimeInputModalSheet]를 쓰면 된다. 확인을 눌러야 [onConfirm]으로 시각이 나간다.
 *
 * 직접 입력은 오전/오후 선택과 시·분 두 칸이다. 시 칸은 1~12, 분 칸은 00~59 밖의 숫자를 입력하는 순간 막는다.
 * 막는 규칙은 [hourFilter]·[minuteFilter]로 받는다. designsystem은 domain을 보지 않으므로 쓰는 쪽이
 * `core/domain`의 `InputFilters.hour12`·`InputFilters.minute`를 넘긴다.
 * 시가 비었거나 0이면 확인을 잠근다. 탭을 바꾸면 지금 값을 다른 탭으로 옮긴다(직접 입력이 덜 찼으면 휠은 이전 값 그대로).
 * [startWithTyping]이면 직접 입력 탭으로 연다.
 */
@Composable
fun LearnRunTimeInputPanel(
    title: String,
    initial: LocalTime,
    onConfirm: (LocalTime) -> Unit,
    hourFilter: (old: String, new: String) -> String?,
    minuteFilter: (old: String, new: String) -> String?,
    modifier: Modifier = Modifier,
    confirmText: String = stringResource(R.string.number_wheel_confirm),
    startWithTyping: Boolean = false,
) {
    val spacing = LearnRunTheme.spacing
    var tab by rememberSaveable { mutableIntStateOf(if (startWithTyping) 1 else 0) }
    var minuteOfDay by rememberSaveable { mutableIntStateOf(initial.hour * 60 + initial.minute) }
    val time = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)
    var typedPm by rememberSaveable { mutableStateOf(time.hour >= 12) }
    var typedHour by rememberSaveable { mutableStateOf(time.hour.toHour12().toString()) }
    var typedMinute by rememberSaveable { mutableStateOf(time.minute.toString().padStart(2, '0')) }
    val typed = typedTime(typedHour, typedMinute, typedPm)

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(spacing.lg)) {
        Text(text = title, style = LearnRunTheme.typography.headlineSmall, color = LearnRunTheme.colors.textPrimary)
        LearnRunSegmented(
            options =
                listOf(
                    LearnRunSegmentOption(stringResource(R.string.time_tab_wheel), testTag = LearnRunTimeInputTestTags.TAB_WHEEL),
                    LearnRunSegmentOption(stringResource(R.string.time_tab_typing), testTag = LearnRunTimeInputTestTags.TAB_TYPING),
                ),
            selectedIndex = tab,
            onSelect = { next ->
                if (next == tab) return@LearnRunSegmented
                if (next == 1) {
                    typedPm = time.hour >= 12
                    typedHour = time.hour.toHour12().toString()
                    typedMinute = time.minute.toString().padStart(2, '0')
                } else if (typed != null) {
                    minuteOfDay = typed.hour * 60 + typed.minute
                }
                tab = next
            },
        )
        if (tab == 0) {
            LearnRunTimeWheel(time = time, onTimeChange = { minuteOfDay = it.hour * 60 + it.minute })
        } else {
            TimeTypingRow(
                pm = typedPm,
                onPmChange = { typedPm = it },
                hour = typedHour,
                onHourChange = { typedHour = it },
                minute = typedMinute,
                onMinuteChange = { typedMinute = it },
                hourFilter = hourFilter,
                minuteFilter = minuteFilter,
            )
        }
        val result = if (tab == 0) time else typed
        LearnRunKeycapButton(
            text = confirmText,
            onClick = { result?.let(onConfirm) },
            enabled = result != null,
            modifier = Modifier.fillMaxWidth().testTag(LearnRunTimeInputTestTags.CONFIRM),
        )
    }
}

@Composable
private fun TimeTypingRow(
    pm: Boolean,
    onPmChange: (Boolean) -> Unit,
    hour: String,
    onHourChange: (String) -> Unit,
    minute: String,
    onMinuteChange: (String) -> Unit,
    hourFilter: (old: String, new: String) -> String?,
    minuteFilter: (old: String, new: String) -> String?,
) {
    val spacing = LearnRunTheme.spacing
    Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
        LearnRunSegmented(
            options =
                listOf(
                    LearnRunSegmentOption(stringResource(R.string.time_am), testTag = LearnRunTimeInputTestTags.MERIDIEM_AM),
                    LearnRunSegmentOption(stringResource(R.string.time_pm), testTag = LearnRunTimeInputTestTags.MERIDIEM_PM),
                ),
            selectedIndex = if (pm) 1 else 0,
            onSelect = { onPmChange(it == 1) },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            LearnRunTextField(
                value = hour,
                onValueChange = onHourChange,
                modifier = Modifier.weight(1f).testTag(LearnRunTimeInputTestTags.HOUR_FIELD),
                label = stringResource(R.string.time_hour_label),
                placeholder = "7",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                inputFilter = hourFilter,
            )
            Text(text = ":", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
            LearnRunTextField(
                value = minute,
                onValueChange = onMinuteChange,
                modifier = Modifier.weight(1f).testTag(LearnRunTimeInputTestTags.MINUTE_FIELD),
                label = stringResource(R.string.time_minute_label),
                placeholder = "00",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                inputFilter = minuteFilter,
            )
        }
    }
}

/**
 * [LearnRunTimeInputPanel]을 담은 하단 시트. 화면 맨 위 레이어(`Box` 안)에 늘 그려 두고 [visible]만 바꾼다.
 * 열릴 때마다 [initial]에서 시작한다(값이 없으면 07:00, 019 spec 가정). 뒤로 가기는 쓰는 쪽이 `BackHandler`로 닫는다.
 */
@Composable
fun LearnRunTimeInputSheet(
    visible: Boolean,
    title: String,
    initial: LocalTime,
    onConfirm: (LocalTime) -> Unit,
    onDismissRequest: () -> Unit,
    hourFilter: (old: String, new: String) -> String?,
    minuteFilter: (old: String, new: String) -> String?,
    modifier: Modifier = Modifier,
) {
    LearnRunSheet(visible = visible, onDismissRequest = onDismissRequest, modifier = modifier) {
        LearnRunTimeInputPanel(
            title = title,
            initial = initial,
            onConfirm = onConfirm,
            hourFilter = hourFilter,
            minuteFilter = minuteFilter,
        )
    }
}

/**
 * 창 위에 띄우는 [LearnRunTimeInputPanel] 시트. 스크롤 화면 안처럼 화면 전체 레이어를 둘 수 없는 곳에서 조건문으로 넣고 뺀다
 * (지금 `AlertDialog` 시계를 띄우는 자리를 그대로 바꿀 때).
 * [skipPartiallyExpanded]이면 확인 버튼까지 바로 보이도록 반쯤 펼친 상태를 건너뛴다.
 */
@Composable
fun LearnRunTimeInputModalSheet(
    title: String,
    initial: LocalTime,
    onConfirm: (LocalTime) -> Unit,
    onDismissRequest: () -> Unit,
    hourFilter: (old: String, new: String) -> String?,
    minuteFilter: (old: String, new: String) -> String?,
    modifier: Modifier = Modifier,
    skipPartiallyExpanded: Boolean = false,
) {
    LearnRunModalSheet(onDismissRequest = onDismissRequest, modifier = modifier, skipPartiallyExpanded = skipPartiallyExpanded) {
        LearnRunTimeInputPanel(
            title = title,
            initial = initial,
            onConfirm = onConfirm,
            hourFilter = hourFilter,
            minuteFilter = minuteFilter,
        )
    }
}

/** 직접 입력한 시·분을 시각으로. 시가 비었거나 0이면(아직 덜 친 값) null이다. 분이 비면 00분이다. */
internal fun typedTime(
    hour: String,
    minute: String,
    pm: Boolean,
): LocalTime? {
    val h = hour.toIntOrNull()?.takeIf { it in 1..12 } ?: return null
    val m = if (minute.isEmpty()) 0 else minute.toIntOrNull()?.takeIf { it in 0..59 } ?: return null
    return LocalTime.of(to24(h, pm), m)
}

private fun Int.toHour12(): Int = (this % 12).let { if (it == 0) 12 else it }

private fun to24(
    hour12: Int,
    pm: Boolean,
): Int = hour12 % 12 + if (pm) 12 else 0

@Preview(name = "시간 휠 · 오전 7시 · 오후 11시 59분")
@Composable
private fun LearnRunTimeWheelPreview() {
    PreviewScreen {
        LearnRunTimeWheel(time = LocalTime.of(7, 0), onTimeChange = {})
        LearnRunTimeWheel(time = LocalTime.of(23, 59), onTimeChange = {})
    }
}

@Preview(name = "알림 시간 · 직접 입력 탭 · 오후 9시 30분")
@Composable
private fun LearnRunTimeInputTypingPreview() {
    PreviewScreen {
        LearnRunTimeInputPanel(
            title = "알림 시간",
            initial = LocalTime.of(21, 30),
            onConfirm = {},
            hourFilter = { _, new -> new },
            minuteFilter = { _, new -> new },
            startWithTyping = true,
        )
    }
}

@Preview(name = "알림 시간 시트 · 휠 탭", heightDp = 640)
@Composable
private fun LearnRunTimeInputSheetPreview() {
    LearnRunTheme {
        Box(Modifier.fillMaxSize().background(LearnRunTheme.colors.screen)) {
            LearnRunTimeInputSheet(
                visible = true,
                title = "알림 시간",
                initial = LocalTime.of(7, 0),
                onConfirm = {},
                onDismissRequest = {},
                hourFilter = { _, new -> new },
                minuteFilter = { _, new -> new },
            )
        }
    }
}
