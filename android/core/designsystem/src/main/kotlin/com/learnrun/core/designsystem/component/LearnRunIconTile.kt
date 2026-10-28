package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.IconTileColors
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 그라데이션 면과 lip이 있는 아이콘 타일. 권한·배터리 안내에서 항목 머리에 둔다. 장식이라 아이콘 설명은 두지 않는다. */
@Composable
fun LearnRunIconTile(
    @DrawableRes icon: Int,
    colors: IconTileColors,
    modifier: Modifier = Modifier,
    size: Dp = LearnRunTheme.sizes.iconTile,
    // 작은 타일(iconKey 크기)은 둥근 네모로 두려면 shapes.iconKey를 넘긴다. 기본 16dp 반경은 작은 타일에서 원이 된다.
    shape: Shape = LearnRunTheme.shapes.iconTile,
) {
    Box(
        modifier =
            modifier
                .size(size)
                .keycap(shape, colors.lip, LearnRunTheme.elevation.key)
                .clip(shape)
                .background(colors.face.brush()),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = LearnRunTheme.colors.onAccent,
            modifier = Modifier.size(size * ICON_RATIO),
        )
    }
}

// 46dp 타일에 22dp 아이콘(controlIcon) 비율을 유지한다.
private const val ICON_RATIO = 22f / 46f

@Preview(name = "네 가지 색")
@Composable
private fun LearnRunIconTilePreview() {
    PreviewScreen {
        val colors = LearnRunTheme.colors
        LearnRunIconTile(R.drawable.ic_lucide_map_pin, colors.tileBlue)
        LearnRunIconTile(R.drawable.ic_lucide_activity, colors.tileGreen)
        LearnRunIconTile(R.drawable.ic_lucide_bell, colors.tileViolet)
        LearnRunIconTile(R.drawable.ic_lucide_zap, colors.tileAmber)
        LearnRunIconTile(
            R.drawable.ic_lucide_timer,
            colors.tileBlue,
            size = LearnRunTheme.sizes.iconKey,
            shape = LearnRunTheme.shapes.iconKey,
        )
    }
}
