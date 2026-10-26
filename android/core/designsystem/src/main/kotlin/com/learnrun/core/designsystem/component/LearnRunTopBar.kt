package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 뒤로 버튼과 제목(DESIGN.md 공용 UI `LearnRunTopBar`). 뒤로 버튼은 `roundButton` 원형 키에 `keyLip`을 깐다.
 * 아랫단까지 합친 높이가 `touchTarget`이 되도록 lip은 `elevation.key.lip`을 쓴다.
 */
@Composable
fun LearnRunTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backButtonModifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md),
    ) {
        BackKey(onBack = onBack, modifier = backButtonModifier)
        Text(text = title, style = LearnRunTheme.typography.headline, color = LearnRunTheme.colors.textPrimary)
    }
}

@Composable
private fun BackKey(
    onBack: () -> Unit,
    modifier: Modifier,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.circle
    Box(
        modifier =
            modifier
                .clip(shape)
                .clickable(role = Role.Button, onClick = onBack)
                .background(colors.keyLip, shape)
                .padding(bottom = LearnRunTheme.elevation.key.lip),
    ) {
        Box(
            modifier = Modifier.size(LearnRunTheme.sizes.roundButton).background(colors.surface, shape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_lucide_chevron_left),
                contentDescription = stringResource(R.string.top_bar_back),
                modifier = Modifier.size(LearnRunTheme.sizes.icon),
                tint = colors.textPrimary,
            )
        }
    }
}

@Preview(name = "상단 바 · 기본", widthDp = 390, showBackground = true, backgroundColor = 0xFFF7F8FF)
@Composable
private fun LearnRunTopBarPreview() {
    LearnRunTheme(darkTheme = false) {
        LearnRunTopBar(title = "연결", onBack = {}, modifier = Modifier.padding(LearnRunTheme.spacing.xl))
    }
}
