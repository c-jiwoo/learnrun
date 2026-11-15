package com.learnrun.core.designsystem.component

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 여정 목표 후보 하나. [label]은 목표 글("5km 28분"), [description]은 단계 수 같은 보조 글이다. */
@Immutable
data class JourneyGoalOption(
    val label: String,
    val description: String? = null,
)

/**
 * 직접 입력 칸의 단위(004 FR-010). 기록·시간은 분 단위 정수, 거리는 0.1km 단위다.
 * [filter]는 입력 글자를 단위에 맞게 거른다. 범위 검사와 값 변환은 부르는 쪽이 한다.
 */
enum class JourneyGoalInputUnit(
    @param:StringRes val suffix: Int,
    val keyboardType: KeyboardType,
) {
    /** 기록(줄이기)·시간(늘리기 시간 고정·버티기) 분. 초는 받지 않는다. */
    MINUTES(R.string.journey_goal_unit_minutes, KeyboardType.Number),

    /** 거리 km, 소수 첫째 자리까지. */
    KILOMETERS(R.string.journey_goal_unit_kilometers, KeyboardType.Decimal),
    ;

    /**
     * 숫자가 아닌 글자를 지우고 자릿수를 자른다. 분은 숫자 3자리까지,
     * km는 정수 3자리와 소수점 하나, 소수 1자리까지 남긴다(`,`는 `.`로 읽는다).
     */
    fun filter(raw: String): String =
        when (this) {
            MINUTES -> {
                raw.filter(Char::isDigit).take(MAX_INTEGER_DIGITS)
            }

            KILOMETERS -> {
                val cleaned = raw.replace(',', '.').filter { it.isDigit() || it == '.' }
                val dot = cleaned.indexOf('.')
                if (dot < 0) {
                    cleaned.take(MAX_INTEGER_DIGITS)
                } else {
                    val whole = cleaned.substring(0, dot).take(MAX_INTEGER_DIGITS)
                    val fraction = cleaned.substring(dot + 1).filter(Char::isDigit).take(1)
                    "$whole.$fraction"
                }
            }
        }

    private companion object {
        const val MAX_INTEGER_DIGITS = 3
    }
}

/**
 * 후보 아래 직접 입력 칸. [value]는 지금 입력 글, [rangeText]는 닿을 수 있는 범위 안내("28~37분 사이로 넣어 주세요"),
 * [errorText]를 주면 칸이 오류 상태가 되고 그 문구를 칸 아래에 둔다. [onValueChange]는 [unit]으로 거른 글을 받는다.
 * 유효한 값이 들어오면 부르는 쪽이 후보 선택을 풀고(`selectedIndex = -1`) 그 값을 여정 목표로 쓴다.
 */
data class JourneyGoalDirectInput(
    val value: String,
    val onValueChange: (String) -> Unit,
    val unit: JourneyGoalInputUnit,
    val rangeText: String,
    val label: String? = null,
    val placeholder: String? = null,
    val errorText: String? = null,
)

/** 조절기 시작 값 표시. 넣은 목표가 닿으면 [MY_GOAL], 아니면 늘리기 [FARTHEST]·줄이기 [FASTEST]다. */
enum class JourneyGoalStepTag(
    @param:StringRes val text: Int,
) {
    MY_GOAL(R.string.journey_goal_step_tag_my_goal),
    FARTHEST(R.string.journey_goal_step_tag_farthest),
    FASTEST(R.string.journey_goal_step_tag_fastest),
}

/**
 * 늘리기·줄이기 여정 목표 +/− 조절기(004 FR-010, 2026-11-10). 후보·직접 입력 대신 쓴다.
 * [value]는 큰 글 값("6.5km", "23분"), [prefix]는 그 위 작은 글("30분 동안", "5km를")이다.
 * [easyEnd]·[hardEnd]는 양 끝 값 글이고, [tag]는 [showTag]일 때만 두 끝 값 사이에 보인다(숨겨도 자리는 남겨 높이가 바뀌지 않는다).
 * −는 [onEasier](한 칸 쉽게), +는 [onHarder](한 칸 어렵게)이고 끝에 닿은 쪽은 끈다.
 * [testTagPrefix]가 있으면 `_minus`·`_value`·`_plus`·`_tag`를 붙인 test tag를 단다.
 */
data class JourneyGoalStepper(
    val value: String,
    val prefix: String?,
    val easyEnd: String,
    val hardEnd: String,
    val tag: JourneyGoalStepTag,
    val showTag: Boolean,
    val canEasier: Boolean,
    val canHarder: Boolean,
    val onEasier: () -> Unit,
    val onHarder: () -> Unit,
    val testTagPrefix: String? = null,
)

/**
 * 여정 목표를 고르는 공용 UI(004 FR-010). 003 측정 결과 화면(첫 여정), 004 다음 목표 정하기, 002 설정 목표 화면이 같이 쓴다.
 * 늘리기·줄이기는 후보 하나(닿을 수 있는 가장 어려운 값 또는 넣은 목표)와 [directInput]을, 버티기는 이정표 후보 여러 개를 넘긴다.
 * 후보는 쉬운 값에서 어려운 값 순서다. [selectedIndex]는 고른 후보 번호이고, 직접 입력 값을 쓰는 중이면 범위 밖 수(-1)를 넘긴다.
 * [title]·[description]·[notice]는 있을 때만 그린다. [notice]는 넣은 목표가 이번 여정에서 닿기 어렵거나 1단계보다 쉬워 바꿨을 때 같은 경고 한 줄이다.
 * [optionModifier]는 후보 줄, [inputModifier]는 입력 칸에 붙는다(test tag 등).
 * [stepper]가 있으면(늘리기·줄이기, 2026-11-10) 후보와 직접 입력 대신 +/− 조절기 하나를 그린다.
 */
@Composable
fun JourneyGoalPicker(
    options: List<JourneyGoalOption>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    description: String? = null,
    notice: String? = null,
    directInput: JourneyGoalDirectInput? = null,
    optionModifier: (Int) -> Modifier = { Modifier },
    inputModifier: Modifier = Modifier,
    stepper: JourneyGoalStepper? = null,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val typography = LearnRunTheme.typography
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        if (title != null) {
            Text(
                text = title,
                color = colors.textPrimary,
                style = typography.headline,
                modifier = Modifier.semantics { heading() },
            )
        }
        if (description != null) {
            Text(text = description, color = colors.textSecondary, style = typography.bodySmall)
        }
        if (notice != null) {
            Text(text = notice, color = colors.cautionText, style = typography.bodySmall)
        }
        if (stepper != null) {
            JourneyGoalStepperCard(stepper)
            return@Column
        }
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            options.forEachIndexed { index, option ->
                LearnRunChoiceRow(
                    title = option.label,
                    selected = index == selectedIndex,
                    onClick = { onSelect(index) },
                    description = option.description,
                    modifier = optionModifier(index),
                )
            }
        }
        if (directInput != null) {
            val unit = directInput.unit
            LearnRunTextField(
                value = directInput.value,
                onValueChange = { directInput.onValueChange(unit.filter(it)) },
                label = directInput.label,
                modifier = inputModifier.fillMaxWidth(),
                placeholder = directInput.placeholder,
                suffix = stringResource(unit.suffix),
                errorText = directInput.errorText,
                keyboardOptions = KeyboardOptions(keyboardType = unit.keyboardType, imeAction = ImeAction.Done),
                minHeight = LearnRunTheme.sizes.touchTarget,
            )
            Text(text = directInput.rangeText, color = colors.textSecondary, style = typography.caption)
        }
    }
}

/** 흰 카드 안에 − / 값 / + 한 줄, 그 아래 "쉬움 ○ · [표시] · 어려움 ○" 한 줄. */
@Composable
private fun JourneyGoalStepperCard(stepper: JourneyGoalStepper) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val typography = LearnRunTheme.typography

    fun tag(suffix: String): Modifier = stepper.testTagPrefix?.let { Modifier.testTag("${it}_$suffix") } ?: Modifier
    LearnRunCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LearnRunSquareKey(
                    icon = R.drawable.ic_lucide_minus,
                    contentDescription = stringResource(R.string.journey_goal_step_easier),
                    onClick = stepper.onEasier,
                    enabled = stepper.canEasier,
                    modifier = tag("minus"),
                )
                Column(
                    modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {}.then(tag("value")),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (stepper.prefix != null) {
                        Text(text = stepper.prefix, color = colors.textSecondary, style = typography.labelSmall)
                    }
                    Text(
                        text = stepper.value,
                        color = colors.primaryText,
                        style = typography.numberTitle,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                    )
                }
                LearnRunSquareKey(
                    icon = R.drawable.ic_lucide_plus,
                    contentDescription = stringResource(R.string.journey_goal_step_harder),
                    onClick = stepper.onHarder,
                    style = LearnRunKeycapStyle.PRIMARY,
                    enabled = stepper.canHarder,
                    modifier = tag("plus"),
                )
            }
            // 표시를 숨겨도 자리는 남겨 값을 바꿀 때 카드 높이가 그대로다.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.journey_goal_step_easy_end, stepper.easyEnd),
                    color = colors.textSecondary,
                    style = typography.caption,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                LearnRunTag(
                    text = stringResource(stepper.tag.text),
                    modifier = Modifier.alpha(if (stepper.showTag) 1f else 0f).then(if (stepper.showTag) tag("tag") else Modifier),
                )
                Text(
                    text = stringResource(R.string.journey_goal_step_hard_end, stepper.hardEnd),
                    color = colors.textSecondary,
                    style = typography.caption,
                    maxLines = 1,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private fun previewStepper(
    value: String,
    tag: JourneyGoalStepTag,
    showTag: Boolean,
    canEasier: Boolean,
    canHarder: Boolean,
    prefix: String = "30분 동안",
    easyEnd: String = "4.5km",
    hardEnd: String = "6.5km",
) = JourneyGoalStepper(
    value = value,
    prefix = prefix,
    easyEnd = easyEnd,
    hardEnd = hardEnd,
    tag = tag,
    showTag = showTag,
    canEasier = canEasier,
    canHarder = canHarder,
    onEasier = {},
    onHarder = {},
)

@Preview(name = "조절기 · 못 닿음 · 가장 먼 거리")
@Composable
private fun JourneyGoalStepperFarthestPreview() {
    PreviewScreen {
        JourneyGoalPicker(
            title = "이번 여정 목표를 골라요",
            notice = "넣은 목표 10km는 30단계 안에 닿기 어려워요",
            options = emptyList(),
            selectedIndex = -1,
            onSelect = {},
            stepper = previewStepper("6.5km", JourneyGoalStepTag.FARTHEST, showTag = true, canEasier = true, canHarder = false),
        )
    }
}

@Preview(name = "조절기 · 닿음 · 내 목표")
@Composable
private fun JourneyGoalStepperMyGoalPreview() {
    PreviewScreen {
        JourneyGoalPicker(
            title = "내 목표",
            options = emptyList(),
            selectedIndex = -1,
            onSelect = {},
            stepper =
                previewStepper("5km", JourneyGoalStepTag.MY_GOAL, showTag = true, canEasier = false, canHarder = true, easyEnd = "5km"),
        )
    }
}

@Preview(name = "조절기 · 값 바꿈 · 표시 숨김")
@Composable
private fun JourneyGoalStepperMovedPreview() {
    PreviewScreen {
        JourneyGoalPicker(
            title = "내 목표",
            options = emptyList(),
            selectedIndex = -1,
            onSelect = {},
            stepper = previewStepper("5.5km", JourneyGoalStepTag.FARTHEST, showTag = false, canEasier = true, canHarder = true),
        )
    }
}

@Preview(name = "조절기 · 줄이기 · 가장 빠른 기록")
@Composable
private fun JourneyGoalStepperFastestPreview() {
    PreviewScreen {
        JourneyGoalPicker(
            title = "이번 여정 목표를 골라요",
            options = emptyList(),
            selectedIndex = -1,
            onSelect = {},
            stepper =
                previewStepper(
                    "23분",
                    JourneyGoalStepTag.FASTEST,
                    showTag = true,
                    canEasier = true,
                    canHarder = false,
                    prefix = "5km를",
                    easyEnd = "35분",
                    hardEnd = "23분",
                ),
        )
    }
}

private val holdOptions =
    listOf(
        JourneyGoalOption("쉬지 않고 10분", "18단계"),
        JourneyGoalOption("쉬지 않고 20분", "30단계"),
    )

@Preview(name = "후보 하나 · 골라 둠")
@Composable
private fun JourneyGoalPickerSinglePreview() {
    PreviewScreen {
        JourneyGoalPicker(
            title = "내 목표",
            options = listOf(JourneyGoalOption("5km 28분")),
            selectedIndex = 0,
            onSelect = {},
            directInput =
                JourneyGoalDirectInput(
                    value = "",
                    onValueChange = {},
                    unit = JourneyGoalInputUnit.MINUTES,
                    rangeText = "28~37분 사이로 넣어 주세요",
                    label = "직접 넣기",
                    placeholder = "예: 30",
                ),
        )
    }
}

@Preview(name = "직접 입력 · 범위 안")
@Composable
private fun JourneyGoalPickerDirectValidPreview() {
    PreviewScreen {
        JourneyGoalPicker(
            title = "내 목표",
            options = listOf(JourneyGoalOption("30분 동안 5km")),
            selectedIndex = -1,
            onSelect = {},
            directInput =
                JourneyGoalDirectInput(
                    value = "4.6",
                    onValueChange = {},
                    unit = JourneyGoalInputUnit.KILOMETERS,
                    rangeText = "4.1~5km 사이로 넣어 주세요",
                    label = "직접 넣기",
                ),
        )
    }
}

@Preview(name = "직접 입력 · 범위 밖 오류")
@Composable
private fun JourneyGoalPickerDirectErrorPreview() {
    PreviewScreen {
        JourneyGoalPicker(
            title = "내 목표",
            options = listOf(JourneyGoalOption("5km 28분")),
            selectedIndex = -1,
            onSelect = {},
            directInput =
                JourneyGoalDirectInput(
                    value = "25",
                    onValueChange = {},
                    unit = JourneyGoalInputUnit.MINUTES,
                    rangeText = "28~37분 사이로 넣어 주세요",
                    label = "직접 넣기",
                    errorText = "이번 여정에서 닿을 수 있는 범위 밖이에요",
                ),
        )
    }
}

@Preview(name = "버티기 이정표 여러 개")
@Composable
private fun JourneyGoalPickerHoldPreview() {
    PreviewScreen {
        JourneyGoalPicker(
            title = "이번 여정의 중간 목표",
            description = "30단계로는 쉬지 않고 30분까지 닿지 않아요. 이번 여정에서 닿을 목표를 골라요.",
            options = holdOptions,
            selectedIndex = holdOptions.lastIndex,
            onSelect = {},
        )
    }
}

@Preview(name = "경고 한 줄 · 제목")
@Composable
private fun JourneyGoalPickerNoticePreview() {
    PreviewScreen {
        JourneyGoalPicker(
            title = "내 목표",
            notice = "넣은 목표는 이번 여정에서 닿기 어려워요",
            options = listOf(JourneyGoalOption("10km 60분")),
            selectedIndex = 0,
            onSelect = {},
            directInput =
                JourneyGoalDirectInput(
                    value = "",
                    onValueChange = {},
                    unit = JourneyGoalInputUnit.MINUTES,
                    rangeText = "60~75분 사이로 넣어 주세요",
                    label = "직접 넣기",
                ),
        )
        JourneyGoalPicker(
            title = "목표를 이뤘어요! 새 목표를 정해요",
            options = listOf(JourneyGoalOption("5km 26분")),
            selectedIndex = 0,
            onSelect = {},
            directInput =
                JourneyGoalDirectInput(
                    value = "",
                    onValueChange = {},
                    unit = JourneyGoalInputUnit.MINUTES,
                    rangeText = "27~31분 사이로 넣어 주세요",
                ),
        )
    }
}
