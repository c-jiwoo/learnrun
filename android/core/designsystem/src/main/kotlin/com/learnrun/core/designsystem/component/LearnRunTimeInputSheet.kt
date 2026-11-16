package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme
import java.time.LocalTime

object LearnRunTimeInputTestTags {
    const val MERIDIEM_WHEEL = "learnrun_time_meridiem_wheel"
    const val HOUR_WHEEL = "learnrun_time_hour_wheel"
    const val MINUTE_WHEEL = "learnrun_time_minute_wheel"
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
    TimeWheelRow(time, onTimeChange, modifier = modifier)
}

@Composable
private fun TimeWheelRow(
    time: LocalTime,
    onTimeChange: (LocalTime) -> Unit,
    onHourClick: (() -> Unit)? = null,
    onMinuteClick: (() -> Unit)? = null,
    hourEditor: (@Composable () -> Unit)? = null,
    minuteEditor: (@Composable () -> Unit)? = null,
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
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            LearnRunWheelPicker(
                items = HOURS_12,
                selectedIndex = hour12 - 1,
                onSelect = { index -> onTimeChange(time.withHour(to24(index + 1, pm))) },
                modifier = Modifier.fillMaxWidth().testTag(LearnRunTimeInputTestTags.HOUR_WHEEL),
                label = stringResource(R.string.time_hour_label),
                onSelectedClick = onHourClick,
            )
            hourEditor?.invoke()
        }
        Text(text = ":", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            LearnRunWheelPicker(
                items = MINUTES,
                selectedIndex = time.minute,
                onSelect = { index -> onTimeChange(time.withMinute(index)) },
                modifier = Modifier.fillMaxWidth().testTag(LearnRunTimeInputTestTags.MINUTE_WHEEL),
                label = stringResource(R.string.time_minute_label),
                onSelectedClick = onMinuteClick,
            )
            minuteEditor?.invoke()
        }
    }
}

/**
 * 시간 휠의 선택된 시·분을 누르면 같은 자리에서 직접 입력한다. 확인해야 [onConfirm]으로 시각이 나간다.
 * [hourFilter]·[minuteFilter]에는 domain의 시간 입력 필터를 넘긴다. 시가 비었거나 0이면 확인을 잠근다.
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
) {
    var minuteOfDay by rememberSaveable { mutableIntStateOf(initial.hour * 60 + initial.minute) }
    val time = LocalTime.of(minuteOfDay / 60, minuteOfDay % 60)
    var hour by rememberSaveable { mutableStateOf(initial.hour.toHour12().toString()) }
    var minute by rememberSaveable { mutableStateOf(initial.minute.toString().padStart(2, '0')) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val result = typedTime(hour, minute, time.hour >= 12)
    // 편집을 떠날 때 미완성인 시는 마지막 유효한 휠 값으로 복구한다. 숨겨진 빈 값이 확인을 막지 않게 한다.
    val commitInput = {
        val committed =
            typedTime(hour, minute, time.hour >= 12)
                ?: typedTime(time.hour.toHour12().toString(), minute, time.hour >= 12)
                ?: time
        minuteOfDay = committed.hour * 60 + committed.minute
        hour = committed.hour.toHour12().toString()
        minute = committed.minute.toString().padStart(2, '0')
    }
    val edit: (String) -> Unit = { target ->
        if (editing != target) commitInput()
        editing = target
    }
    val finish = {
        commitInput()
        editing = null
        focus.clearFocus()
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.lg)) {
        Text(text = title, style = LearnRunTheme.typography.headlineSmall, color = LearnRunTheme.colors.textPrimary)
        TimeWheelRow(
            time = time,
            onTimeChange = {
                minuteOfDay = it.hour * 60 + it.minute
                hour = it.hour.toHour12().toString()
                minute = it.minute.toString().padStart(2, '0')
                editing = null
                focus.clearFocus()
            },
            onHourClick = { edit(LearnRunTimeInputTestTags.HOUR_FIELD) },
            onMinuteClick = { edit(LearnRunTimeInputTestTags.MINUTE_FIELD) },
            hourEditor =
                if (editing == LearnRunTimeInputTestTags.HOUR_FIELD) {
                    {
                        InlineTimeField(
                            value = hour,
                            onValueChange = {
                                hour = it
                                typedTime(it, minute, time.hour >= 12)?.let { next -> minuteOfDay = next.hour * 60 + next.minute }
                            },
                            filter = hourFilter,
                            tag = LearnRunTimeInputTestTags.HOUR_FIELD,
                            label = stringResource(R.string.time_hour_label),
                            imeAction = ImeAction.Next,
                            onImeAction = { edit(LearnRunTimeInputTestTags.MINUTE_FIELD) },
                        )
                    }
                } else {
                    null
                },
            minuteEditor =
                if (editing == LearnRunTimeInputTestTags.MINUTE_FIELD) {
                    {
                        InlineTimeField(
                            value = minute,
                            onValueChange = {
                                minute = it
                                typedTime(hour, it, time.hour >= 12)?.let { next -> minuteOfDay = next.hour * 60 + next.minute }
                            },
                            filter = minuteFilter,
                            tag = LearnRunTimeInputTestTags.MINUTE_FIELD,
                            label = stringResource(R.string.time_minute_label),
                            imeAction = ImeAction.Done,
                            onImeAction = finish,
                        )
                    }
                } else {
                    null
                },
        )
        LearnRunKeycapButton(
            text = confirmText,
            onClick = {
                result?.let {
                    focus.clearFocus()
                    onConfirm(it)
                }
            },
            enabled = result != null,
            modifier = Modifier.fillMaxWidth().testTag(LearnRunTimeInputTestTags.CONFIRM),
        )
    }
}

/** 휠 선택 줄과 같은 크기로 입력하며, 처음에는 기존 숫자를 선택해 바로 덮어쓸 수 있다. */
@Composable
private fun InlineTimeField(
    value: String,
    onValueChange: (String) -> Unit,
    filter: (String, String) -> String?,
    tag: String,
    label: String,
    imeAction: ImeAction,
    onImeAction: () -> Unit,
) {
    val requester = remember { FocusRequester() }
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(value, TextRange(0, value.length)))
    }
    val colors = LearnRunTheme.colors
    BasicTextField(
        value = field,
        onValueChange = { next ->
            if (next.text.length <= 2 && next.text.all { it in '0'..'9' }) {
                val accepted = filter(field.text, next.text)
                if (accepted != null) {
                    field = if (accepted == next.text) next else TextFieldValue(accepted, TextRange(accepted.length))
                    onValueChange(accepted)
                }
            }
        },
        modifier =
            Modifier
                .fillMaxWidth()
                .height(LearnRunTheme.sizes.wheelRow)
                .clip(LearnRunTheme.shapes.inset)
                .background(colors.surfaceSunken)
                .focusRequester(requester)
                .testTag(tag)
                .semantics { contentDescription = label },
        textStyle = LearnRunTheme.typography.title.copy(color = colors.textPrimary, textAlign = TextAlign.Center),
        cursorBrush = SolidColor(colors.primary.mid),
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction),
        keyboardActions = KeyboardActions(onNext = { onImeAction() }, onDone = { onImeAction() }),
        decorationBox = { inner -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { inner() } },
    )
    LaunchedEffect(Unit) { requester.requestFocus() }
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
            // 키캡의 lip·그림자는 레이아웃 밖에 그려져 스크롤 경계 안에 여유가 필요하다.
            modifier =
                Modifier.verticalScroll(rememberScrollState()).padding(
                    bottom = LearnRunTheme.elevation.primary.shadowBlur + LearnRunTheme.elevation.primary.shadowOffsetY,
                ),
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

@Preview(name = "알림 시간 · 숫자를 눌러 입력 · 오후 9시 30분")
@Composable
private fun LearnRunTimeInputTypingPreview() {
    PreviewScreen {
        LearnRunTimeInputPanel(
            title = "알림 시간",
            initial = LocalTime.of(21, 30),
            onConfirm = {},
            hourFilter = { _, new -> new },
            minuteFilter = { _, new -> new },
        )
    }
}

@Preview(name = "알림 시간 시트 · 휠", heightDp = 640)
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

@Preview(name = "시간 휠 · 선택 줄 직접 입력")
@Composable
private fun InlineTimeFieldPreview() {
    PreviewScreen {
        InlineTimeField(
            value = "9",
            onValueChange = {},
            filter = { _, new -> new },
            tag = LearnRunTimeInputTestTags.HOUR_FIELD,
            label = stringResource(R.string.time_hour_label),
            imeAction = ImeAction.Next,
            onImeAction = {},
        )
    }
}
