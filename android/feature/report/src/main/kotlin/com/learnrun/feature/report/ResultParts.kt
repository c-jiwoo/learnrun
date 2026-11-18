package com.learnrun.feature.report

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.learnrun.core.designsystem.component.LearnRunCheckRow
import com.learnrun.core.designsystem.component.LearnRunCoachRow
import com.learnrun.core.designsystem.component.LearnRunCoachTone
import com.learnrun.core.designsystem.component.LearnRunTag
import com.learnrun.core.designsystem.component.diorama.Island
import com.learnrun.core.designsystem.component.diorama.StageNode
import com.learnrun.core.designsystem.component.diorama.StageNodeState
import com.learnrun.core.designsystem.component.floating
import com.learnrun.core.designsystem.format.LocalTimeFormatter
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.domain.model.run.RunKind
import java.util.Locale

// 결과 화면 카드 안 부품. 배치는 ResultScreen이 정한다.

/** 목표 대비 비율 막대. [threshold] 자리에 세로 기준선을 긋는다. 통과면 주요 색, 아니면 회색으로 채운다. */
@Composable
internal fun RatioBar(
    ratio: Float?,
    threshold: Float,
    passed: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val shape = LearnRunTheme.shapes.pill
    Box(modifier = modifier.fillMaxWidth().height(LearnRunTheme.sizes.gaugeMarkerHeight), contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(LearnRunTheme.sizes.runProgressBar)
                .clip(shape)
                .background(colors.surfaceSunken),
        ) {
            if (ratio != null) {
                val fill: Brush = if (passed) colors.primary.brush() else SolidColor(colors.textSecondary.copy(alpha = MUTED_FILL_ALPHA))
                Box(
                    Modifier
                        .fillMaxWidth(ratio.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(shape)
                        .background(fill),
                )
            }
        }
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.fillMaxWidth(threshold.coerceIn(0f, 1f)))
            Box(
                Modifier
                    .offset(x = -LearnRunTheme.sizes.gaugeMarkerBorder)
                    .width(LearnRunTheme.sizes.gaugeMarkerBorder * 2)
                    .height(LearnRunTheme.sizes.gaugeMarkerHeight - LearnRunTheme.spacing.xxs)
                    .clip(shape)
                    .background(if (ratio == null) colors.textSecondary else colors.textPrimary),
            )
        }
    }
}

/** 판정 카드의 한 줄. 앞의 작은 원이 이 줄이 잘 됐는지([good]) 보여 준다. 모양은 공용 [LearnRunCheckRow]다. */
@Composable
internal fun CheckRow(
    good: Boolean?,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    LearnRunCheckRow(good = good, modifier = modifier, content = content)
}

/** 요약 수치 한 칸. 값 아래에 이름을 작게 쓴다. */
@Composable
internal fun RowScope.StatCell(
    value: AnnotatedString,
    label: String,
) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
        // 숫자가 아닌 값(측정 안 된 "-")은 작은 글자로 쓴다. 값 줄 높이는 숫자 글자에 맞춰 같은 줄의 이름이 한 줄에 선다.
        val number = value.text.firstOrNull()?.isDigit() == true
        Box(contentAlignment = Alignment.BottomStart) {
            if (!number) {
                Text(
                    text = "0",
                    style = LearnRunTheme.typography.numberCard,
                    maxLines = 1,
                    modifier = Modifier.alpha(0f).clearAndSetSemantics {},
                )
            }
            Text(
                text = value,
                style = if (number) LearnRunTheme.typography.numberCard else LearnRunTheme.typography.label,
                color = if (number) LearnRunTheme.colors.textPrimary else LearnRunTheme.colors.textSecondary,
                maxLines = 1,
            )
        }
        Text(text = label, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary, maxLines = 1)
    }
}

/** 숫자 뒤 단위를 작게 붙인다. "2.88 km"처럼 글은 한 덩어리로 읽힌다. */
@Composable
internal fun numberWithUnit(text: String): AnnotatedString {
    val split = text.indexOf(' ')
    if (split < 0) return AnnotatedString(text)
    val unit = LearnRunTheme.typography.labelSmall
    return buildAnnotatedString {
        append(text.substring(0, split))
        withStyle(SpanStyle(fontSize = unit.fontSize, fontFamily = unit.fontFamily, fontWeight = unit.fontWeight)) {
            append(text.substring(split))
        }
    }
}

/** 코치 카드 한 줄. 옅은 아이콘 타일, 색 있는 작은 이름, 본문 순서다. 모양은 공용 [LearnRunCoachRow]다. */
@Composable
internal fun CoachRow(
    @DrawableRes icon: Int,
    label: String,
    tone: CoachTone,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    LearnRunCoachRow(icon = icon, label = label, tone = tone.shared, modifier = modifier, content = content)
}

internal enum class CoachTone(
    val shared: LearnRunCoachTone,
) {
    WARM(LearnRunCoachTone.WARM),
    BLUE(LearnRunCoachTone.BLUE),
    VIOLET(LearnRunCoachTone.VIOLET),
}

private const val MUTED_FILL_ALPHA = 0.5f

internal const val METERS_PER_KM = 1_000.0
