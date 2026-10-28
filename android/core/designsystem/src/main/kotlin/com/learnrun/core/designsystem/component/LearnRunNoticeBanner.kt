package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 화면 위쪽에 잠깐 띄우는 주의 안내(오프라인 등). 옅은 노랑 카드에 둥근 네모 아이콘 타일, 제목과 [badge], 한 줄 설명, 닫기 키를 둔다.
 * 바뀌면 화면 읽기 프로그램이 읽도록 live region으로 둔다.
 */
@Composable
fun LearnRunNoticeBanner(
    @DrawableRes icon: Int,
    title: String,
    body: String,
    dismissDescription: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    val shape = LearnRunTheme.shapes.card
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite }
                .keycap(shape, colors.warningLip, LearnRunTheme.elevation.card)
                .clip(shape)
                .background(colors.noticeBackground)
                .padding(start = spacing.md, end = spacing.sm, top = spacing.md, bottom = spacing.md),
        horizontalArrangement = Arrangement.spacedBy(spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LearnRunIconTile(
            icon = icon,
            colors = colors.tileAmber,
            size = LearnRunTheme.sizes.noticeTile,
            shape = LearnRunTheme.shapes.iconKey,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xxs)) {
            Row(horizontalArrangement = Arrangement.spacedBy(spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = colors.textPrimary, style = LearnRunTheme.typography.label, maxLines = 1)
                if (badge != null) LearnRunStatusPill(badge, tone = LearnRunStatusPillTone.WHITE_AMBER, small = true)
            }
            Text(body, color = colors.textStrong, style = LearnRunTheme.typography.caption, maxLines = 1)
        }
        LearnRunSmallRoundIconButton(R.drawable.ic_lucide_x, dismissDescription, onDismiss)
    }
}

@Preview(name = "오프라인", widthDp = 390)
@Composable
private fun LearnRunNoticeBannerPreview() {
    PreviewScreen {
        LearnRunNoticeBanner(
            icon = R.drawable.ic_lucide_wifi_off,
            title = "인터넷 연결이 끊겼어요",
            badge = "올릴 기록 1개",
            body = "달리기 기록은 연결되면 알아서 올려요",
            dismissDescription = "안내 닫기",
            onDismiss = {},
        )
    }
}
