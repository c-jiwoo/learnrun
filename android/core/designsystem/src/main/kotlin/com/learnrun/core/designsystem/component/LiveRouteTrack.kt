package com.learnrun.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.route.LiveRouteCurrentMark
import com.learnrun.core.designsystem.route.LiveRouteKilometerMark
import com.learnrun.core.designsystem.route.LiveRouteMapData
import com.learnrun.core.designsystem.route.LiveRoutePiece
import com.learnrun.core.designsystem.route.LiveRouteSpan
import com.learnrun.core.designsystem.route.RouteCoordinate
import com.learnrun.core.designsystem.theme.LearnRunTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

/** 달리는 중 지도의 카메라. 작은 지도는 늘 [FOLLOW]이고 펼친 지도는 열 때 [FIT_ALL], 손으로 움직이면 [FREE]다(017 data-model 3절). */
enum class LiveRouteCameraMode {
    FOLLOW,
    FIT_ALL,
    FREE,
}

/**
 * 카카오맵을 쓸 수 없을 때 보이는 지도(017 Clarifications). 지도 배경 없이 실제로 달린 길을 그린다.
 * 가상 동네(강·도로·건물)는 그리지 않는다. 실제 경로와 맞지 않기 때문이다.
 * 경로 색·끊긴 구간·약한 GPS 점선·지금 위치 표시·말풍선·접근성 문장은 카카오맵일 때와 같다.
 *
 * @param mode [LiveRouteCameraMode.FOLLOW]면 지금 위치를 가려지지 않는 영역 가운데에 두고 기본 축척으로 그린다.
 *   [LiveRouteCameraMode.FIT_ALL]이면 달린 길 전체를 여백 안에 맞춘다. [LiveRouteCameraMode.FREE]는 [freeView]를 따른다.
 * @param kilometerPaces 1km 표시마다 말풍선에 쓸 페이스 글. null이면 말풍선 없이 1km 표시 원만 그린다.
 * @param onFreeViewChange null이 아니면 끌기·확대를 받고 움직인 화면을 넘긴다(펼친 지도). 작은 지도는 null이다.
 */
@Composable
fun LiveRouteTrackMap(
    route: LiveRouteMapData,
    dot: RunMapDot,
    contentDescription: String,
    modifier: Modifier = Modifier,
    tag: String? = null,
    mode: LiveRouteCameraMode = LiveRouteCameraMode.FOLLOW,
    padTop: Dp = RunMapDefaults.PadTop,
    padBottom: Dp = RunMapDefaults.PadBottom,
    padSide: Dp = RunMapDefaults.PadSide,
    kilometerPaces: List<String>? = null,
    tagPlacement: RunMapTagPlacement = RunMapTagPlacement.ABOVE,
    showHeading: Boolean = true,
    freeView: LiveRouteFreeView = LiveRouteFreeView.NONE,
    onFreeViewChange: ((LiveRouteFreeView) -> Unit)? = null,
) {
    val colors = LearnRunTheme.colors
    val palette =
        remember(colors) {
            LiveRoutePalette(
                default = colors.gpsGood,
                inRange = colors.paceInRange.line,
                fast = colors.paceFast.line,
                slow = colors.paceSlow.line,
                intervalFast = colors.intervalFast,
                intervalEasy = colors.intervalEasy,
                warmup = colors.intervalWarmup,
                casing = colors.surface,
            )
        }
    val description = runMapDescription(contentDescription, dot)
    BoxWithConstraints(modifier.clipToBounds().background(RunMapLand)) {
        val width = maxWidth.value
        val height = maxHeight.value
        val view = LiveRouteView(width, height, padTop.value, padBottom.value, padSide.value)
        val projection = remember(route, mode, view, freeView) { LiveRouteProjection.of(route, mode, view, freeView) }
        val currentProjection by rememberUpdatedState(projection)
        val currentView by rememberUpdatedState(view)
        // 펼친 지도에서만 끌기·확대를 받는다. 손으로 움직이면 지금 보이는 중심과 배율을 넘겨 FREE로 바뀐다.
        val gestures =
            if (onFreeViewChange == null) {
                Modifier
            } else {
                Modifier.pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val p = currentProjection
                        val v = currentView
                        val center = p.coordinate(Offset(v.centerX - pan.x / density, v.centerY - pan.y / density))
                        val scale = (p.scale / LiveRouteProjection.FOLLOW_SCALE * zoom).coerceIn(MIN_ZOOM, MAX_ZOOM)
                        onFreeViewChange(LiveRouteFreeView(center, scale.toFloat()))
                    }
                }
            }
        Spacer(
            Modifier
                .matchParentSize()
                .then(gestures)
                .semantics {
                    this.contentDescription = description
                    role = Role.Image
                }.drawBehind { route.pieces.forEach { drawPiece(it, projection, palette) } },
        )
        // 첫 위치 전 GPS 찾는 중이면 가려지지 않는 영역 가운데에 찾는 중 원만 그린다. 임의 위치를 내 위치로 보이지 않는다.
        val me = route.current?.let { projection.screen(it.at) } ?: Offset(view.centerX, view.centerY).takeIf { dot == RunMapDot.SEARCH }
        val heading =
            route.current
                ?.headingDegrees
                ?.takeIf { showHeading }
                ?.let { screenAngle(it) }
        RunMapMarkers(
            dot = dot,
            me = me,
            headingRadians = heading,
            tag = tag,
            tagPlacement = tagPlacement,
            kilometers =
                route.kilometers.mapIndexed { i, mark ->
                    RunMapKilometerMark(mark.kilometer, projection.screen(mark.at), kilometerPaces?.getOrNull(i).orEmpty())
                },
            showKilometerBubbles = kilometerPaces != null,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** 북쪽 0도·시계 방향 방위를 화면 각도(오른쪽 0, 시계 방향 라디안)로 바꾼다. 지도는 북쪽이 위다. */
internal fun screenAngle(bearingDegrees: Double): Float = ((bearingDegrees - 90.0) * PI / 180.0).toFloat()

/** 손으로 옮긴 화면. [center]를 가려지지 않는 영역 가운데에 두고, [zoom]은 따라가기 축척에 곱하는 배율이다. */
data class LiveRouteFreeView(
    val center: RouteCoordinate?,
    val zoom: Float,
) {
    override fun toString(): String = "LiveRouteFreeView(zoom=$zoom)"

    companion object {
        val NONE = LiveRouteFreeView(null, 1f)
    }
}

/** 지도 영역 크기와 가려지는 여백(dp). */
internal data class LiveRouteView(
    val width: Float,
    val height: Float,
    val padTop: Float,
    val padBottom: Float,
    val padSide: Float,
) {
    // 위 카드·아래 시트에 가리지 않는 영역의 가운데
    val centerX: Float get() = width / 2f
    val centerY: Float get() = padTop + (height - padTop - padBottom) / 2f
}

/**
 * 위경도 → 화면 dp. 경로 첫 점을 원점으로 동쪽 x·남쪽 y(m)로 바꾼 뒤 [scale](dp/m)을 곱한다.
 * 경도 1도의 길이는 원점 위도의 cos로 줄인다. 지도는 북쪽이 위이고 돌리지 않는다.
 */
internal class LiveRouteProjection(
    private val originLat: Double,
    private val originLon: Double,
    val scale: Double,
    private val offsetX: Double,
    private val offsetY: Double,
) {
    private val lonMeters = METERS_PER_DEGREE * cos(originLat * PI / 180.0)

    fun meters(c: RouteCoordinate): Offset =
        Offset(((c.longitude - originLon) * lonMeters).toFloat(), ((originLat - c.latitude) * METERS_PER_DEGREE).toFloat())

    /** 화면 dp → 위경도. 손으로 옮긴 화면의 중심을 구할 때 쓴다. */
    fun coordinate(screen: Offset): RouteCoordinate {
        val mx = (screen.x - offsetX) / scale
        val my = (screen.y - offsetY) / scale
        return RouteCoordinate(originLat - my / METERS_PER_DEGREE, originLon + mx / lonMeters)
    }

    fun screen(c: RouteCoordinate): Offset {
        val m = meters(c)
        return Offset((offsetX + m.x * scale).toFloat(), (offsetY + m.y * scale).toFloat())
    }

    override fun toString(): String = "LiveRouteProjection(scale=$scale)"

    companion object {
        /** 위도 1도의 길이(m). 화면 축척용이라 지구를 구로 본다. */
        const val METERS_PER_DEGREE = 111_320.0

        /** 따라가기 기본 축척(dp/m). 가상 동네 지도(RunMap)의 기본 축척과 같다. */
        const val FOLLOW_SCALE = 0.19

        fun of(
            route: LiveRouteMapData,
            mode: LiveRouteCameraMode,
            view: LiveRouteView,
            free: LiveRouteFreeView = LiveRouteFreeView.NONE,
        ): LiveRouteProjection {
            val origin =
                route.pieces
                    .firstOrNull()
                    ?.points
                    ?.firstOrNull() ?: route.current?.at ?: RouteCoordinate(0.0, 0.0)
            val base = LiveRouteProjection(origin.latitude, origin.longitude, FOLLOW_SCALE, 0.0, 0.0)
            val all = route.pieces.flatMap { it.points }
            return when {
                mode == LiveRouteCameraMode.FIT_ALL && all.size >= 2 -> fit(base, all, view)
                mode == LiveRouteCameraMode.FREE && free.center != null -> centered(base, free.center, FOLLOW_SCALE * free.zoom, view)
                else -> centered(base, route.current?.at ?: all.lastOrNull() ?: origin, FOLLOW_SCALE, view)
            }
        }

        private fun centered(
            base: LiveRouteProjection,
            at: RouteCoordinate,
            scale: Double,
            view: LiveRouteView,
        ): LiveRouteProjection {
            val m = base.meters(at)
            return LiveRouteProjection(base.originLat, base.originLon, scale, view.centerX - m.x * scale, view.centerY - m.y * scale)
        }

        // 달린 길 전체를 위·아래·옆 여백 안에 꽉 차게 맞춘다. 너무 짧으면 따라가기 축척보다 크게 키우지 않는다.
        private fun fit(
            base: LiveRouteProjection,
            all: List<RouteCoordinate>,
            view: LiveRouteView,
        ): LiveRouteProjection {
            val meters = all.map(base::meters)
            val x0 = meters.minOf { it.x }.toDouble()
            val x1 = meters.maxOf { it.x }.toDouble()
            val y0 = meters.minOf { it.y }.toDouble()
            val y1 = meters.maxOf { it.y }.toDouble()
            val innerW = max(1.0, (view.width - view.padSide * 2).toDouble())
            val innerH = max(1.0, (view.height - view.padTop - view.padBottom).toDouble())
            val scale = min(min(innerW / max(1.0, x1 - x0), innerH / max(1.0, y1 - y0)), FIT_MAX_SCALE)
            val ox = view.padSide + (innerW - (x1 - x0) * scale) / 2 - x0 * scale
            val oy = view.padTop + (innerH - (y1 - y0) * scale) / 2 - y0 * scale
            return LiveRouteProjection(base.originLat, base.originLon, scale, ox, oy)
        }

        // 전체 맞춤 최대 축척(dp/m). 몇십 m만 달렸을 때 선이 화면을 덮지 않게 한다.
        private const val FIT_MAX_SCALE = 1.2
    }
}

internal data class LiveRoutePalette(
    val default: Color,
    val inRange: Color,
    val fast: Color,
    val slow: Color,
    val intervalFast: Color,
    val intervalEasy: Color,
    val warmup: Color,
    val casing: Color,
) {
    fun of(pace: RunMapPace?): Color =
        when (pace) {
            null -> default
            RunMapPace.IN_RANGE -> inRange
            RunMapPace.FAST -> fast
            RunMapPace.SLOW -> slow
            RunMapPace.WEAK_GPS -> default
            RunMapPace.INTERVAL_FAST -> intervalFast
            RunMapPace.INTERVAL_EASY -> intervalEasy
            RunMapPace.WARMUP -> warmup
        }
}

// 손으로 확대·축소할 수 있는 범위(따라가기 축척 배율)
private const val MIN_ZOOM = 0.25
private const val MAX_ZOOM = 6.0

// 선 굵기·점선 간격(dp). 가상 동네 지도(RunMap) 기본 축척의 경로 선과 같다.
private const val LINE_WIDTH = 4.8f
private const val CASING_WIDTH = 8.6f
private val WEAK_DASH = floatArrayOf(3f, 5.5f)

// 조각 하나를 흰 테두리 위에 span별 색으로 그린다. 조각과 조각 사이는 잇지 않는다.
private fun DrawScope.drawPiece(
    piece: LiveRoutePiece,
    projection: LiveRouteProjection,
    palette: LiveRoutePalette,
) {
    if (piece.points.size < 2) return
    val screen = piece.points.map(projection::screen)
    drawPolyline(screen, palette.casing, CASING_WIDTH * density, dash = null)
    piece.spans.forEach { span -> drawSpan(screen, span, palette) }
}

private fun DrawScope.drawSpan(
    screen: List<Offset>,
    span: LiveRouteSpan,
    palette: LiveRoutePalette,
) {
    val dash = if (span.dashed) PathEffect.dashPathEffect(WEAK_DASH.map { it * density }.toFloatArray()) else null
    drawPolyline(screen.subList(span.from, span.to + 1), palette.of(span.pace), LINE_WIDTH * density, dash)
}

private fun DrawScope.drawPolyline(
    points: List<Offset>,
    color: Color,
    width: Float,
    dash: PathEffect?,
) {
    val path =
        Path().apply {
            points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x * density, p.y * density) else lineTo(p.x * density, p.y * density) }
        }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = dash))
}

@Preview(name = "대체 화면 · 달리는 중", widthDp = 390)
@Composable
private fun LiveRouteTrackRunPreview() {
    PreviewScreen {
        LiveRouteTrackMap(
            route = previewRoute(),
            dot = RunMapDot.RUN,
            contentDescription = "지도. 지금까지 1.2km",
            tag = "지금 12:06",
            modifier = Modifier.fillMaxWidth().height(LearnRunTheme.sizes.mapPreview),
        )
    }
}

@Preview(name = "대체 화면 · GPS 끊김", widthDp = 390)
@Composable
private fun LiveRouteTrackLostPreview() {
    PreviewScreen {
        LiveRouteTrackMap(
            route = previewRoute(withGap = true),
            dot = RunMapDot.LOST,
            contentDescription = "지도. 지금까지 1.2km",
            tag = "12:06에서 멈춤",
            showHeading = false,
            modifier = Modifier.fillMaxWidth().height(LearnRunTheme.sizes.mapPreview),
        )
    }
}

@Preview(name = "대체 화면 · 전체 맞춤", widthDp = 390)
@Composable
private fun LiveRouteTrackFitPreview() {
    PreviewScreen {
        LiveRouteTrackMap(
            route = previewRoute(),
            dot = RunMapDot.RUN,
            contentDescription = "지도. 지금까지 1.2km",
            tag = "지금 12:06",
            mode = LiveRouteCameraMode.FIT_ALL,
            kilometerPaces = listOf("7'49\""),
            tagPlacement = RunMapTagPlacement.UPPER_LEFT,
            padTop = RunMapDefaults.CardPadding,
            padBottom = RunMapDefaults.CardPadding,
            modifier = Modifier.fillMaxWidth().height(LearnRunTheme.sizes.mapPreview),
        )
    }
}

@Preview(name = "대체 화면 · 찾는 중", widthDp = 390)
@Composable
private fun LiveRouteTrackSearchPreview() {
    PreviewScreen {
        LiveRouteTrackMap(
            route = LiveRouteMapData.EMPTY,
            dot = RunMapDot.SEARCH,
            contentDescription = "지도",
            modifier = Modifier.fillMaxWidth().height(LearnRunTheme.sizes.mapPreview),
        )
    }
}

// 미리보기용 경로: 북동쪽으로 600m 갔다가 동쪽으로 600m. 끊긴 구간을 넣으면 가운데가 빈다.
private fun previewRoute(withGap: Boolean = false): LiveRouteMapData {
    val north = (0..30).map { RouteCoordinate(37.5 + it * 0.00018, 127.0 + it * 0.00006) }
    val east = (0..30).map { RouteCoordinate(37.5054 + it * 0.00001, 127.0018 + it * 0.00022) }
    val pieces =
        if (withGap) {
            listOf(
                LiveRoutePiece(north, listOf(LiveRouteSpan(0, 30, RunMapPace.IN_RANGE, dashed = false))),
                LiveRoutePiece(east.drop(8), listOf(LiveRouteSpan(0, 22, RunMapPace.SLOW, dashed = false))),
            )
        } else {
            val all = north + east
            listOf(
                LiveRoutePiece(
                    all,
                    listOf(
                        LiveRouteSpan(0, 20, RunMapPace.FAST, dashed = false),
                        LiveRouteSpan(20, 40, RunMapPace.IN_RANGE, dashed = false),
                        LiveRouteSpan(40, 46, RunMapPace.IN_RANGE, dashed = true),
                        LiveRouteSpan(46, all.lastIndex, RunMapPace.SLOW, dashed = false),
                    ),
                ),
            )
        }
    val last = pieces.last().points.last()
    return LiveRouteMapData(
        pieces = pieces,
        kilometers = listOf(LiveRouteKilometerMark(1, east[14], 469.0)),
        current = LiveRouteCurrentMark(last, 5.0, 85.0),
    )
}
