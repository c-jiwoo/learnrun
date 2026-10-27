package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 두꺼운 아랫단(lip)이 있는 흰 toy 카드. lip은 누르기 전후가 같다. 항목 사이 간격은 [verticalArrangement]로 정한다. */
@Composable
fun LearnRunCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(LearnRunTheme.spacing.cardPadding),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = LearnRunTheme.shapes.card
    Column(
        modifier =
            modifier
                .keycap(shape, LearnRunTheme.colors.cardLip, LearnRunTheme.elevation.card)
                .clip(shape)
                .background(LearnRunTheme.colors.surface)
                .padding(contentPadding),
        verticalArrangement = verticalArrangement,
        content = content,
    )
}

@Preview(name = "기본")
@Composable
private fun LearnRunCardPreview() {
    PreviewScreen {
        LearnRunCard(Modifier.fillMaxWidth()) {
            Text("오늘의 달리기", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
            Text("22분을 쉬지 않고 이어 달려요", style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
        }
    }
}

@Preview(name = "안쪽 여백 없음")
@Composable
private fun LearnRunCardNoPaddingPreview() {
    PreviewScreen {
        LearnRunCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues()) {
            Text("지도처럼 카드를 꽉 채우는 내용", style = LearnRunTheme.typography.body)
        }
    }
}
