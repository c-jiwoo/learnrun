package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 시작 화면 시안의 흰 카드. 공용 토큰으로 아랫단과 여백을 표현한다. */
@Composable
fun LearnRunCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val theme = LearnRunTheme
    Box(modifier.padding(bottom = theme.elevation.card.lip)) {
        Box(Modifier.matchParentSize().offset(y = theme.elevation.card.lip).background(theme.colors.cardLip, theme.shapes.card))
        Column(
            Modifier
                .fillMaxWidth()
                .dropShadow(
                    theme.shapes.card,
                    Shadow(
                        radius = theme.elevation.card.shadowBlur,
                        color = theme.elevation.card.shadowColor,
                        offset = DpOffset(0.dp, theme.elevation.card.shadowOffsetY),
                    ),
                ).background(theme.colors.surface, theme.shapes.card)
                .padding(theme.spacing.cardPadding),
            verticalArrangement = Arrangement.spacedBy(theme.spacing.md),
            content = content,
        )
    }
}

@Preview
@Composable
private fun CardPreview() {
    LearnRunTheme { LearnRunCard { Text("오늘 몸 상태", style = LearnRunTheme.typography.title) } }
}
