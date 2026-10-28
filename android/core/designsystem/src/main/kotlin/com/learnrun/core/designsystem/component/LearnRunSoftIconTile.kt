package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 옅은 면에 색 아이콘을 올린 작은 타일. 아래쪽에 안으로 들어간 lip 한 줄을 깔아 살짝 눌린 칸처럼 보인다.
 * 안내 카드 머리(깃발)나 설정 행 앞(알림·시간)에 둔다. 장식이라 아이콘 설명은 두지 않는다.
 */
@Composable
fun LearnRunSoftIconTile(
    @DrawableRes icon: Int,
    background: Color,
    lip: Color,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = LearnRunTheme.sizes.iconKey,
) {
    val shape = LearnRunTheme.shapes.iconKey
    Box(modifier = modifier.size(size).clip(shape).background(lip), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(bottom = LearnRunTheme.elevation.option.lip)
                .clip(shape)
                .background(background),
        )
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(LearnRunTheme.sizes.icon),
        )
    }
}

@Preview(name = "깃발 · 알림")
@Composable
private fun LearnRunSoftIconTilePreview() {
    PreviewScreen {
        val colors = LearnRunTheme.colors
        Row(horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.md)) {
            LearnRunSoftIconTile(R.drawable.ic_lucide_flag, colors.cautionBackground, colors.cautionLip, colors.danger.end)
            LearnRunSoftIconTile(R.drawable.ic_lucide_bell, colors.surfaceTint, colors.cardLip, colors.primaryText)
        }
    }
}
