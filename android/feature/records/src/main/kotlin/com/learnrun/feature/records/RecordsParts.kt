package com.learnrun.feature.records

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.designsystem.theme.ZonePalette

// 기록 탭 화면들이 같이 쓰는 작은 부품. 두 기능 이상에서 쓰게 되면 designsystem으로 올린다.

// 하늘 그라데이션 지점(화면 폭 대비). 시안은 폭 390 기준 위에서 약 250까지 하늘, 700쯤에서 화면 바탕색이 된다.
private const val SKY_HORIZON = 0.65f
private const val SKY_END = 1.8f

// 상세처럼 맨 위 하늘색부터 시작할 때의 지점. 섬 아래(약 300)에서 지평선, 600쯤에서 바탕색이다.
private const val SKY_TOP_MIDDLE = 0.3f
private const val SKY_TOP_HORIZON = 0.78f
private const val SKY_TOP_END = 1.6f

/** 지형 하늘에서 화면 바탕색으로 옅어지는 기록 탭 바탕. [fromTop]이면 하늘 맨 위색부터 칠한다. */
@Composable
internal fun Modifier.recordsSky(
    zone: ZonePalette,
    fromTop: Boolean = false,
): Modifier {
    val screen = LearnRunTheme.colors.screen
    return drawBehind {
        drawRect(screen)
        val w = size.width
        val brush =
            if (fromTop) {
                Brush.verticalGradient(
                    0f to zone.skyTop,
                    SKY_TOP_MIDDLE / SKY_TOP_END to zone.skyMiddle,
                    SKY_TOP_HORIZON / SKY_TOP_END to zone.skyHorizon,
                    1f to screen,
                    startY = 0f,
                    endY = w * SKY_TOP_END,
                )
            } else {
                Brush.verticalGradient(
                    0f to zone.skyMiddle,
                    SKY_HORIZON / SKY_END to zone.skyHorizon,
                    1f to screen,
                    startY = 0f,
                    endY = w * SKY_END,
                )
            }
        drawRect(brush, size = Size(w, minOf(size.height, w * if (fromTop) SKY_TOP_END else SKY_END)))
    }
}

/** 단계 번호가 있으면 그 지형, 없으면 첫 지형(도시). */
@Composable
internal fun recordsZone(stage: Int?): ZonePalette = stage?.let { LearnRunTheme.zones.forStage(it) } ?: LearnRunTheme.zones.all.first()

/**
 * "2.48 km"·"7:40/km"·"166.0 SPM"처럼 숫자 뒤 단위를 작게 쓴다. 글자 전체는 그대로라 화면 읽기·테스트에서는 원래 문구와 같다.
 * 단위가 없거나 "측정 안 됨"처럼 숫자가 아니면 그대로 둔다.
 */
@Composable
internal fun withSmallUnit(
    text: String,
    unitStyle: TextStyle = LearnRunTheme.typography.label,
): AnnotatedString {
    val split = text.indexOfFirst { !it.isDigit() && it != '.' && it != ':' && it != ',' }
    if (split <= 0 || !text[0].isDigit()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text.substring(0, split))
        withStyle(SpanStyle(fontSize = unitStyle.fontSize, fontWeight = unitStyle.fontWeight, fontFamily = unitStyle.fontFamily)) {
            append(text.substring(split))
        }
    }
}

/** 큰 숫자(작은 단위)와 아래 설명. 최근 7일·상세 지표 칸에 쓴다. */
@Composable
internal fun RecordStat(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    valueStyle: TextStyle = LearnRunTheme.typography.numberCard,
    valueColor: Color = LearnRunTheme.colors.textPrimary,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xxs)) {
        Text(withSmallUnit(value), style = valueStyle, color = valueColor, maxLines = 1)
        Text(label, style = LearnRunTheme.typography.caption, color = LearnRunTheme.colors.textSecondary)
    }
}

/** 카드 제목 줄. 오른쪽 끝에 작은 요약([trailing])을 둔다. */
@Composable
internal fun RecordsCardTitle(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    trailingColor: Color = LearnRunTheme.colors.textSecondary,
    trailingStrong: Boolean = false,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = LearnRunTheme.typography.title, color = LearnRunTheme.colors.textPrimary, modifier = Modifier.weight(1f))
        if (trailing != null) {
            Text(
                trailing,
                style = if (trailingStrong) LearnRunTheme.typography.labelSmall else LearnRunTheme.typography.caption,
                color = trailingColor,
            )
        }
    }
}

/** 구간 이정표("1km"). 초록 팻말 아래 짧은 말뚝이 있다. */
@Composable
internal fun RecordsSignpost(
    label: String,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val spacing = LearnRunTheme.spacing
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            style = LearnRunTheme.typography.micro,
            color = colors.onAccent,
            maxLines = 1,
            modifier =
                Modifier
                    .clip(LearnRunTheme.shapes.swatch)
                    .background(colors.successText)
                    .padding(horizontal = spacing.xs, vertical = spacing.xxs),
        )
        Box(Modifier.width(spacing.xxs / 2).height(spacing.xs).background(colors.warningText))
    }
}

/** 구간 막대가 무엇을 표시하는지. */
internal enum class RecordsTrackMark {
    // 왼쪽부터 값까지 주요 색으로 채운다(기록 탭 1km 구간 평균).
    FILL,

    // 값 위치에 둥근 점만 찍는다(상세 1km 구간).
    DOT,
}

/**
 * 구간 페이스 막대. [fraction]은 막대 위 값 위치(0~1), [band]가 있으면 목표 범위를 초록 띠로 깐다.
 * 장식이라 값은 옆 글자로 따로 읽힌다.
 */
@Composable
internal fun RecordsPaceTrack(
    fraction: Float,
    modifier: Modifier = Modifier,
    band: ClosedFloatingPointRange<Float>? = null,
    mark: RecordsTrackMark = RecordsTrackMark.FILL,
) {
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val fill = colors.primary
    Canvas(modifier.fillMaxWidth().height(if (mark == RecordsTrackMark.DOT) sizes.gaugeMarkerHeight else sizes.gaugeHeight)) {
        val track = sizes.gaugeHeight.toPx()
        val top = (size.height - track) / 2
        val radius = CornerRadius(track / 2)
        drawRoundRect(colors.surfaceSunken, Offset(0f, top), Size(size.width, track), radius)
        if (band != null) {
            val start = band.start.coerceIn(0f, 1f) * size.width
            val end = band.endInclusive.coerceIn(0f, 1f) * size.width
            drawRoundRect(colors.successLip, Offset(start, top), Size(end - start, track), CornerRadius(track / 4))
        }
        val x = fraction.coerceIn(0f, 1f) * size.width
        when (mark) {
            RecordsTrackMark.FILL -> {
                drawRoundRect(Brush.horizontalGradient(listOf(fill.start, fill.end), endX = x), Offset(0f, top), Size(x, track), radius)
            }

            RecordsTrackMark.DOT -> {
                val r = size.height / 2
                val cx = x.coerceIn(r, size.width - r)
                drawCircle(colors.surface, r, Offset(cx, size.height / 2))
                drawCircle(fill.mid, r - sizes.gaugeMarkerBorder.toPx() * 2, Offset(cx, size.height / 2))
            }
        }
    }
}

/**
 * 아이소메트릭 블록 하나. [dashed]면 아직 채우지 않은 자리처럼 점선 마름모만 그린다.
 * 윗면은 [top], 앞왼쪽 면은 [side], 앞오른쪽 면은 [shade]다.
 */
@Composable
internal fun RecordsIsoBlock(
    top: Color,
    side: Color,
    shade: Color,
    modifier: Modifier = Modifier,
    blockSize: Dp = LearnRunTheme.sizes.recordBlock,
    dashed: Boolean = false,
) {
    val dash = LearnRunTheme.colors.progressDone
    val stroke = LearnRunTheme.sizes.chartStroke
    Canvas(modifier.size(blockSize)) {
        val w = size.width
        val h = size.height
        // 윗면 마름모는 폭 w, 높이 w/2. 옆면 높이는 w/4.
        val cx = w / 2
        val topY = h * 0.15f
        val half = w * 0.25f
        val depth = w * 0.25f
        val left = Offset(0f, topY + half)
        val right = Offset(w, topY + half)
        val front = Offset(cx, topY + half * 2)
        val back = Offset(cx, topY)
        val face =
            Path().apply {
                moveTo(back.x, back.y)
                lineTo(right.x, right.y)
                lineTo(front.x, front.y)
                lineTo(left.x, left.y)
                close()
            }
        if (dashed) {
            drawPath(
                face,
                dash,
                style =
                    Stroke(
                        stroke.toPx(),
                        pathEffect =
                            PathEffect.dashPathEffect(
                                floatArrayOf(
                                    stroke.toPx() * 2,
                                    stroke.toPx() * 2,
                                ),
                            ),
                    ),
            )
            return@Canvas
        }
        val leftSide =
            Path().apply {
                moveTo(left.x, left.y)
                lineTo(front.x, front.y)
                lineTo(front.x, front.y + depth)
                lineTo(left.x, left.y + depth)
                close()
            }
        val rightSide =
            Path().apply {
                moveTo(front.x, front.y)
                lineTo(right.x, right.y)
                lineTo(right.x, right.y + depth)
                lineTo(front.x, front.y + depth)
                close()
            }
        drawPath(leftSide, side)
        drawPath(rightSide, shade)
        drawPath(face, top)
    }
}
