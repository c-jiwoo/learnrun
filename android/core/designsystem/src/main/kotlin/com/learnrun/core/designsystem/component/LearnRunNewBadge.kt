package com.learnrun.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 아직 열어 보지 않은 항목 옆에 붙는 "새" 표시(018 주간 리포트 목록의 "새 리포트"). 주요 강조색 작은 알약이고 누를 수 없다. 한 번 열면 부르는 쪽이
 * [visible]을 false로 바꿔 자리를 비운다. 문구는 부르는 쪽 문자열 리소스로 넘긴다.
 */
@Composable
fun LearnRunNewBadge(
    text: String,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
) {
    if (!visible) return
    LearnRunStatusPill(
        text = text,
        modifier = modifier,
        tone = LearnRunStatusPillTone.PRIMARY,
        small = true,
    )
}

@Preview(name = "새 항목")
@Composable
private fun LearnRunNewBadgePreview() {
    PreviewScreen { LearnRunNewBadge(text = "새 리포트") }
}

@Preview(name = "목록 줄 옆 · 읽음/안 읽음")
@Composable
private fun LearnRunNewBadgeRowPreview() {
    PreviewScreen {
        listOf(true, false).forEach { isNew ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "10월 19일 ~ 10월 25일", style = LearnRunTheme.typography.body, color = LearnRunTheme.colors.textPrimary)
                LearnRunNewBadge(text = "새 리포트", visible = isNew)
            }
        }
    }
}

@Preview(name = "큰 글꼴", fontScale = 1.5f)
@Composable
private fun LearnRunNewBadgeLargeFontPreview() {
    PreviewScreen { LearnRunNewBadge(text = "새 리포트") }
}
