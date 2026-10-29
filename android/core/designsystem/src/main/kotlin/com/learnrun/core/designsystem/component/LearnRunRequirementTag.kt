package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 동의·권한 항목 이름 옆에 붙는 납작한 "필수/선택" 알약. lip 없이 옅은 면에 글자만 둔다.
 * [required]면 주요 색, 아니면 회색이다. [compact]는 권한 카드처럼 이름 줄이 낮을 때 쓴다.
 */
@Composable
fun LearnRunRequirementTag(
    text: String,
    required: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Row(
        modifier =
            modifier
                .clip(LearnRunTheme.shapes.pill)
                .background(if (required) colors.surfaceTint else colors.line)
                .padding(
                    horizontal = if (compact) spacing.sm else spacing.md,
                    vertical = if (compact) spacing.xxs / 2 else spacing.xxs,
                ),
    ) {
        Text(
            text = text,
            style = if (compact) LearnRunTheme.typography.micro else LearnRunTheme.typography.labelSmall,
            color = if (required) colors.primaryText else colors.textSecondary,
        )
    }
}

@Preview(name = "필수 · 선택 · 작게")
@Composable
private fun LearnRunRequirementTagPreview() {
    PreviewScreen {
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm)) {
            LearnRunRequirementTag("필수", required = true)
            LearnRunRequirementTag("선택", required = false)
            LearnRunRequirementTag("필수", required = true, compact = true)
            LearnRunRequirementTag("선택", required = false, compact = true)
        }
    }
}
