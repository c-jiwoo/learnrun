package com.learnrun.feature.tracking.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import com.kakao.vectormap.GestureType
import com.kakao.vectormap.KakaoMap
import com.kakao.vectormap.KakaoMapReadyCallback
import com.kakao.vectormap.LatLng
import com.kakao.vectormap.MapGravity
import com.kakao.vectormap.MapLifeCycleCallback
import com.kakao.vectormap.MapView
import com.kakao.vectormap.camera.CameraAnimation
import com.kakao.vectormap.camera.CameraUpdateFactory
import com.kakao.vectormap.route.RouteLine
import com.kakao.vectormap.route.RouteLineOptions
import com.kakao.vectormap.route.RouteLinePattern
import com.kakao.vectormap.route.RouteLineSegment
import com.kakao.vectormap.route.RouteLineStyle
import com.learnrun.core.designsystem.component.LiveRouteCameraMode
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.component.RunMapKilometerMark
import com.learnrun.core.designsystem.component.RunMapMarkers
import com.learnrun.core.designsystem.component.RunMapPace
import com.learnrun.core.designsystem.component.runMapDescription
import com.learnrun.core.designsystem.route.LiveRouteSpan
import com.learnrun.core.designsystem.route.RouteCoordinate
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.map.MapViewLifecycleEffect
import com.learnrun.core.map.mapPauseCover
import com.learnrun.core.map.rememberMapPauseCover
import kotlin.math.PI

/**
 * 카카오맵 위 달리는 중 지도(017 US1). 경로 선은 SDK RouteLine으로, 지금 위치·말풍선·1km 표시는 대체 화면과 같은
 * 공용 그리기(RunMapMarkers)를 MapView 위에 올려 그린다. 지도는 북쪽이 위이고 돌리거나 기울이지 않는다.
 *
 * 경로 좌표는 SDK 안에서 그리기만 하고 로그·서버로 보내지 않는다. 지도 타일 요청에는 보이는 영역이 실려 카카오로 간다(FR-013).
 * 화면이 꺼지면 MapViewLifecycleEffect가 지도를 멈춰 그리지 않는다(FR-015). 인증 실패·네이티브 오류는 [onMapError]로 알린다.
 */
@Composable
internal fun KakaoRunMap(
    args: LiveRouteMapArgs,
    onMapError: () -> Unit,
    onUserMove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val currentOnMapError by rememberUpdatedState(onMapError)
    val currentOnUserMove by rememberUpdatedState(onUserMove)
    val style = rememberKakaoRouteStyle()
    val mapView = remember { MapView(context) }
    val cover = rememberMapPauseCover()
    val coverColor = LearnRunTheme.colors.surfaceSunken
    var map by remember { mutableStateOf<KakaoMap?>(null) }
    // 카메라가 움직일 때마다 올려 지도 좌표 → 화면 좌표를 다시 구한다.
    var cameraMoves by remember { mutableIntStateOf(0) }
    val lines = remember { KakaoRouteLines() }
    val shift = remember { CameraShift() }

    BoxWithConstraints(modifier) {
        val description = runMapDescription(args.contentDescription, args.dot)
        val widthPx = with(density) { maxWidth.roundToPx() }
        val heightPx = with(density) { maxHeight.roundToPx() }
        val padPx = with(density) { KakaoPadding(args.padSide.roundToPx(), args.padTop.roundToPx(), args.padBottom.roundToPx()) }
        // 지도를 만들 때 이미 따라갈 위치를 알면 처음 카메라를 그 자리에 둔다. SDK 기본 위치(판교)를 그렸다가 옮겨 가지 않는다(S15P31E104-683).
        val initialCamera = remember { initialFollowCamera(args, centered = padPx.top == padPx.bottom) }
        AndroidView(
            modifier =
                Modifier.fillMaxSize().mapPauseCover(cover, coverColor).semantics {
                    contentDescription = description
                    role = Role.Image
                },
            factory = {
                mapView.apply {
                    start(
                        object : MapLifeCycleCallback() {
                            override fun onMapDestroy() = Unit

                            // 인증 실패·네이티브 오류. 예외 내용은 로그로 남기지 않는다.
                            override fun onMapError(error: Exception) = currentOnMapError()
                        },
                        object : KakaoMapReadyCallback() {
                            override fun getPosition(): LatLng = initialCamera?.latLng() ?: super.getPosition()

                            override fun getZoomLevel(): Int = if (initialCamera != null) FOLLOW_ZOOM else super.getZoomLevel()

                            override fun onMapReady(kakaoMap: KakaoMap) {
                                kakaoMap.setOnCameraMoveEndListener { movedMap, _, _ ->
                                    // 첫 이동이 끝난 뒤에야 화면 좌표가 새 카메라 기준이라, 가운데 맞춤 보정은 여기서 한다(T072).
                                    shift.apply(movedMap)
                                    cameraMoves += 1
                                }
                                // 손동작으로 움직이면 따라가기를 멈춘다. 코드로 옮긴 카메라는 GestureType.Unknown으로 온다(구현 때 2.15.2에서 확인).
                                kakaoMap.setOnCameraMoveStartListener { _, gesture ->
                                    if (gesture !=
                                        GestureType.Unknown
                                    ) {
                                        currentOnUserMove()
                                    }
                                }
                                map = kakaoMap
                            }
                        },
                    )
                }
            },
        )

        // 지도를 start한 뒤에 생명주기를 붙인다. 이 AndroidView는 BoxWithConstraints 안이라 바깥에서 붙이면
        // 화면이 이미 RESUMED일 때 start 전에 resume을 불러 SDK가 NullPointerException을 낸다(017 T063).
        MapViewLifecycleEffect(mapView, cover)
        val ready = map
        LaunchedEffect(ready, args.gesturesEnabled, padPx) {
            ready ?: return@LaunchedEffect
            GestureType.entries.forEach { ready.setGestureEnable(it, args.gesturesEnabled && it in FREE_GESTURES) }
            // 업체 로고·저작권은 아래 카드·시트에 가리지 않게 가려지지 않는 영역 왼쪽 아래에 둔다(FR-014).
            ready.logo?.setPosition(MapGravity.LEFT or MapGravity.BOTTOM, padPx.side.toFloat(), padPx.bottom.toFloat())
            // SDK 비대칭 여백은 기대한 대로 중심을 옮기지 않아 쓰지 않는다. 가운데 맞춤은 centerInView가 화면 좌표로 한다(T072).
            ready.setPadding(0, 0, 0, 0)
        }
        LaunchedEffect(ready, args.route, style) {
            ready ?: return@LaunchedEffect
            lines.update(ready, LiveRouteChunks.of(args.route), style)
        }
        val current = args.route.current?.at
        val bounds = args.route.bounds
        // 위 카드·흐린 띠와 아래 카드·시트에 가리지 않는 영역의 가운데(px)
        val view = KakaoView(widthPx, heightPx, padPx)
        // 따라가기를 새로 시작하면(모드·지도 크기 변경) 첫 위치로 바로 간다. 그 뒤로는 흔들림을 걸러 목표가 바뀔 때만 옮긴다(019 FR-009).
        val follow = remember(ready, args.mode, view) { FollowCameraTarget() }
        val followTarget = if (args.mode == LiveRouteCameraMode.FOLLOW) follow.next(args.route.current) else null
        LaunchedEffect(ready, args.mode, followTarget, bounds, view) {
            ready ?: return@LaunchedEffect
            when (args.mode) {
                LiveRouteCameraMode.FOLLOW -> {
                    followTarget?.let { ready.follow(it.latLng(), view, shift) }
                }

                LiveRouteCameraMode.FIT_ALL -> {
                    bounds?.let {
                        val center = LatLng.from((it.south + it.north) / 2, (it.west + it.east) / 2)
                        // 경로가 한 점이거나 아주 짧으면 맞출 상자가 없어 SDK가 타일 없는 확대 수준까지 들어간다(T071).
                        // 그때는 따라가기와 같은 확대 수준으로 가운데에 둔다.
                        if (it.north - it.south < MIN_FIT_SPAN_DEGREES && it.east - it.west < MIN_FIT_SPAN_DEGREES) {
                            ready.centerInView(center, FOLLOW_ZOOM, view, shift)
                        } else {
                            // 가려지는 위아래 높이만큼 여백을 잡아 맞춘다. 맞춘 경로 가운데는 이동이 끝난 뒤 가려지지 않는 영역 가운데로 옮긴다.
                            val corners = arrayOf(LatLng.from(it.south, it.west), LatLng.from(it.north, it.east))
                            val padding = maxOf(padPx.side, (padPx.top + padPx.bottom) / 2)
                            shift.request(view)
                            ready.moveCamera(CameraUpdateFactory.fitMapPoints(corners, padding))
                        }
                    }
                }

                LiveRouteCameraMode.FREE -> {
                    Unit
                }
            }
        }

        if (ready != null) {
            // 지금 위치·1km 표시는 늘 SDK의 좌표→화면 변환으로 실제 자리에 올린다. 카메라가 움직이면 다시 구한다(T072).
            val scale = density.density
            val marks =
                remember(ready, cameraMoves, args.route, args.kilometerPaces) {
                    args.route.kilometers.mapIndexedNotNull { i, mark ->
                        ready.toScreenPoint(mark.at.latLng())?.let { p ->
                            RunMapKilometerMark(
                                mark.kilometer,
                                Offset(p.x / scale, p.y / scale),
                                args.kilometerPaces?.getOrNull(i).orEmpty(),
                            )
                        }
                    }
                }
            val me =
                remember(ready, cameraMoves, current, followTarget, args.mode, args.dot, view) {
                    when {
                        // 첫 위치 전 GPS 찾는 중이면 가운데에 찾는 중 원만 그린다. 지도 위치는 내 위치가 아니다.
                        current == null -> {
                            Offset(view.centerX / scale, view.centerY / scale).takeIf { args.dot == RunMapDot.SEARCH }
                        }

                        // 따라가는 위치면 카메라가 그 자리를 가운데에 두므로 가운데에 그린다. 카메라가 미끄러지듯 옮겨 가는 동안에도
                        // 지금 위치 표시가 앞서 갔다 돌아오지 않는다(019 FR-009).
                        current == followTarget -> {
                            Offset(view.centerX / scale, view.centerY / scale)
                        }

                        else -> {
                            ready.toScreenPoint(current.latLng())?.let { Offset(it.x / scale, it.y / scale) }
                        }
                    }
                }
            val heading =
                args.route.current
                    ?.headingDegrees
                    ?.takeIf { args.showHeading }
                    ?.let { ((it - 90.0) * PI / 180.0).toFloat() }
            RunMapMarkers(
                dot = args.dot,
                me = me,
                headingRadians = heading,
                tag = args.tag,
                tagPlacement = args.tagPlacement,
                kilometers = marks,
                showKilometerBubbles = args.kilometerPaces != null,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** 달리기 화면이 카카오맵을 쓸 수 있을 때 넘기는 렌더러. */
val kakaoRunMapRenderer: KakaoRunMapRenderer = { args, onMapError, onUserMove, modifier ->
    KakaoRunMap(args, onMapError, onUserMove, modifier)
}

private data class KakaoPadding(
    val side: Int,
    val top: Int,
    val bottom: Int,
)

/** 지도 크기와 가려지지 않는 영역의 가운데(px). */
private data class KakaoView(
    val width: Int,
    val height: Int,
    val padding: KakaoPadding,
) {
    val centerX: Int get() = width / 2
    val centerY: Int get() = padding.top + (height - padding.top - padding.bottom) / 2
}

/**
 * 가운데 맞춤 보정. [target]을 지도 가운데로 옮긴 뒤(첫 이동), 카메라 이동이 끝나면 [apply]가 원하는 자리와의 차이만큼
 * 화면 좌표로 한 번 더 옮긴다. moveCamera 직후에는 화면 좌표가 이전 카메라 기준이라 바로 계산하면 엉뚱한 곳으로 간다(T072).
 */
private class CameraShift {
    private var pending: KakaoView? = null

    fun request(view: KakaoView) {
        pending = view.takeIf { it.centerX != it.width / 2 || it.centerY != it.height / 2 }
    }

    fun apply(map: KakaoMap) {
        val view = pending ?: return
        pending = null
        val dx = view.centerX - view.width / 2
        val dy = view.centerY - view.height / 2
        map.fromScreenPoint(view.width / 2 - dx, view.height / 2 - dy)?.let { map.moveCamera(CameraUpdateFactory.newCenterPosition(it)) }
    }
}

/**
 * 따라가기(019 FR-009). 이미 따라가기 확대 수준이면 가운데 맞춤 보정을 미리 계산한 좌표로 한 번, 애니메이션으로 옮긴다.
 * 확대 수준이 다르면(처음 한 번) 화면 좌표 비율을 아직 모르므로 [centerInView]로 맞춘다.
 */
private fun KakaoMap.follow(
    target: LatLng,
    view: KakaoView,
    shift: CameraShift,
) {
    if (cameraPosition?.zoomLevel != FOLLOW_ZOOM) {
        centerInView(target, FOLLOW_ZOOM, view, shift)
        return
    }
    moveCamera(CameraUpdateFactory.newCenterPosition(shiftedCenter(target, view) ?: target), CameraAnimation.from(FOLLOW_ANIMATION_MS))
}

/**
 * [target]이 가려지지 않는 영역 가운데에 오도록 하는 카메라 중심. 같은 확대 수준에서는 화면 거리와 위경도 차이의 비율이 거의 같아
 * 지금 카메라로 잰 차이를 그대로 더한다. 위아래 여백이 같으면 [target] 그대로다.
 */
private fun KakaoMap.shiftedCenter(
    target: LatLng,
    view: KakaoView,
): LatLng? {
    val dx = view.centerX - view.width / 2
    val dy = view.centerY - view.height / 2
    if (dx == 0 && dy == 0) return target
    val middle = fromScreenPoint(view.width / 2, view.height / 2) ?: return null
    val wanted = fromScreenPoint(view.width / 2 - dx, view.height / 2 - dy) ?: return null
    return LatLng.from(target.latitude + wanted.latitude - middle.latitude, target.longitude + wanted.longitude - middle.longitude)
}

/** [target]을 가려지지 않는 영역 가운데에 둔다(T072). [zoom]이 null이면 지금 확대 수준을 그대로 둔다. */
private fun KakaoMap.centerInView(
    target: LatLng,
    zoom: Int?,
    view: KakaoView,
    shift: CameraShift,
) {
    shift.request(view)
    moveCamera(if (zoom != null) CameraUpdateFactory.newCenterPosition(target, zoom) else CameraUpdateFactory.newCenterPosition(target))
}

/** 카카오맵 경로 선 색·굵기(px). DESIGN.md 페이스·GPS 색 토큰에서 만든다. */
internal data class KakaoRouteStyle(
    val lineWidthPx: Float,
    val casingWidthPx: Float,
    val casing: Int,
    val default: Int,
    val inRange: Int,
    val fast: Int,
    val slow: Int,
    val weak: Int,
) {
    fun colorOf(pace: RunMapPace?): Int =
        when (pace) {
            null, RunMapPace.WEAK_GPS -> default
            RunMapPace.IN_RANGE -> inRange
            RunMapPace.FAST -> fast
            RunMapPace.SLOW -> slow
        }
}

@Composable
private fun rememberKakaoRouteStyle(): KakaoRouteStyle {
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val density = LocalDensity.current
    return remember(colors, sizes, density) {
        with(density) {
            KakaoRouteStyle(
                lineWidthPx = sizes.routeLine.toPx(),
                casingWidthPx = sizes.routeLine.toPx() / 2,
                casing = colors.surface.toArgb(),
                default = colors.gpsGood.toArgb(),
                inRange = colors.paceInRange.line.toArgb(),
                fast = colors.paceFast.line.toArgb(),
                slow = colors.paceSlow.line.toArgb(),
                weak = colors.gpsWeak.toArgb(),
            )
        }
    }
}

/**
 * 그려 둔 경로 선을 묶음([LiveRouteChunk]) 단위로 들고 있다. 바뀐 묶음만 선을 다시 만들고, 없어진 묶음의 선은 지운다.
 * 끊긴 구간은 서로 다른 선이라 잇지 않는다.
 */
private class KakaoRouteLines {
    private val drawn = mutableMapOf<String, Pair<LiveRouteChunk, RouteLine>>()

    fun update(
        map: KakaoMap,
        chunks: List<LiveRouteChunk>,
        style: KakaoRouteStyle,
    ) {
        val layer = map.routeLineManager?.layer ?: return
        val ids = chunks.map { it.id }.toSet()
        drawn.keys.filter { it !in ids }.forEach { id -> drawn.remove(id)?.second?.let(layer::remove) }
        chunks.forEach { chunk ->
            val existing = drawn[chunk.id]
            if (existing?.first == chunk) return@forEach
            existing?.second?.let(layer::remove)
            val segments = chunk.spans.map { span -> segment(chunk, span, style) }
            if (segments.isEmpty()) {
                drawn.remove(chunk.id)
                return@forEach
            }
            layer.addRouteLine(RouteLineOptions.from(segments))?.let { drawn[chunk.id] = chunk to it }
        }
    }

    private fun segment(
        chunk: LiveRouteChunk,
        span: LiveRouteSpan,
        style: KakaoRouteStyle,
    ): RouteLineSegment {
        val points = chunk.points.subList(span.from, span.to + 1).map { it.latLng() }
        val line =
            if (span.dashed) {
                // GPS가 약했던 구간은 주황 점을 이어 찍은 점선이다.
                RouteLineStyle.from(RouteLinePattern.from(weakDot(style), style.lineWidthPx * 2))
            } else {
                RouteLineStyle.from(style.lineWidthPx, style.colorOf(span.pace), style.casingWidthPx, style.casing)
            }
        return RouteLineSegment.from(points, line)
    }

    private var dot: Bitmap? = null

    private fun weakDot(style: KakaoRouteStyle): Bitmap =
        dot ?: run {
            val size = (style.lineWidthPx * 1.5f).toInt().coerceAtLeast(2)
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = style.weak }
                Canvas(bitmap).drawCircle(size / 2f, size / 2f, size / 2f, paint)
                dot = bitmap
            }
        }
}

/**
 * 지도를 처음 띄울 카메라 중심. 따라가기이고 지금 위치를 이미 알며, 가려지는 위아래 여백이 같아 가운데 맞춤 보정이 필요 없을 때만
 * 그 위치를 돌려준다. 보정이 필요하면 null이라 지금처럼 띄운 뒤 옮긴다.
 */
internal fun initialFollowCamera(
    args: LiveRouteMapArgs,
    centered: Boolean,
): RouteCoordinate? =
    args.route.current
        ?.at
        ?.takeIf { args.mode == LiveRouteCameraMode.FOLLOW && centered }

private fun RouteCoordinate.latLng(): LatLng = LatLng.from(latitude, longitude)

// 따라가기 확대 수준. 골목까지 보이는 정도다.
private const val FOLLOW_ZOOM = 16

// 따라가기 카메라 이동 시간(ms). 1초마다 오는 위치 사이에 끝나도록 짧게 둔다(초안 값).
private const val FOLLOW_ANIMATION_MS = 600

// 전체 맞춤을 하는 최소 경로 폭(도). 위도 0.0015도는 약 170m다.
private const val MIN_FIT_SPAN_DEGREES = 0.0015

// 펼친 지도에서 받는 손동작. 돌리기·기울이기는 받지 않아 지도는 늘 북쪽이 위다.
private val FREE_GESTURES =
    setOf(GestureType.Pan, GestureType.Zoom, GestureType.OneFingerDoubleTap, GestureType.TwoFingerSingleTap, GestureType.OneFingerZoom)
