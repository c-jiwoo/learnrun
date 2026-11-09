package com.learnrun.core.designsystem.component

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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

/**
 * 여정 목표를 고르는 공용 UI(004 FR-010). 003 측정 결과 화면(첫 여정), 004 다음 목표 정하기, 002 설정 목표 화면이 같이 쓴다.
 * 늘리기·줄이기는 후보 하나(닿을 수 있는 가장 어려운 값 또는 넣은 목표)와 [directInput]을, 버티기는 이정표 후보 여러 개를 넘긴다.
 * 후보는 쉬운 값에서 어려운 값 순서다. [selectedIndex]는 고른 후보 번호이고, 직접 입력 값을 쓰는 중이면 범위 밖 수(-1)를 넘긴다.
 * [title]·[description]·[notice]는 있을 때만 그린다. [notice]는 넣은 목표가 이번 여정에서 닿기 어려울 때 같은 경고 한 줄이다.
 * [optionModifier]는 후보 줄, [inputModifier]는 입력 칸에 붙는다(test tag 등).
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
