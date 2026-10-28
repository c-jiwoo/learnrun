package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 카드 구석에 두는 작은 흰 원형 키(안내 닫기 등). 보이는 크기는 [size](기본 `iconKey`)이고,
 * 카드 높이를 늘리지 않게 터치 영역을 따로 키우지 않는다. 카드 모서리처럼 손가락이 닿기 쉬운 곳에만 쓴다.
 * [face]로 면 색을 바꾼다(전체 여정 뒤로 키처럼 옅은 파랑).
 */
@Composable
fun LearnRunSmallRoundIconButton(
    @DrawableRes icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = LearnRunTheme.sizes.iconKey,
    face: Color = LearnRunTheme.colors.surface,
    lip: Boolean = true,
) {
    val shape = LearnRunTheme.shapes.circle
    Box(
        modifier =
            modifier
                .size(size)
                .then(if (lip) Modifier.keycap(shape, LearnRunTheme.colors.keyLip, LearnRunTheme.elevation.iconKey) else Modifier)
                .clip(shape)
                .background(face)
                .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = contentDescription,
            tint = LearnRunTheme.colors.textPrimary,
            modifier = Modifier.size(size * ICON_RATIO),
        )
    }
}

// 32dp 키에 16dp 아이콘(원본 안내 닫기 키) 비율.
private const val ICON_RATIO = 0.5f

@Preview(name = "닫기 · 뒤로")
@Composable
private fun LearnRunSmallRoundIconButtonPreview() {
    PreviewScreen {
        LearnRunSmallRoundIconButton(R.drawable.ic_lucide_x, "닫기", onClick = {})
        LearnRunSmallRoundIconButton(
            R.drawable.ic_lucide_chevron_left,
            "뒤로",
            onClick = {},
            size = LearnRunTheme.sizes.roundButton,
            face = LearnRunTheme.colors.surfaceTint,
            lip = false,
        )
    }
}
