package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 라벨을 포함한 행 전체를 하나의 스위치로 읽고 조작한다. */
@Composable
fun LearnRunToggle(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LearnRunTheme.colors
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = LearnRunTheme.sizes.touchTarget)
                .clip(LearnRunTheme.shapes.inset)
                .background(colors.field)
                .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
                .padding(horizontal = LearnRunTheme.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = if (enabled) colors.textPrimary else colors.textDisabled,
            style = LearnRunTheme.typography.label,
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
            modifier = Modifier.clearAndSetSemantics {},
            colors =
                SwitchDefaults.colors(
                    checkedThumbColor = colors.onAccent,
                    checkedTrackColor = colors.primary.mid,
                    checkedBorderColor = colors.primaryText,
                    uncheckedThumbColor = colors.textSecondary,
                    uncheckedTrackColor = colors.surfaceSunken,
                    uncheckedBorderColor = colors.textSecondary,
                    disabledCheckedThumbColor = colors.surface,
                    disabledCheckedTrackColor = colors.textDisabled,
                    disabledCheckedBorderColor = colors.textDisabled,
                    disabledUncheckedThumbColor = colors.textDisabled,
                    disabledUncheckedTrackColor = colors.surfaceSunken,
                    disabledUncheckedBorderColor = colors.textDisabled,
                ),
        )
    }
}

@Preview(name = "켜짐")
@Composable
private fun LearnRunToggleOnPreview() {
    LearnRunTheme { LearnRunToggle("자동 일시정지", checked = true, onCheckedChange = {}) }
}

@Preview(name = "꺼짐")
@Composable
private fun LearnRunToggleOffPreview() {
    LearnRunTheme { LearnRunToggle("자동 일시정지", checked = false, onCheckedChange = {}) }
}

@Preview(name = "비활성 · 켜짐")
@Composable
private fun LearnRunToggleDisabledOnPreview() {
    LearnRunTheme { LearnRunToggle("자동 일시정지", checked = true, onCheckedChange = {}, enabled = false) }
}

@Preview(name = "비활성 · 꺼짐")
@Composable
private fun LearnRunToggleDisabledOffPreview() {
    LearnRunTheme { LearnRunToggle("자동 일시정지", checked = false, onCheckedChange = {}, enabled = false) }
}
