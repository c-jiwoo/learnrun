package com.learnrun.core.designsystem.component

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme

/** 납작한 알약의 색. 옅은 바탕에 같은 계열 진한 글자를 쓰고, [DARK]·[PRIMARY]만 짙은 바탕에 흰 글자다. */
enum class LearnRunStatusPillTone {
    BLUE,
    VIOLET,
    GREEN,
    ORANGE,
    AMBER,
    GRAY,
    WHITE,

    // 주의 안내 배너 안: 흰 바탕에 노랑 계열 글자와 lip
    WHITE_AMBER,
    DARK,
    PRIMARY,
}

/**
 * 키캡 두께 없이 납작한 알약. 화면 안 상태 표시(회차 종류, 지형 범위, 잠김, 오늘 추천)에 쓴다.
 * 누를 수 있는 것처럼 보이면 안 되는 곳에 쓰고, 상태를 글로 쓴다. [small]이면 제목 옆에 붙는 작은 크기다. 두께가 있는 태그는 [LearnRunTag]를 쓴다.
 */
@Composable
fun LearnRunStatusPill(
    text: String,
    modifier: Modifier = Modifier,
    tone: LearnRunStatusPillTone = LearnRunStatusPillTone.BLUE,
    @DrawableRes leadingIcon: Int? = null,
    small: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val (background: Brush, content: Color, lip: Color?) =
        when (tone) {
            LearnRunStatusPillTone.BLUE -> Triple(SolidColor(colors.surfaceTint), colors.primaryText, null)
            LearnRunStatusPillTone.VIOLET -> Triple(SolidColor(colors.selectedSurface), colors.accentText, null)
            LearnRunStatusPillTone.GREEN -> Triple(SolidColor(colors.successBackground), colors.successText, null)
            LearnRunStatusPillTone.ORANGE -> Triple(SolidColor(colors.warningBackground), colors.cautionText, null)
            LearnRunStatusPillTone.AMBER -> Triple(SolidColor(colors.warningBackground), colors.warningText, null)
            LearnRunStatusPillTone.GRAY -> Triple(SolidColor(colors.surfaceSunken), colors.textStrong, null)
            LearnRunStatusPillTone.WHITE -> Triple(SolidColor(colors.surface), colors.textStrong, colors.cardLip)
            LearnRunStatusPillTone.WHITE_AMBER -> Triple(SolidColor(colors.surface), colors.warningText, colors.warningLip)
            LearnRunStatusPillTone.DARK -> Triple(SolidColor(colors.inverseSurface), colors.onAccent, Color.Black)
            LearnRunStatusPillTone.PRIMARY -> Triple(colors.primary.brush(), colors.onAccent, colors.primaryLip)
        }
    val shape = LearnRunTheme.shapes.pill
    Row(
        modifier =
            modifier
                .then(if (lip != null) Modifier.keycap(shape, lip, LearnRunTheme.elevation.mark) else Modifier)
                .clip(shape)
                .background(background)
                .padding(
                    horizontal = if (small) LearnRunTheme.spacing.sm else LearnRunTheme.spacing.md,
                    vertical = LearnRunTheme.spacing.xxs,
                ),
        horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(
                painter = painterResource(leadingIcon),
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(LearnRunTheme.sizes.iconSmall),
            )
        }
        Text(
            text = text,
            color = content,
            style = if (small) LearnRunTheme.typography.micro else LearnRunTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

@Preview(name = "색 10종")
@Composable
private fun LearnRunStatusPillPreview() {
    PreviewScreen {
        LearnRunStatusPillTone.entries.forEach { tone ->
            LearnRunStatusPill(
                text = tone.name,
                tone = tone,
                leadingIcon =
                    if (tone ==
                        LearnRunStatusPillTone.GRAY
                    ) {
                        R.drawable.ic_lucide_lock
                    } else {
                        null
                    },
            )
        }
    }
}
