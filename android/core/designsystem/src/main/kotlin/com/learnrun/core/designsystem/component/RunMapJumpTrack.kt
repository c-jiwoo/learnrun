package com.learnrun.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 지도 좌표(m)로 적은 달리기 기록. x는 [RunMap] 강을 따라 동쪽, y는 강과 수직으로 남쪽이 +다.
 * [jumps]는 위치가 튄 점의 [points] 번호다.
 */
data class RunMapTrack(
    val points: List<Offset>,
    val jumps: List<Int>,
)

/**
 * 위치가 튄 측정 기록 지도(측정 무효, AllDObInvalid). [RunMap]과 같은 강변 동네 위에 [track]을 주황 점선으로 그리고
 * 튄 자리에 고리를 두른다. 기록 전체가 위 112·옆 40·아래 30 안쪽에 들어오게 지도를 키우고, 위쪽은 옅은 안개로 덮는다.
 * 높이는 너비에 맞춰 원본 비율(390×300)로 정한다. [tag]는 가장 위쪽 튄 점 옆에 붙는다.
 */
@Composable
fun RunMapJumpTrack(
    track: RunMapTrack,
    contentDescription: String,
    modifier: Modifier = Modifier,
    tag: String? = null,
) {
    BoxWithConstraints(modifier.fillMaxWidth().aspectRatio(VIEW_W / VIEW_H).clipToBounds()) {
        val k = maxWidth.value / VIEW_W
        val fit = remember(track) { JumpFit(track) }
        // 출발 지점(지도 가운데)이 기록 맞춤 화면에서 놓일 자리
        val start = fit.screen(RUN_MAP_START)
        val zoom = (fit.scale / RUN_MAP_ZOOM).toFloat()
        // 확대한 뒤에도 화면을 다 덮도록 지도를 넉넉히 그린다
        val mapW = (2 * max(start.x, VIEW_W - start.x) / zoom + MAP_MARGIN) * k
        val mapH = (2 * max(start.y, VIEW_H - start.y) / zoom + MAP_MARGIN) * k
        RunMap(
            meters = 0,
            dot = RunMapDot.NONE,
            contentDescription = contentDescription,
            fade = false,
            padTop = 0.dp,
            padBottom = 0.dp,
            modifier =
                Modifier
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .requiredSize(mapW.dp, mapH.dp)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin.Center
                        scaleX = zoom
                        scaleY = zoom
                        translationX = (start.x * k - mapW / 2).dp.toPx()
                        translationY = (start.y * k - mapH / 2).dp.toPx()
                    },
        )
        val colors = LearnRunTheme.colors
        Canvas(Modifier.matchParentSize()) {
            val px = size.width / VIEW_W
            scale(px, px, Offset.Zero) {
                drawTrack(fit)
                drawRect(Brush.verticalGradient(*FOG, startY = 0f, endY = VIEW_H), size = Size(VIEW_W, VIEW_H))
                fit.jumps.forEach { p ->
                    drawCircle(JUMP, JUMP_RING, p, alpha = JUMP_RING_ALPHA, style = Stroke(JUMP_LINE))
                    drawCircle(JUMP, JUMP_DOT, p)
                    drawCircle(colors.surface, JUMP_DOT, p, style = Stroke(JUMP_LINE))
                }
            }
        }
        if (tag != null && fit.jumps.isNotEmpty()) {
            val top = fit.jumps.minBy { it.y }
            val x = (top.x + TAG_DX).coerceIn(TAG_MIN_X, VIEW_W - TAG_MAX_FROM_RIGHT)
            val y = max(TAG_MIN_Y, top.y - TAG_ABOVE)
            LearnRunTag(text = tag, tone = LearnRunTagTone.WARNING, modifier = Modifier.offset((x * k).dp, (y * k).dp))
        }
    }
}

/** 기록을 위 112·옆 40·아래 30 안쪽에 맞추는 투영. [RunMap]과 같은 각도(-0.12rad)로 돌린다. */
private class JumpFit(
    track: RunMapTrack,
) {
    private val rotated = track.points.map(::rotate)
    val scale: Double
    private val ox: Double
    private val oy: Double

    init {
        val x0 = rotated.minOf { it.x }.toDouble()
        val x1 = rotated.maxOf { it.x }.toDouble()
        val y0 = rotated.minOf { it.y }.toDouble()
        val y1 = rotated.maxOf { it.y }.toDouble()
        val innerW = VIEW_W - PAD_SIDE * 2
        val innerH = VIEW_H - PAD_TOP - PAD_BOTTOM
        scale = min(innerW / max(1.0, x1 - x0), innerH / max(1.0, y1 - y0))
        ox = PAD_SIDE + (innerW - (x1 - x0) * scale) / 2 - x0 * scale
        oy = PAD_TOP + (innerH - (y1 - y0) * scale) / 2 - y0 * scale
    }

    val line: List<Offset> = rotated.map(::place)
    val jumps: List<Offset> = track.jumps.map { line[it] }

    // 핀·선 굵기 배율(원본 k = s / 0.19, 0.85~1.6)
    val k: Float = (scale / RUN_MAP_ZOOM).coerceIn(K_MIN, K_MAX).toFloat()

    fun screen(world: Offset): Offset = place(rotate(world))

    private fun place(q: Offset) = Offset((ox + q.x * scale).toFloat(), (oy + q.y * scale).toFloat())

    private fun rotate(p: Offset) = Offset((p.x * TILT_COS - p.y * TILT_SIN).toFloat(), (p.x * TILT_SIN + p.y * TILT_COS).toFloat())
}

private fun DrawScope.drawTrack(fit: JumpFit) {
    val path =
        Path().apply {
            fit.line.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
        }
    drawPath(path, Color.White, alpha = CASING_ALPHA, style = Stroke(CASING, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(
        path,
        JUMP,
        style = Stroke(LINE, cap = StrokeCap.Butt, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(LINE_DASH)),
    )
    drawPin(fit.line.last(), END_PIN, PIN_RADIUS * fit.k, fit.k)
    drawPin(fit.line.first(), START_PIN, PIN_RADIUS_BIG * fit.k, fit.k)
}

// 물방울 핀: 바닥 그림자, 흰 테두리 물방울, 가운데 흰 점(RunMap 핀과 같은 모양)
private fun DrawScope.drawPin(
    q: Offset,
    color: Color,
    r: Float,
    k: Float,
) {
    drawOval(MapPinShadow, Offset(q.x - r * PIN_SHADOW_RX, q.y - r * PIN_SHADOW_RY), Size(r * PIN_SHADOW_RX * 2, r * PIN_SHADOW_RY * 2))
    val cy = q.y - r * PIN_LIFT
    val drop =
        Path().apply {
            moveTo(q.x, q.y)
            lineTo(q.x - PIN_SIDE_X * r, cy + PIN_SIDE_Y * r)
            arcTo(Rect(Offset(q.x, cy), r), PIN_ARC_START, PIN_ARC_SWEEP, false)
            close()
        }
    drawPath(drop, color)
    drawPath(drop, Color.White, style = Stroke(PIN_LINE * k))
    drawCircle(Color.White, r * PIN_DOT, Offset(q.x, cy))
}

// 원본 화면 크기와 맞춤 여백(px = dp)
private const val VIEW_W = 390f
private const val VIEW_H = 300f
private const val PAD_SIDE = 40.0
private const val PAD_TOP = 112.0
private const val PAD_BOTTOM = 30.0
private const val MAP_MARGIN = 40f

// RunMapScene과 같은 값이어야 한다: 기본 축척, 기울기, 0m 지도의 가운데(오늘 코스 출발 지점, 물가 안쪽 길 u = -150).
private const val RUN_MAP_ZOOM = 0.19
private const val TILT = -0.12
private val TILT_COS = cos(TILT)
private val TILT_SIN = sin(TILT)
private val RUN_MAP_START = Offset(-150f, (38 * sin(-150.0 / 640 + 0.6) + 14 * sin(-150.0 / 260 + 1.7) - 196).toFloat())
private const val K_MIN = 0.85
private const val K_MAX = 1.6

// 튄 기록 선과 표시
private val JUMP = Color(0xFFC26A00)
private val START_PIN = Color(0xFF1DB97A)
private val END_PIN = Color(0xFF3D5AFE)
private const val LINE = 2.8f
private val LINE_DASH = floatArrayOf(6f, 5f)
private const val CASING = 6f
private const val CASING_ALPHA = 0.75f
private const val JUMP_RING = 9f
private const val JUMP_RING_ALPHA = 0.45f
private const val JUMP_DOT = 4.6f
private const val JUMP_LINE = 1.6f

// 핀 모양(원본 pin(): r = 6.4k, 출발은 7.6k)
private const val PIN_RADIUS = 6.4f
private const val PIN_RADIUS_BIG = 7.6f
private const val PIN_LIFT = 1.65f
private const val PIN_SIDE_X = 0.777f
private const val PIN_SIDE_Y = 0.629f
private const val PIN_ARC_START = 141f
private const val PIN_ARC_SWEEP = 258f
private const val PIN_DOT = 0.38f
private const val PIN_LINE = 1.8f
private const val PIN_SHADOW_RX = 0.7f
private const val PIN_SHADOW_RY = 0.28f

// 안개: 위는 짙게, 가운데는 옅게, 아래는 화면 바탕으로 녹인다
private val FOG =
    arrayOf(
        0f to Color(0xEBEEF0F4),
        0.34f to Color(0x47E2E6EE),
        0.78f to Color(0x2EE2E6EE),
        1f to Color(0xFFF0F2F6),
    )

// '위치가 튄 곳' 꼬리표: 가장 위쪽 튄 점에서 오른쪽 12, 위 30. 화면 밖으로 나가지 않게 막는다.
private const val TAG_DX = 12f
private const val TAG_ABOVE = 30f
private const val TAG_MIN_X = 12f
private const val TAG_MAX_FROM_RIGHT = 120f
private const val TAG_MIN_Y = 100f

@Preview(name = "튄 기록", widthDp = 390)
@Composable
private fun RunMapJumpTrackPreview() {
    val points =
        (0..22).map { i ->
            val u = -80f + i * 38f
            Offset(u, (38 * sin(u / 640.0 + 0.6) + 14 * sin(u / 260.0 + 1.7) - 152).toFloat() + if (i % 5 == 3) 330f else 0f)
        }
    PreviewScreen {
        RunMapJumpTrack(RunMapTrack(points, listOf(3, 8, 13, 18)), contentDescription = "", tag = "위치가 튄 곳 4번")
    }
}
