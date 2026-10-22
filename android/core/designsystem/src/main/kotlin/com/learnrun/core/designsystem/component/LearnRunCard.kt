package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * toy 카드(DESIGN.md 공용 UI `LearnRunCard`). 흰 면 아래에 같은 모양의 `cardLip`을 `elevation.card.lip` 두께만큼 깐다.
 * 퍼지는 그림자는 아직 그리지 않는다. 카드 안 항목 간격은 `spacing.sm`이다.
 */
@Composable
fun LearnRunCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.card
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .background(colors.cardLip, shape)
                .padding(bottom = LearnRunTheme.elevation.card.lip),
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(colors.surface, shape)
                    .padding(LearnRunTheme.spacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
            content = content,
        )
    }
}

@Preview(name = "카드 · 기본", widthDp = 390, showBackground = true, backgroundColor = 0xFFF7F8FF)
@Composable
private fun LearnRunCardPreview() {
    LearnRunTheme(darkTheme = false) {
        LearnRunCard(modifier = Modifier.padding(LearnRunTheme.spacing.screenHorizontal)) {
            Text(text = "다음에 고칠 점", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
            Text(text = "지금처럼 달려요.", style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textSecondary)
        }
    }
}
