package com.learnrun.feature.tracking.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import kotlin.math.roundToInt

/**
 * 큰 숫자 한 줄. 글자 상자를 토큰 줄 높이로 맞춘다. 줄 높이가 글꼴 높이보다 작은 숫자 토큰은 렌더러에 따라 글꼴 높이만큼
 * 위아래가 벌어지는데, 그 차이를 위아래 같은 몫으로 잘라 카드 안 숫자 줄 간격이 시안처럼 일정하게 한다.
 */
@Composable
internal fun NumberText(
    text: AnnotatedString,
    color: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    Text(text = text, color = color, style = style, maxLines = maxLines, modifier = modifier.lineBox(style))
}

@Composable
internal fun NumberText(
    text: String,
    color: Color,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    NumberText(AnnotatedString(text), color, style, modifier, maxLines)
}

/** 측정 높이가 [style] 줄 높이(최대 글자 크기의 [TrackingTokens.NUMBER_LINE_RATIO]배)보다 크면 그만큼 줄이고 가운데를 맞춘다. */
internal fun Modifier.lineBox(style: TextStyle): Modifier =
    layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val token = if (style.lineHeight.isSp) style.lineHeight.toPx() else placeable.height.toFloat()
        // 시안 큰 숫자 줄 높이(글자 크기의 0.92배)보다 크면 그만큼만 남긴다.
        val line = minOf(token, style.fontSize.toPx() * TrackingTokens.NUMBER_LINE_RATIO).roundToInt()
        val height = minOf(placeable.height, line)
        layout(placeable.width, height) { placeable.place(0, -(placeable.height - height) / 2) }
    }
