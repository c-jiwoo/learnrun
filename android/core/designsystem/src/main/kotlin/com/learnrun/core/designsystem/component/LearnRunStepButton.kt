package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 면·lip 없이 아이콘만 있는 넘김 키(앨범 이전 달·다음 달). 뒤로 키([LearnRunRoundIconButton])와 헷갈리지 않게 흰 원형 면을 그리지 않고,
 * 아이콘은 `sizes.icon`·`textSecondary`로 옅게 그린다. 터치 영역은 `touchTarget` 이상이다. 막히면 누를 수 없고 `textDisabled`로 그린다.
 */
@Composable
fun LearnRunStepButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Box(
        modifier =
            modifier
                .minimumInteractiveComponentSize()
                .clip(LearnRunTheme.shapes.circle)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = contentDescription,
            tint = if (enabled) LearnRunTheme.colors.textSecondary else LearnRunTheme.colors.textDisabled,
            modifier = Modifier.size(LearnRunTheme.sizes.icon),
        )
    }
}

@Preview(name = "넘김 키 · 양쪽 열림")
@Composable
private fun LearnRunStepButtonPreview() {
    PreviewScreen {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
            LearnRunStepButton(R.drawable.ic_lucide_chevron_left, "이전 달", {})
            Text("2026년 10월", style = LearnRunTheme.typography.headlineSmall, color = LearnRunTheme.colors.textPrimary)
            LearnRunStepButton(R.drawable.ic_lucide_chevron_right, "다음 달", {})
        }
    }
}

@Preview(name = "넘김 키 · 다음 막힘")
@Composable
private fun LearnRunStepButtonDisabledPreview() {
    PreviewScreen {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
            LearnRunStepButton(R.drawable.ic_lucide_chevron_left, "이전 달", {})
            Text("2026년 11월", style = LearnRunTheme.typography.headlineSmall, color = LearnRunTheme.colors.textPrimary)
            LearnRunStepButton(R.drawable.ic_lucide_chevron_right, "다음 달", {}, enabled = false)
        }
    }
}
