package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 한 줄 입력 칸. 쉬고 있을 때는 오목한 `field` 면에 얇은 테두리, 초점이 가면 흰 면에 주요 테두리·`focusLip`·바깥 `focusRing`을 두른다.
 * [label]은 칸 위, [suffix]는 칸 안 오른쪽(단위·글자 수)에 둔다. [errorText]를 주면 칸 아래에 오류 문구를 두고 접근성 서비스에도 오류로 읽힌다.
 * [minHeight]는 칸 높이다. 카드 안에 들어가는 낮은 칸은 `touchTarget`을 넘긴다.
 * [modifier]는 입력 칸 자체에 붙어 test tag와 텍스트 입력 동작을 그대로 받는다.
 *
 * 입력 순간 검사(019 research R1): [inputFilter]는 이전 값과 새 값을 받아 넣을 값을 돌려주고, null이면 이번 입력을 버린다
 * (`core/domain`의 `InputFilters`를 그대로 넘긴다). [maxLength]는 코드 포인트 기준 최대 글자 수다. 한 글자씩 치다 넘으면
 * 그 글자를 버리고, 붙여넣기로 넘으면 최대에서 자른다. [showCounter]를 켜면 [suffix]가 없을 때 칸 오른쪽에 `지금 / 최대`를 쓴다.
 *
 * [inlineSuffix]를 켜면 숫자 칸 모양이다(설정 운동 목표). 값은 `numberMedium`, [suffix]는 값 바로 옆에 붙이고 둘의 글자 바닥선을 맞춘 뒤
 * 그 줄을 칸 세로 가운데에 둔다. 칸이 비면 [placeholder]를 작은 글자(`body`)로 칸 너비만큼 쓰고 단위는 숨긴다. 이때는 숫자 바닥선 대신
 * 안내 글자 자체를 세로 가운데에 맞춘다. [placeholderAsValue]를 켜면 빈 칸 글자를 값과 같은 크기의 흐린 숫자(예상값 등)로 쓰고 단위도 붙인다.
 *
 * 안에서는 커서·한글 조합 범위까지 담은 `TextFieldValue`를 들고 있다. 입력을 버리면 조합 범위까지 이전 상태로 되돌려
 * 키보드(IME)가 버린 글자를 계속 조합하고 있지 않게 하고, 필터가 값을 바꿨으면(자르기·대문자) 조합을 끝내고 커서를 끝에 둔다.
 */
@Composable
fun LearnRunTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String? = null,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    suffix: String? = null,
    isError: Boolean = false,
    errorText: String? = null,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    minHeight: Dp = LearnRunTheme.sizes.field,
    maxLength: Int? = null,
    inputFilter: ((old: String, new: String) -> String?)? = null,
    showCounter: Boolean = false,
    inlineSuffix: Boolean = false,
    placeholderAsValue: Boolean = false,
) {
    val showError = isError || errorText != null
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val shape = LearnRunTheme.shapes.field
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val active = focused && enabled
    val ring = sizes.focusRing
    val ringColor = colors.focusRing
    val baseStyle = if (inlineSuffix) LearnRunTheme.typography.numberMedium else LearnRunTheme.typography.title
    val textStyle = baseStyle.copy(color = if (enabled) colors.textPrimary else colors.textDisabled)
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    // 밖에서 값을 바꿨으면 그 값을 쓴다. 커서·조합 범위는 새 길이 안으로 줄인다(String BasicTextField와 같은 동작).
    val shown = if (field.text == value) field else field.copy(text = value)
    BasicTextField(
        value = shown,
        onValueChange = { next ->
            if (next.text == shown.text) {
                field = next
                return@BasicTextField
            }
            val accepted = acceptInput(shown.text, next.text, maxLength, inputFilter)
            field =
                when (accepted) {
                    null -> shown
                    next.text -> next
                    else -> TextFieldValue(accepted, TextRange(accepted.length))
                }
            if (accepted != null && accepted != value) onValueChange(accepted)
        },
        modifier = if (errorText != null) modifier.semantics { error(errorText) } else modifier,
        enabled = enabled,
        singleLine = true,
        textStyle = textStyle,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        interactionSource = interaction,
        cursorBrush = SolidColor(colors.primary.mid),
        decorationBox = { innerTextField ->
            Column(verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
                if (label != null) {
                    Text(text = label, style = LearnRunTheme.typography.labelSmall, color = colors.textSecondary)
                }
                val frame =
                    when {
                        showError -> Modifier.background(colors.surface).border(sizes.selectionBorder, colors.danger.end, shape)
                        active -> Modifier.background(colors.surface).border(sizes.selectionBorder, colors.primary.mid, shape)
                        else -> Modifier.background(colors.field).border(sizes.fieldBorder, colors.keyLip, shape)
                    }
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = minHeight)
                            .then(
                                if (active && !showError) {
                                    Modifier
                                        .drawBehind {
                                            val spread = ring.toPx()
                                            val outline =
                                                shape.createOutline(
                                                    Size(size.width + spread * 2, size.height + spread * 2),
                                                    layoutDirection,
                                                    this,
                                                )
                                            translate(-spread, -spread) { drawOutline(outline, ringColor) }
                                        }.keycap(shape, colors.focusLip, LearnRunTheme.elevation.fieldFocus)
                                } else {
                                    Modifier
                                },
                            ).clip(shape)
                            .then(frame)
                            .padding(horizontal = LearnRunTheme.spacing.cardPadding),
                    horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (inlineSuffix) {
                        InlineSuffixContent(
                            value = value,
                            placeholder = placeholder,
                            suffix = suffix,
                            placeholderAsValue = placeholderAsValue,
                            textStyle = textStyle,
                            innerTextField = innerTextField,
                        )
                    } else {
                        Box(Modifier.weight(1f)) {
                            if (value.isEmpty() && placeholder != null) {
                                Text(text = placeholder, style = textStyle.copy(color = colors.textDisabled))
                            }
                            innerTextField()
                        }
                    }
                    // 값 옆 단위 모양은 단위를 이미 값 바로 옆에 그렸다.
                    if (!inlineSuffix && suffix != null) {
                        Text(text = suffix, style = LearnRunTheme.typography.label, color = colors.textSecondary)
                    } else if (!inlineSuffix && showCounter && maxLength != null) {
                        val count = value.codePointCount(0, value.length)
                        // DESIGN.md: 최대에 닿으면 지금 글자 수 숫자만 cautionText로 바꾼다.
                        val counter =
                            buildAnnotatedString {
                                if (count >= maxLength) {
                                    withStyle(SpanStyle(color = colors.cautionText)) { append(count.toString()) }
                                } else {
                                    append(count.toString())
                                }
                                append(" / $maxLength")
                            }
                        Text(text = counter, style = LearnRunTheme.typography.label, color = colors.textSecondary)
                    }
                }
                if (errorText != null) {
                    Text(text = errorText, style = LearnRunTheme.typography.caption, color = colors.cautionText)
                }
            }
        },
    )
}

/**
 * [LearnRunTextField]의 값 바로 옆 단위 모양. 값과 단위는 글자 바닥선을 맞추고, 빈 칸 안내 글자는 세로 가운데에 따로 둔다.
 * 커서가 있는 [innerTextField]는 늘 같은 자리에서 불러 값이 생기고 비워질 때 입력 상태가 바뀌지 않게 한다.
 */
@Composable
private fun RowScope.InlineSuffixContent(
    value: String,
    placeholder: String?,
    suffix: String?,
    placeholderAsValue: Boolean,
    textStyle: TextStyle,
    innerTextField: @Composable () -> Unit,
) {
    val colors = LearnRunTheme.colors
    val empty = value.isEmpty() && placeholder != null
    val showHint = empty && !placeholderAsValue
    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
        if (showHint && placeholder != null) {
            Text(
                text = placeholder,
                style = LearnRunTheme.typography.body,
                color = colors.textDisabled,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        // 한 줄 입력은 남는 폭을 다 차지하므로, 보이는 글자(값 또는 흐린 예상값) 폭만큼만 잡아 단위가 값 바로 옆에 오게 한다.
        val measurer = rememberTextMeasurer()
        val shown =
            when {
                value.isNotEmpty() -> value
                placeholderAsValue -> placeholder.orEmpty()
                else -> ""
            }
        val shownWidth = measurer.measure(shown, textStyle).size.width
        val textWidth = with(LocalDensity.current) { shownWidth.toDp() }
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
            Box(Modifier.width(textWidth + LearnRunTheme.spacing.xxs).alignByBaseline()) {
                if (empty && placeholderAsValue && placeholder != null) {
                    Text(text = placeholder, style = textStyle.copy(color = colors.textDisabled), maxLines = 1)
                }
                innerTextField()
            }
            if (suffix != null && !showHint) {
                Text(
                    text = suffix,
                    style = LearnRunTheme.typography.label,
                    color = colors.textSecondary,
                    maxLines = 1,
                    modifier = Modifier.alignByBaseline(),
                )
            }
        }
    }
}

/**
 * 칸에 넣을 값. [filter]가 null을 돌려주면 null(이전 값 유지)이다. [maxLength]를 넘으면 이전 값이 이미 최대이고 한 글자만 늘었을 때
 * (치는 중) 버리고, 그 밖(붙여넣기·전체 바꾸기)은 최대에서 자른다.
 */
internal fun acceptInput(
    old: String,
    new: String,
    maxLength: Int?,
    filter: ((old: String, new: String) -> String?)?,
): String? {
    val filtered = if (filter == null) new else filter(old, new) ?: return null
    if (maxLength == null) return filtered
    val count = filtered.codePointCount(0, filtered.length)
    if (count <= maxLength) return filtered
    val oldCount = old.codePointCount(0, old.length)
    return if (oldCount >= maxLength && count == oldCount + 1) null else filtered.substring(0, filtered.offsetByCodePoints(0, maxLength))
}

@Preview(name = "라벨 · 글자 수 · 비어 있음 · 오류 · 낮은 칸")
@Composable
private fun LearnRunTextFieldPreview() {
    PreviewScreen {
        LearnRunTextField(value = "지현", onValueChange = {}, label = "닉네임", suffix = "2 / 12")
        LearnRunTextField(
            value = "",
            onValueChange = {},
            label = "목표 시간(분)",
            placeholder = "30",
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        LearnRunTextField(value = "1", onValueChange = {}, label = "닉네임", isError = true)
        LearnRunTextField(value = "", onValueChange = {}, placeholder = "예: 30", suffix = "분", minHeight = LearnRunTheme.sizes.touchTarget)
    }
}

@Preview(name = "글자 수 표시 · 여유 · 최대 · 비활성")
@Composable
private fun LearnRunTextFieldCounterPreview() {
    PreviewScreen {
        LearnRunTextField(value = "러너", onValueChange = {}, label = "닉네임", maxLength = 12, showCounter = true)
        LearnRunTextField(value = "가나다라마바사아자차카타", onValueChange = {}, label = "닉네임", maxLength = 12, showCounter = true)
        LearnRunTextField(value = "러너", onValueChange = {}, label = "닉네임", maxLength = 12, showCounter = true, enabled = false)
    }
}

@Preview(name = "값 옆 단위 · 빈 칸 안내 · 값 · 오류")
@Composable
private fun LearnRunTextFieldInlineSuffixPreview() {
    val height = LearnRunTheme.sizes.touchTarget
    PreviewScreen {
        LearnRunTextField(
            value = "",
            onValueChange = {},
            placeholder = "10~240분 · 5분 단위",
            suffix = "분",
            inlineSuffix = true,
            minHeight = height,
        )
        LearnRunTextField(
            value = "30",
            onValueChange = {},
            placeholder = "10~240분 · 5분 단위",
            suffix = "분",
            inlineSuffix = true,
            minHeight = height,
        )
        LearnRunTextField(
            value = "",
            onValueChange = {},
            placeholder = "1~42.195km · 0.1km 단위",
            suffix = "km",
            inlineSuffix = true,
            isError = true,
            errorText = "고정 거리를 넣어 주세요",
            minHeight = height,
        )
        LearnRunTextField(value = "21.0975", onValueChange = {}, suffix = "km", inlineSuffix = true, isError = true, minHeight = height)
    }
}

@Preview(name = "값 옆 단위 · 흐린 예상값 · 비활성")
@Composable
private fun LearnRunTextFieldInlineSuffixValuePlaceholderPreview() {
    val height = LearnRunTheme.sizes.touchTarget
    PreviewScreen {
        LearnRunTextField(
            value = "",
            onValueChange = {},
            placeholder = "28",
            suffix = "분",
            inlineSuffix = true,
            placeholderAsValue = true,
            minHeight = height,
        )
        LearnRunTextField(value = "", onValueChange = {
        }, placeholder = "–", suffix = "km", inlineSuffix = true, placeholderAsValue = true, minHeight = height)
        LearnRunTextField(value = "5", onValueChange = {}, suffix = "km", inlineSuffix = true, enabled = false, minHeight = height)
    }
}
