package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 중간 목표 후보 하나. [label]은 목표 글("30분 동안 4.5km"), [description]은 단계 수 같은 보조 글이다. */
@Immutable
data class JourneyGoalOption(
    val label: String,
    val description: String? = null,
)

/**
 * 30단계로 여정 목표에 닿지 못할 때 이번 여정의 중간 목표를 하나 고르는 선택 UI(004 FR-010).
 * 003 측정 결과 화면(첫 여정)과 004 다음 목표 정하기(다음 여정)가 같이 쓴다. 후보는 쉬운 값에서 어려운 값 순서로 받고,
 * 기본 선택(가장 큰 값)은 부르는 쪽이 [selectedIndex]로 넘긴다. 후보가 없으면 부르는 쪽이 이 UI를 그리지 않는다.
 * [optionModifier]는 후보 줄에 붙는다(test tag 등).
 */
@Composable
fun JourneyGoalPicker(
    title: String,
    description: String,
    options: List<JourneyGoalOption>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    optionModifier: (Int) -> Modifier = { Modifier },
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        Text(
            text = title,
            color = colors.textPrimary,
            style = LearnRunTheme.typography.headline,
            modifier = Modifier.semantics { heading() },
        )
        Text(text = description, color = colors.textSecondary, style = LearnRunTheme.typography.bodySmall)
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
    }
}

private val previewOptions =
    listOf(
        JourneyGoalOption("30분 동안 4.5km", "27단계"),
        JourneyGoalOption("30분 동안 4.8km", "29단계"),
        JourneyGoalOption("30분 동안 5km", "30단계"),
    )

@Preview(name = "기본 선택 · 가장 큰 값")
@Composable
private fun JourneyGoalPickerDefaultPreview() {
    PreviewScreen {
        JourneyGoalPicker(
            title = "이번 여정의 중간 목표",
            description = "30단계로는 최종 목표 30분 동안 6km까지 닿지 않아요. 이번 여정에서 닿을 목표를 골라요.",
            options = previewOptions,
            selectedIndex = previewOptions.lastIndex,
            onSelect = {},
        )
    }
}

@Preview(name = "쉬운 값을 고름")
@Composable
private fun JourneyGoalPickerEasierPreview() {
    PreviewScreen {
        JourneyGoalPicker(
            title = "이번 여정의 중간 목표",
            description = "30단계로는 최종 목표 10km 50분까지 닿지 않아요. 이번 여정에서 닿을 목표를 골라요.",
            options = listOf(JourneyGoalOption("10km 62분"), JourneyGoalOption("10km 60분")),
            selectedIndex = 0,
            onSelect = {},
        )
    }
}

@Preview(name = "버티기 이정표")
@Composable
private fun JourneyGoalPickerHoldPreview() {
    PreviewScreen {
        JourneyGoalPicker(
            title = "이번 여정의 중간 목표",
            description = "30단계로는 쉬지 않고 30분까지 닿지 않아요. 이번 여정에서 닿을 목표를 골라요.",
            options = listOf(JourneyGoalOption("쉬지 않고 10분"), JourneyGoalOption("쉬지 않고 20분")),
            selectedIndex = 1,
            onSelect = {},
        )
    }
}
