package com.learnrun.core.designsystem.chart

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection

/**
 * 커서를 끄는 동안 프레임마다 바뀌는 한 줄 글자(커서 값·선택 시각).
 * Text는 글자가 바뀔 때마다 측정·배치를 다시 해 커서 끌기 프레임을 늘렸다(S15P31E104-423). 여기서는 높이를 한 줄로 고정하고
 * 글자는 그리기 단계에서 그려, 글자가 바뀌어도 그리기만 다시 한다. 화면 읽기와 테스트는 semantics 글자로 같은 문구를 읽는다.
 * 폭은 [modifier]로 정한다. 글자가 폭보다 길면 말줄임한다.
 */
@Composable
internal fun ChartCursorText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    alignEnd: Boolean = true,
) {
    // 같은 값 문구가 끄는 동안 자주 되풀이되므로 기본(8개)보다 넉넉히 캐시한다.
    val measurer = rememberTextMeasurer(cacheSize = CURSOR_TEXT_CACHE_SIZE)
    val density = LocalDensity.current
    val drawStyle = remember(style, color) { style.merge(TextStyle(color = color)) }
    val lineHeight =
        remember(measurer, drawStyle, density) {
            val height = measurer.measure("0", drawStyle).size.height
            with(density) { height.toDp() }
        }
    Box(
        modifier
            .height(lineHeight)
            .semantics { this.text = AnnotatedString(text) }
            // 자기 레이어가 없으면 글자가 바뀔 때 감싼 카드 전체를 다시 기록한다. 이 글자만 다시 기록하게 레이어를 둔다.
            .graphicsLayer()
            .drawBehind {
                if (text.isEmpty()) return@drawBehind
                val layout =
                    measurer.measure(
                        text,
                        drawStyle,
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 1,
                        constraints = Constraints(maxWidth = size.width.toInt().coerceAtLeast(0)),
                    )
                val right = alignEnd == (layoutDirection == LayoutDirection.Ltr)
                val x = if (right) size.width - layout.size.width else 0f
                drawText(layout, topLeft = Offset(x, (size.height - layout.size.height) / 2))
            },
    )
}

private const val CURSOR_TEXT_CACHE_SIZE = 64
