package com.learnrun.core.designsystem.component.diorama

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.component.PreviewScreen
import com.learnrun.core.designsystem.theme.LearnRunTheme

/**
 * 이번 주 깃발 칸. [total]칸 중 앞의 [done]칸에 깃발을 꽂고 나머지는 빈 깃발로 둔다.
 * 그림만 그리므로 옆에 진행 횟수를 글로 함께 쓴다(접근성 정보는 그 글이 맡는다).
 */
@Composable
fun WeekFlags(
    total: Int,
    done: Int,
    modifier: Modifier = Modifier,
) {
    Row(modifier.clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(LearnRunTheme.spacing.xs)) {
        repeat(total.coerceAtLeast(0)) { index ->
            val filled = index < done
            Box(
                Modifier.size(SLOT.dp).drawBehind {
                    val radius = CornerRadius(SLOT_RADIUS.dp.toPx())
                    if (filled) {
                        drawRoundRect(DONE_LIP, topLeft = Offset(0f, LIP.dp.toPx()), cornerRadius = radius)
                        drawRoundRect(DONE_FACE, cornerRadius = radius)
                    } else {
                        val ring = RING.dp.toPx()
                        drawRoundRect(EMPTY_FACE, cornerRadius = radius)
                        drawRoundRect(
                            EMPTY_RING,
                            topLeft = Offset(ring / 2, ring / 2),
                            size = Size(size.width - ring, size.height - ring),
                            cornerRadius = CornerRadius(radius.x - ring / 2),
                            style = Stroke(ring),
                        )
                    }
                    drawFlag(filled)
                },
            )
        }
    }
}

/** 원본 30×34 깃발을 칸 가운데 18×20 크기로 그린다. */
private fun DrawScope.drawFlag(filled: Boolean) {
    val unit = FLAG_WIDTH.dp.toPx() / VIEW_WIDTH
    val left = (size.width - VIEW_WIDTH * unit) / 2
    val top = (size.height - VIEW_HEIGHT * unit) / 2
    translate(left, top) {
        drawLine(
            if (filled) POLE else POLE_EMPTY,
            Offset(4f * unit, 32f * unit),
            Offset(4f * unit, 4f * unit),
            POLE_WIDTH * unit,
            cap = StrokeCap.Round,
        )
        drawPath(triangle(5f, 4f, 27f, 10f, 5f, 16f, unit), if (filled) FLAG_LIGHT else FLAG_EMPTY_LIGHT)
        drawPath(triangle(5f, 10f, 27f, 10f, 5f, 16f, unit), if (filled) FLAG_DARK else FLAG_EMPTY_DARK)
    }
}

private fun triangle(
    ax: Float,
    ay: Float,
    bx: Float,
    by: Float,
    cx: Float,
    cy: Float,
    unit: Float,
) = Path().apply {
    moveTo(ax * unit, ay * unit)
    lineTo(bx * unit, by * unit)
    lineTo(cx * unit, cy * unit)
    close()
}

// 원본 홈 4안 weekSlots 수치
private const val SLOT = 34f
private const val SLOT_RADIUS = 12f
private const val LIP = 3f
private const val RING = 2f
private const val FLAG_WIDTH = 18f
private const val VIEW_WIDTH = 30f
private const val VIEW_HEIGHT = 34f
private const val POLE_WIDTH = 2.6f
private val DONE_FACE = Color(0xFFFFF1EC)
private val DONE_LIP = Color(0xFFF2C3B6)
private val EMPTY_FACE = Color(0xFFF4F6FA)
private val EMPTY_RING = Color(0xFFD9DEE7)
private val POLE = Color(0xFF4B5570)
private val POLE_EMPTY = Color(0xFFB9C0CF)
private val FLAG_LIGHT = Color(0xFFFF6B4A)
private val FLAG_DARK = Color(0xFFD9482A)
private val FLAG_EMPTY_LIGHT = Color(0xFFE3E7EF)
private val FLAG_EMPTY_DARK = Color(0xFFD3D8E2)

@Preview(name = "3회 중 0 · 2 · 3")
@Composable
private fun WeekFlagsPreview() {
    PreviewScreen {
        WeekFlags(total = 3, done = 0)
        WeekFlags(total = 3, done = 2)
        WeekFlags(total = 3, done = 3)
    }
}

@Preview(name = "5회 중 4")
@Composable
private fun WeekFlagsFivePreview() {
    PreviewScreen { WeekFlags(total = 5, done = 4) }
}
