package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme

enum class LearnRunTagTone {
    NEUTRAL,
    SUCCESS,
    WARNING,
}

// 상태 점 주위에 같은 색을 옅게 한 겹 더 둘러 점이 작아도 눈에 띄게 한다.
private const val DOT_HALO_ALPHA = 0.22f

/** 상태를 알리는 알약 모양 태그. 색만으로 구분하지 않도록 [text]에 상태를 글로 쓴다. */
@Composable
fun LearnRunTag(
    text: String,
    modifier: Modifier = Modifier,
    tone: LearnRunTagTone = LearnRunTagTone.NEUTRAL,
    showDot: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.pill
    val (background, lip, content, dot) =
        when (tone) {
            LearnRunTagTone.NEUTRAL -> listOf(colors.surface, colors.keyLip, colors.textStrong, colors.textSecondary)
            LearnRunTagTone.SUCCESS -> listOf(colors.successBackground, colors.successLip, colors.successText, colors.success)
            LearnRunTagTone.WARNING -> listOf(colors.warningBackground, colors.warningLip, colors.warningText, colors.warning)
        }
    val halo = LearnRunTheme.spacing.xxs
    Row(
        modifier =
            modifier
                // 태그 하나를 한 덩어리 글로 읽고 testTag로도 글자를 확인할 수 있게 합친다.
                .semantics(mergeDescendants = true) {}
                .keycap(shape, lip, LearnRunTheme.elevation.tag)
                .clip(shape)
                .background(background)
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showDot) {
            Box(
                Modifier
                    .padding(horizontal = halo)
                    .size(LearnRunTheme.sizes.statusDot)
                    .drawBehind { drawCircle(dot.copy(alpha = DOT_HALO_ALPHA), radius = size.minDimension / 2 + halo.toPx()) }
                    .clip(LearnRunTheme.shapes.circle)
                    .background(dot),
            )
        }
        Text(text = text, color = content, style = LearnRunTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Preview(name = "주의 · 점")
@Composable
private fun LearnRunTagWarningPreview() {
    PreviewScreen { LearnRunTag("GPS 찾는 중 · 오차 약 150m", tone = LearnRunTagTone.WARNING, showDot = true) }
}

@Preview(name = "성공 · 점")
@Composable
private fun LearnRunTagSuccessPreview() {
    PreviewScreen { LearnRunTag("GPS 잡혔어요 · 오차 5m", tone = LearnRunTagTone.SUCCESS, showDot = true) }
}

@Preview(name = "기본")
@Composable
private fun LearnRunTagNeutralPreview() {
    PreviewScreen { LearnRunTag("강변 · 6단계 기록 도전") }
}
