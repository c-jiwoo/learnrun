package com.learnrun.feature.onboarding

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.learnrun.core.designsystem.component.LearnRunChoiceRow

/** 하나만 고르는 선택 옵션. 같은 질문의 옵션은 `Modifier.selectableGroup()` 안에 둔다. */
@Composable
internal fun OnboardingOption(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    LearnRunChoiceRow(title = text, selected = selected, onClick = onClick, modifier = modifier, enabled = enabled)
}
