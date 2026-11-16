package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.roundToInt

object LearnRunNumberWheelTestTags {
    const val INTEGER = "learnrun_number_wheel_integer"
    const val FRACTION = "learnrun_number_wheel_fraction"
    const val CONFIRM = "learnrun_number_wheel_confirm"
    const val CLEAR = "learnrun_number_wheel_clear"
}

/**
 * 0.1 단위 값을 정수부·소수부 두 열로 고르는 휠(키 100.0~250.0cm, 몸무게 30.0~200.0kg, 019 FR-004).
 * 값은 소수 첫째 자리까지 다루고 [min]~[max] 밖으로는 고를 수 없다. 범위 끝 정수를 고르면 소수부 열이 그 끝까지만 남는다
 * (최대가 250.0이면 250 다음에는 .0만, 최소가 30.5면 30 다음에는 .5~.9만).
 * [value]가 범위 밖이면 가까운 끝으로 맞춰 보여 주고, NaN·무한대면 [min]으로 본다. [unit]은 오른쪽에 쓰고, [label]은 접근성 서비스가 열 이름 앞에 읽는다.
 */
@Composable
fun LearnRunNumberWheel(
    value: Double,
    onValueChange: (Double) -> Unit,
    min: Double,
    max: Double,
    unit: String,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    val range = remember(min, max) { TenthRange(min, max) }
    val tenths = range.clamp(value.toTenths())
    val integer = tenths / 10
    val fractions = range.fractionsFor(integer)
    val integers = remember(range) { (range.minTenths / 10..range.maxTenths / 10).map { it.toString() } }
    val integerLabel = stringResource(R.string.number_wheel_integer, label.orEmpty()).trim()
    val fractionLabel = stringResource(R.string.number_wheel_fraction, label.orEmpty()).trim()
    LearnRunWheelRow(modifier) {
        LearnRunWheelPicker(
            items = integers,
            selectedIndex = integer - range.minTenths / 10,
            onSelect = { index ->
                val nextInteger = range.minTenths / 10 + index
                onValueChange(range.clamp(nextInteger * 10 + tenths % 10).fromTenths())
            },
            modifier = Modifier.weight(1f).testTag(LearnRunNumberWheelTestTags.INTEGER),
            label = integerLabel,
        )
        Text(text = ".", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
        LearnRunWheelPicker(
            items = fractions.map { it.toString() },
            selectedIndex = fractions.indexOf(tenths % 10).coerceAtLeast(0),
            onSelect = { index -> onValueChange((integer * 10 + fractions[index.coerceIn(fractions.indices)]).fromTenths()) },
            modifier = Modifier.weight(1f).testTag(LearnRunNumberWheelTestTags.FRACTION),
            label = fractionLabel,
        )
        Text(text = unit, style = LearnRunTheme.typography.label, color = LearnRunTheme.colors.textSecondary)
    }
}

/**
 * [LearnRunNumberWheel]을 담은 하단 시트. 시트 안에서 굴린 값은 [onConfirm]을 누를 때만 밖으로 나가고, 닫으면 버린다.
 * 열릴 때마다 [value]에서 시작한다(값이 없으면 쓰는 쪽이 기본값을 넘긴다. 키 170.0, 몸무게 65.0, 019 spec 가정).
 * 저장된 값을 비동기로 불러오는 화면은 값이 준비된 뒤에 시트를 연다. 열린 채로 [value]가 바뀌면 굴리던 값은 버리고 새 값에서 다시 시작한다.
 * 화면 맨 위 레이어(`Box` 안)에 늘 그려 두고 [visible]만 바꾼다. 뒤로 가기는 쓰는 쪽이 `BackHandler`로 닫는다.
 */
@Composable
fun LearnRunNumberWheelSheet(
    visible: Boolean,
    title: String,
    value: Double,
    min: Double,
    max: Double,
    unit: String,
    onConfirm: (Double) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    confirmText: String = stringResource(R.string.number_wheel_confirm),
    onClear: (() -> Unit)? = null,
) {
    LearnRunSheet(visible = visible, onDismissRequest = onDismissRequest, modifier = modifier) {
        NumberWheelPanel(title, value, min, max, unit, onConfirm, confirmText, onClear)
    }
}

/**
 * 창 위에 띄우는 [LearnRunNumberWheelSheet]. 스크롤 화면 안이나 대화 창 위처럼 화면 전체 레이어를 둘 수 없는 곳에서 조건문으로 넣고 뺀다.
 * 고르는 동안의 값은 시트 안에만 두고 [onConfirm]으로만 내보낸다. [onClear]가 있으면 확인 아래 "비우기"를 두어 값을 지울 수 있게 한다.
 */
@Composable
fun LearnRunNumberWheelModalSheet(
    title: String,
    value: Double,
    min: Double,
    max: Double,
    unit: String,
    onConfirm: (Double) -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    confirmText: String = stringResource(R.string.number_wheel_confirm),
    onClear: (() -> Unit)? = null,
) {
    LearnRunModalSheet(onDismissRequest = onDismissRequest, modifier = modifier) {
        NumberWheelPanel(title, value, min, max, unit, onConfirm, confirmText, onClear)
    }
}

@Composable
private fun NumberWheelPanel(
    title: String,
    value: Double,
    min: Double,
    max: Double,
    unit: String,
    onConfirm: (Double) -> Unit,
    confirmText: String,
    onClear: (() -> Unit)? = null,
) {
    // 열릴 때마다 새로 시작하도록 시트 내용 안에서 기억한다. 시트가 닫히면 내용이 composition에서 빠진다.
    // 열린 채로 value·범위가 바뀌면(값을 늦게 불러온 경우) 굴리던 값을 버리고 새 값에서 다시 시작한다.
    var draft by rememberSaveable(value, min, max) { mutableIntStateOf(TenthRange(min, max).clamp(value.toTenths())) }
    Column {
        Text(text = title, style = LearnRunTheme.typography.headlineSmall, color = LearnRunTheme.colors.textPrimary)
        Spacer(Modifier.height(LearnRunTheme.spacing.lg))
        LearnRunNumberWheel(
            value = draft.fromTenths(),
            onValueChange = { draft = it.toTenths() },
            min = min,
            max = max,
            unit = unit,
            label = title,
        )
        Spacer(Modifier.height(LearnRunTheme.spacing.xl))
        LearnRunKeycapButton(
            text = confirmText,
            onClick = { onConfirm(draft.fromTenths()) },
            modifier = Modifier.fillMaxWidth().testTag(LearnRunNumberWheelTestTags.CONFIRM),
        )
        if (onClear != null) {
            LearnRunTextButton(
                text = stringResource(R.string.number_wheel_clear),
                onClick = onClear,
                modifier = Modifier.fillMaxWidth().testTag(LearnRunNumberWheelTestTags.CLEAR),
            )
        }
    }
}

/** 0.1 단위 범위. 값은 10을 곱한 정수로 다뤄 소수 오차를 없앤다. */
internal class TenthRange(
    min: Double,
    max: Double,
) {
    val minTenths: Int = min.toTenths()
    val maxTenths: Int = max.toTenths()

    init {
        require(minTenths in 0..maxTenths) { "범위가 잘못됐다: $min ~ $max" }
    }

    fun clamp(tenths: Int): Int = tenths.coerceIn(minTenths, maxTenths)

    /** [integer] 정수부에서 고를 수 있는 소수 첫째 자리 숫자. 범위 끝 정수에서는 끝까지만 남는다. */
    fun fractionsFor(integer: Int): List<Int> {
        val from = if (integer == minTenths / 10) minTenths % 10 else 0
        val to = if (integer == maxTenths / 10) maxTenths % 10 else 9
        return (from..to).toList()
    }
}

/** 10을 곱한 정수. NaN·무한대는 범위 맞추기 전에 [Int.MIN_VALUE]로 두어 clamp가 최소로 보낸다. */
internal fun Double.toTenths(): Int = if (isFinite()) (this * 10).roundToInt() else Int.MIN_VALUE

internal fun Int.fromTenths(): Double = this / 10.0

@Preview(name = "숫자 휠 · 키 중간 · 최대(250.0) · 몸무게 최소(30.0)")
@Composable
private fun LearnRunNumberWheelPreview() {
    PreviewScreen {
        LearnRunNumberWheel(value = 170.0, onValueChange = {}, min = 100.0, max = 250.0, unit = "cm", label = "키")
        LearnRunNumberWheel(value = 250.0, onValueChange = {}, min = 100.0, max = 250.0, unit = "cm", label = "키")
        LearnRunNumberWheel(value = 30.0, onValueChange = {}, min = 30.0, max = 200.0, unit = "kg", label = "몸무게")
    }
}

@Preview(name = "숫자 휠 시트 · 몸무게", heightDp = 640)
@Composable
private fun LearnRunNumberWheelSheetPreview() {
    LearnRunTheme {
        Box(Modifier.fillMaxSize().background(LearnRunTheme.colors.screen)) {
            LearnRunNumberWheelSheet(
                visible = true,
                title = "몸무게",
                value = 65.0,
                min = 30.0,
                max = 200.0,
                unit = "kg",
                onConfirm = {},
                onDismissRequest = {},
            )
        }
    }
}

@Preview(name = "숫자 휠 시트 · 키 · 비우기", heightDp = 640)
@Composable
private fun LearnRunNumberWheelSheetClearPreview() {
    LearnRunTheme {
        Box(Modifier.fillMaxSize().background(LearnRunTheme.colors.screen)) {
            LearnRunNumberWheelSheet(
                visible = true,
                title = "키",
                value = 172.0,
                min = 100.0,
                max = 250.0,
                unit = "cm",
                onConfirm = {},
                onDismissRequest = {},
                onClear = {},
            )
        }
    }
}
