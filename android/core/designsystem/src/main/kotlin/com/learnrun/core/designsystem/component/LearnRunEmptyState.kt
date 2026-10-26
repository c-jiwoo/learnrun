package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 목록이 비었을 때 안내(014 친구 목록에서 처음 쓴다). 가운데 정렬한 [title]·[body]와 선택 버튼 하나를 둔다.
 * 이모지·그림은 넣지 않는다(DESIGN.md 아이콘).
 */
@Composable
fun LearnRunEmptyState(
    title: String,
    modifier: Modifier = Modifier,
    body: String? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = spacing.xxl, horizontal = spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        Text(text = title, style = LearnRunTheme.typography.title, color = colors.textPrimary, textAlign = TextAlign.Center)
        if (body != null) {
            Text(text = body, style = LearnRunTheme.typography.bodySmall, color = colors.textSecondary, textAlign = TextAlign.Center)
        }
        if (actionText != null && onAction != null) {
            LearnRunSecondaryButton(text = actionText, onClick = onAction, modifier = Modifier.padding(top = spacing.xs))
        }
    }
}

@Preview(name = "제목만", widthDp = 390, showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun LearnRunEmptyStateTitlePreview() {
    LearnRunTheme(darkTheme = false) { LearnRunEmptyState(title = "받은 요청이 없어요") }
}

@Preview(name = "설명 · 버튼", widthDp = 390, showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun LearnRunEmptyStateActionPreview() {
    LearnRunTheme(darkTheme = false) {
        LearnRunEmptyState(
            title = "아직 친구가 없어요",
            body = "내 코드를 보내거나 친구 코드를 입력해 보세요",
            actionText = "친구 추가",
            onAction = {},
        )
    }
}
