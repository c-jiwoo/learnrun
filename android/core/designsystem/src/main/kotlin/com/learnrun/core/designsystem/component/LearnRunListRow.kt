package com.learnrun.core.designsystem.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 목록 한 줄(014 친구·요청·차단 목록에서 처음 쓴다). 왼쪽에 [title]과 [supporting], 오른쪽 끝에 [trailing] 버튼 등을 둔다.
 * [onClick]이 있으면 행 전체가 눌린다. 카드 안에 넣는 것을 기본으로 해서 바탕색을 칠하지 않는다.
 */
@Composable
fun LearnRunListRow(
    title: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = LearnRunTheme.sizes.touchTarget)
                .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .padding(vertical = spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.md),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
            Text(
                text = title,
                style = LearnRunTheme.typography.title,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (supporting != null) {
                Text(text = supporting, style = LearnRunTheme.typography.caption, color = colors.textSecondary)
            }
        }
        trailing?.invoke(this)
    }
}

@Preview(name = "제목만", widthDp = 390, showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun LearnRunListRowTitlePreview() {
    LearnRunTheme(darkTheme = false) { LearnRunListRow(title = "민지") }
}

@Preview(name = "보조 문구 · 버튼", widthDp = 390, showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun LearnRunListRowActionsPreview() {
    LearnRunTheme(darkTheme = false) {
        LearnRunListRow(title = "서준", supporting = "친구 요청을 보냈어요") {
            LearnRunTextButton(text = "거절", onClick = {})
            LearnRunTextButton(text = "수락", onClick = {})
        }
    }
}

@Preview(name = "긴 이름 · 눌림", widthDp = 390, showBackground = true, backgroundColor = 0xFFFFFFFF)
@Composable
private fun LearnRunListRowLongPreview() {
    LearnRunTheme(darkTheme = false) {
        LearnRunListRow(title = "아주아주아주긴닉네임열두", supporting = "요청 보냄", onClick = {})
    }
}
