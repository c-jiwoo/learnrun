package com.learnrun.core.designsystem.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 면 없이 글자만 있는 링크 버튼. 터치 영역은 `touchTarget` 이상으로 넓힌다. 비활성이면 `textDisabled`로 바꾼다. */
@Composable
fun LearnRunTextLink(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = LearnRunTheme.colors.primaryText,
) {
    Box(
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = LearnRunTheme.typography.label,
            color = if (enabled) color else LearnRunTheme.colors.textDisabled,
        )
    }
}

@Preview(name = "기본 · 주의 · 비활성")
@Composable
private fun LearnRunTextLinkPreview() {
    PreviewScreen {
        LearnRunTextLink("예약 취소", onClick = {})
        LearnRunTextLink("닫기", onClick = {}, color = LearnRunTheme.colors.cautionText)
        LearnRunTextLink("예약 취소", onClick = {}, enabled = false)
    }
}
