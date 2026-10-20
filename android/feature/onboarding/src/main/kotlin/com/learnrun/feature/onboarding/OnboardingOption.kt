package com.learnrun.feature.onboarding

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role

/** 하나만 고르는 선택 옵션. 같은 질문의 옵션은 `Modifier.selectableGroup()` 안에 둔다. */
@Composable
internal fun OnboardingOption(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = OnboardingDimens.optionMinHeight)
                .selectable(selected = selected, enabled = enabled, onClick = onClick, role = Role.RadioButton),
        shape = RoundedCornerShape(OnboardingDimens.optionRadius),
        color = if (selected) colors.primaryContainer else colors.surfaceVariant,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
        border = if (selected) BorderStroke(OnboardingDimens.selectedBorder, colors.primary) else null,
    ) {
        Column(modifier = Modifier.padding(OnboardingDimens.optionPadding)) {
            Text(text = text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
