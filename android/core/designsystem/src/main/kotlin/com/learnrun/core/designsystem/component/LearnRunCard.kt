package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 두꺼운 아랫단(lip)이 있는 흰 toy 카드. lip은 누르기 전후가 같다. 항목 사이 간격은 [verticalArrangement]로 정한다.
 * [onClick]이 있으면 카드 전체가 버튼이다(018 주간 리포트 짚어보기 카드). 눌림 표시는 카드 모양 안에만 그린다.
 * 누르는 카드는 바깥 `modifier`에 `clickable`을 붙이지 말고 [onClick]을 쓴다. 바깥에 붙이면 물결이 lip·모서리 밖까지 네모로 번진다.
 */
@Composable
fun LearnRunCard(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(LearnRunTheme.spacing.cardPadding),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = LearnRunTheme.shapes.card
    Column(
        modifier =
            modifier
                .keycap(shape, LearnRunTheme.colors.cardLip, LearnRunTheme.elevation.card)
                .clip(shape)
                .then(onClick?.let { Modifier.clickable(role = Role.Button, onClickLabel = onClickLabel, onClick = it) } ?: Modifier)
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

@Preview(name = "누르기")
@Composable
private fun LearnRunCardClickablePreview() {
    PreviewScreen {
        LearnRunCard(Modifier.fillMaxWidth(), onClick = {}) {
            Text("가장 좋았던 러닝", style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary)
            Text("누르면 그 기록 상세가 열려요", style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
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
