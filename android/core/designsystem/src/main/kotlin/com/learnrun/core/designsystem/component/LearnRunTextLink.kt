package com.learnrun.core.designsystem.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 면 없이 글자만 있는 링크 버튼. 터치 영역은 `touchTarget` 이상으로 넓히고 눌림은 알약 모양으로 그린다. 비활성이면 `textDisabled`로 바꾼다. */
@Composable
fun LearnRunTextLink(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = LearnRunTheme.colors.primaryText,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = LearnRunTheme.typography.label,
            color = if (enabled) color else LearnRunTheme.colors.textDisabled,
        )
        // 눌림 물결은 터치 영역 네모 대신 알약 모양 안에만 그린다. 글자는 자르지 않는다(S15P31E104-670).
        ShapedPressIndication(interaction, LearnRunTheme.shapes.pill)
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
