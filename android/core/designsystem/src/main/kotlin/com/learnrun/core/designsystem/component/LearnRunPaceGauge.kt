package com.learnrun.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.theme.PaceColors

/** 페이스 상태. 색과 함께 글로도 구분한다(DESIGN.md `페이스`). */
enum class LearnRunPace {
    SLOW,
    IN_RANGE,
    FAST,
}

// 신호를 기다리는 동안 게이지를 흐리게 둔다.
private const val DIMMED_ALPHA = 0.45f

// 지금 위치 표시가 막대 끝에 붙어 가려지지 않게 3%~97% 안에 둔다.
private const val MARKER_MIN = 0.03f
private const val MARKER_MAX = 0.97f

/**
 * 느림·목표 범위·빠름 게이지. 왼쪽이 느림, 오른쪽이 빠름이고 가운데 1/3이 목표 범위다.
 * [position]은 막대 위 지금 위치(0 느림 끝, 1 빠름 끝)이고 null이면 표시하지 않는다.
 * 아래 라벨은 왼쪽부터 [slowLabel]·[rangeLabel]·[fastLabel]이다. [dimmed]면 막대를 흐리게 그린다.
 */
@Composable
fun LearnRunPaceGauge(
    position: Float?,
    slowLabel: String,
    rangeLabel: String,
    fastLabel: String,
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
) {
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    Column(modifier = modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth().height(sizes.gaugeMarkerHeight), contentAlignment = Alignment.Center) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(sizes.gaugeHeight)
                        .alpha(if (dimmed) DIMMED_ALPHA else 1f)
                        .clip(LearnRunTheme.shapes.pill),
            ) {
                listOf(colors.paceSlow, colors.paceInRange, colors.paceFast).forEach { pace ->
                    Box(Modifier.weight(1f).height(sizes.gaugeHeight).background(pace.background))
                }
            }
            if (position != null) {
                val marker = colors.textPrimary
                val border = colors.surface
                Canvas(modifier = Modifier.fillMaxWidth().height(sizes.gaugeMarkerHeight)) {
                    val width = sizes.gaugeMarkerWidth.toPx()
                    val stroke = sizes.gaugeMarkerBorder.toPx()
                    val x = size.width * position.coerceIn(MARKER_MIN, MARKER_MAX) - width / 2
                    drawRoundRect(
                        color = border,
                        topLeft = Offset(x, 0f),
                        size = Size(width, size.height),
                        cornerRadius = CornerRadius(width / 2),
                    )
                    drawRoundRect(
                        color = marker,
                        topLeft = Offset(x + stroke, stroke),
                        size = Size(width - stroke * 2, size.height - stroke * 2),
                        cornerRadius = CornerRadius(width / 2 - stroke),
                    )
                }
            }
        }
        // 라벨은 막대 바로 아래에 붙인다. 표시 막대가 아래로 나온 만큼의 절반쯤 라벨 줄을 끌어올린다(시안 배치).
        val overlap = (sizes.gaugeMarkerHeight - sizes.gaugeHeight) / 4
        Row(
            modifier =
                Modifier.fillMaxWidth().layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val lift = overlap.roundToPx()
                    layout(placeable.width, (placeable.height - lift).coerceAtLeast(0)) { placeable.place(0, -lift) }
                },
        ) {
            GaugeLabel(slowLabel, colors.paceSlow, TextAlign.Start, Modifier.weight(1f))
            // 가운데 라벨은 신호 대기 안내처럼 길면 두 줄로 내린다.
            GaugeLabel(rangeLabel, colors.paceInRange, TextAlign.Center, Modifier.weight(1f), maxLines = 2)
            GaugeLabel(fastLabel, colors.paceFast, TextAlign.End, Modifier.weight(1f))
        }
    }
}

@Composable
private fun GaugeLabel(
    text: String,
    pace: PaceColors,
    align: TextAlign,
    modifier: Modifier,
    maxLines: Int = 1,
) {
    Text(
        text = text,
        color = pace.text,
        style = LearnRunTheme.typography.micro,
        textAlign = align,
        maxLines = maxLines,
        modifier = modifier,
    )
}

/** 지금 페이스 상태 태그. 상태별 페이스 `text`·`background` 짝을 쓴다. 글 하나로 읽히게 묶는다. */
@Composable
fun LearnRunPaceTag(
    text: String,
    pace: LearnRunPace,
    modifier: Modifier = Modifier,
) {
    val colors =
        when (pace) {
            LearnRunPace.SLOW -> LearnRunTheme.colors.paceSlow
            LearnRunPace.IN_RANGE -> LearnRunTheme.colors.paceInRange
            LearnRunPace.FAST -> LearnRunTheme.colors.paceFast
        }
    Box(
        modifier =
            modifier
                .semantics(mergeDescendants = true) {}
                .clip(LearnRunTheme.shapes.pill)
                .background(colors.background)
                .padding(horizontal = LearnRunTheme.spacing.md, vertical = LearnRunTheme.spacing.xxs),
    ) {
        Text(text = text, color = colors.text, style = LearnRunTheme.typography.labelSmall)
    }
}

@Preview(name = "범위 안")
@Composable
private fun LearnRunPaceGaugeInRangePreview() {
    PreviewScreen {
        LearnRunPaceTag("목표 범위", LearnRunPace.IN_RANGE)
        LearnRunPaceGauge(position = 0.43f, slowLabel = "느림", rangeLabel = "7'35\"~8'05\"", fastLabel = "빠름")
    }
}

@Preview(name = "빠름")
@Composable
private fun LearnRunPaceGaugeFastPreview() {
    PreviewScreen {
        LearnRunPaceTag("빠름", LearnRunPace.FAST)
        LearnRunPaceGauge(position = 0.9f, slowLabel = "느림", rangeLabel = "7'35\"~8'05\"", fastLabel = "빠름")
    }
}

@Preview(name = "느림")
@Composable
private fun LearnRunPaceGaugeSlowPreview() {
    PreviewScreen {
        LearnRunPaceTag("느림", LearnRunPace.SLOW)
        LearnRunPaceGauge(position = 0.1f, slowLabel = "느림", rangeLabel = "7'35\"~8'05\"", fastLabel = "빠름")
    }
}

@Preview(name = "신호 대기 · 흐림")
@Composable
private fun LearnRunPaceGaugeDimmedPreview() {
    PreviewScreen {
        LearnRunPaceGauge(position = null, slowLabel = "느림", rangeLabel = "7'35\"~8'05\"", fastLabel = "빠름", dimmed = true)
    }
}
