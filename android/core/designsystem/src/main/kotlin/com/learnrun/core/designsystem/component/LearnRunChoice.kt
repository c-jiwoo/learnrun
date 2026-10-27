package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 시안의 세그먼트 선택 영역. 선택 정책과 표시 문구는 호출 화면이 정한다. */
@Composable
fun LearnRunChoiceGroup(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier
            .selectableGroup()
            .background(LearnRunTheme.colors.surfaceSunken, LearnRunTheme.shapes.segment)
            .padding(LearnRunTheme.spacing.xxs),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
        content = content,
    )
}

@Composable
fun LearnRunChoiceButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = true,
    multiple: Boolean = false,
    enabled: Boolean = true,
) {
    val shape = LearnRunTheme.shapes.segmentOption
    val face =
        if (selected && accent) {
            Modifier.background(LearnRunTheme.colors.primary.brush(), shape)
        } else {
            Modifier.background(if (selected) LearnRunTheme.colors.surface else LearnRunTheme.colors.surfaceSunken, shape)
        }
    Box(
        modifier
            .heightIn(min = LearnRunTheme.sizes.touchTarget)
            .then(if (selected) Modifier.shadow(LearnRunTheme.elevation.key.lip, shape) else Modifier)
            .then(face)
            .clip(shape)
            .then(
                if (multiple) {
                    Modifier.toggleable(selected, enabled = enabled, role = Role.Checkbox, onValueChange = { onClick() })
                } else {
                    Modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
                },
            ).padding(horizontal = LearnRunTheme.spacing.sm, vertical = LearnRunTheme.spacing.md),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = LearnRunTheme.typography.label,
            color =
                if (!enabled) {
                    LearnRunTheme.colors.textDisabled
                } else if (selected &&
                    accent
                ) {
                    LearnRunTheme.colors.onAccent
                } else if (selected) {
                    LearnRunTheme.colors.textPrimary
                } else {
                    LearnRunTheme.colors.textSecondary
                },
        )
    }
}

@Preview
@Composable
private fun ChoicePreview() {
    LearnRunTheme {
        LearnRunChoiceGroup {
            LearnRunChoiceButton("없어요", true, {}, Modifier.weight(1f), accent = false)
            LearnRunChoiceButton("있어요", false, {}, Modifier.weight(1f), accent = false)
        }
    }
}

@Preview
@Composable
private fun FatiguePreview() {
    LearnRunTheme {
        LearnRunChoiceGroup {
            (1..5).forEach { LearnRunChoiceButton(it.toString(), it == 2, {}, Modifier.weight(1f)) }
        }
    }
}
