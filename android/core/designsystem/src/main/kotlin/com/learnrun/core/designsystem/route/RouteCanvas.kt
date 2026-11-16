package com.learnrun.core.designsystem.route

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics
import com.learnrun.core.designsystem.R
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.cos
import kotlin.math.max

object RouteCanvasTestTags {
    const val CANVAS = "route_canvas"
    const val EMPTY = "route_canvas_empty"
}

/** 테스트가 그린 내용을 확인하는 semantics 값. 좌표는 넣지 않고 개수만 둔다. */
object RouteCanvasSemantics {
    // 끊기지 않은 경로 선 조각 수
    val Pieces = SemanticsPropertyKey<Int>("RoutePieces")

    // 점선으로 그린 끊긴 구간 수
    val Breaks = SemanticsPropertyKey<Int>("RouteBreaks")

    // 출발·도착 점을 그렸는지
    val HasStart = SemanticsPropertyKey<Boolean>("RouteHasStart")
    val HasEnd = SemanticsPropertyKey<Boolean>("RouteHasEnd")
}

private var SemanticsPropertyReceiver.routePieces by RouteCanvasSemantics.Pieces
private var SemanticsPropertyReceiver.routeBreaks by RouteCanvasSemantics.Breaks
private var SemanticsPropertyReceiver.routeHasStart by RouteCanvasSemantics.HasStart
private var SemanticsPropertyReceiver.routeHasEnd by RouteCanvasSemantics.HasEnd

/**
 * 지도 배경 없이 경로 선·출발·도착 점·끊긴 구간(점선)을 그린다(009 T042, DESIGN.md 크기 절 경로 지도).
 * 점이 없으면 "경로 없음"을 보인다. 경로를 받는 즉시 그려서 결과 화면의 다른 블록을 기다리게 하지 않는다.
 */
@Composable
fun RouteCanvas(
    route: RouteMapData,
    modifier: Modifier = Modifier,
) {
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val container =
        modifier
            .fillMaxWidth()
            .height(sizes.routeMapHeight)
            .clip(LearnRunTheme.shapes.inset)
            .background(colors.surfaceSunken)
    if (route.isEmpty) {
        Box(modifier = container.testTag(RouteCanvasTestTags.EMPTY), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.route_empty),
                style = LearnRunTheme.typography.bodySmall,
                color = colors.textSecondary,
            )
        }
        return
    }
    val lineColor = colors.gpsGood
    val breakColor = colors.gpsLost
    val startColor = colors.success
    val endColor = colors.primaryLip
    val toneColors = routeToneColors()
    Canvas(
        modifier =
            container
                .testTag(RouteCanvasTestTags.CANVAS)
                .semantics {
                    routePieces = route.pieces.size
                    routeBreaks = route.breaks.size
                    routeHasStart = route.start != null
                    routeHasEnd = route.end != null
                },
    ) {
        val lineWidth = sizes.routeLine.toPx()
        val markerRadius = sizes.routeMarker.toPx() / 2
        val projection = RouteProjection.of(route, size, padding = sizes.routeMarker.toPx())
        val dash = PathEffect.dashPathEffect(floatArrayOf(lineWidth * 2, lineWidth * 2))
        route.breaks.forEach { gap ->
            drawLine(
                color = breakColor,
                start = projection.project(gap.from),
                end = projection.project(gap.to),
                strokeWidth = lineWidth,
                cap = StrokeCap.Round,
                pathEffect = dash,
            )
        }
        // 1km 구간이 얹혀 있으면 구간 페이스 색으로, 없으면 경로 색 한 가지로 그린다.
        val lines = route.sections.ifEmpty { route.pieces.map { RouteSection(it, RoutePaceTone.NONE) } }
        lines.forEach { line ->
            val path = Path()
            line.points.forEachIndexed { index, point ->
                val offset = projection.project(point)
                if (index == 0) path.moveTo(offset.x, offset.y) else path.lineTo(offset.x, offset.y)
            }
            val color = if (line.tone == RoutePaceTone.NONE) lineColor else toneColors.getValue(line.tone)
            drawPath(path, color = color, style = Stroke(width = lineWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        route.start?.let { drawCircle(color = startColor, radius = markerRadius, center = projection.project(it)) }
        route.end?.let { drawCircle(color = endColor, radius = markerRadius, center = projection.project(it)) }
    }
}

/** 구간 페이스 색. DESIGN.md 페이스 토큰의 선 색이다(느림 주황·범위 안 파랑·빠름 분홍). */
@Composable
fun routeToneColors(): Map<RoutePaceTone, Color> {
    val colors = LearnRunTheme.colors
    return mapOf(
        RoutePaceTone.SLOW to colors.paceSlow.line,
        RoutePaceTone.IN_RANGE to colors.paceInRange.line,
        RoutePaceTone.FAST to colors.paceFast.line,
        RoutePaceTone.NONE to colors.gpsGood,
    )
}

/** 위경도를 캔버스 좌표로 바꾼다. 경도는 위도 cos만큼 줄여 모양을 지키고, 가로세로 비율을 유지한 채 가운데에 놓는다. */
internal class RouteProjection private constructor(
    private val west: Double,
    private val north: Double,
    private val lonScale: Double,
    private val scale: Double,
    private val offsetX: Float,
    private val offsetY: Float,
) {
    fun project(point: RouteCoordinate): Offset =
        Offset(
            x = offsetX + ((point.longitude - west) * lonScale * scale).toFloat(),
            y = offsetY + ((north - point.latitude) * scale).toFloat(),
        )

    companion object {
        fun of(
            route: RouteMapData,
            size: Size,
            padding: Float,
        ): RouteProjection {
            val box = requireNotNull(route.bounds)
            val lonScale = cos(Math.toRadians((box.north + box.south) / 2))
            val spanX = (box.east - box.west) * lonScale
            val spanY = box.north - box.south
            val width = (size.width - padding * 2).coerceAtLeast(1f)
            val height = (size.height - padding * 2).coerceAtLeast(1f)
            // 점 하나거나 한 줄로만 움직였으면 그 축 폭이 0이라 다른 축으로 배율을 정한다.
            val scale =
                when {
                    spanX <= 0.0 && spanY <= 0.0 -> 1.0
                    spanX <= 0.0 -> height / spanY
                    spanY <= 0.0 -> width / spanX
                    else -> minOf(width / spanX, height / spanY)
                }
            val drawnWidth = (spanX * scale).toFloat()
            val drawnHeight = (spanY * scale).toFloat()
            return RouteProjection(
                west = box.west,
                north = box.north,
                lonScale = lonScale,
                scale = scale,
                offsetX = padding + max(0f, (width - drawnWidth) / 2),
                offsetY = padding + max(0f, (height - drawnHeight) / 2),
            )
        }
    }
}
