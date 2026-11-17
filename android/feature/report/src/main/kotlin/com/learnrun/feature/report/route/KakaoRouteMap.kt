package com.learnrun.feature.report.route

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import com.kakao.vectormap.KakaoMap
import com.kakao.vectormap.KakaoMapReadyCallback
import com.kakao.vectormap.LatLng
import com.kakao.vectormap.MapLifeCycleCallback
import com.kakao.vectormap.MapView
import com.kakao.vectormap.camera.CameraUpdateFactory
import com.kakao.vectormap.label.LabelOptions
import com.kakao.vectormap.label.LabelStyle
import com.kakao.vectormap.label.LabelStyles
import com.kakao.vectormap.label.LabelTextBuilder
import com.kakao.vectormap.label.LabelTextStyle
import com.kakao.vectormap.route.RouteLineOptions
import com.kakao.vectormap.route.RouteLineSegment
import com.kakao.vectormap.route.RouteLineStyle
import com.kakao.vectormap.route.RouteLineStyles
import com.learnrun.core.designsystem.route.RouteCoordinate
import com.learnrun.core.designsystem.route.RouteMapData
import com.learnrun.core.designsystem.route.RoutePaceTone
import com.learnrun.core.designsystem.route.routeToneColors
import com.learnrun.core.designsystem.theme.LearnRunTheme
import com.learnrun.core.map.MapViewLifecycleEffect
import com.learnrun.core.map.mapPauseCover
import com.learnrun.core.map.rememberMapPauseCover
import com.learnrun.feature.report.R

object KakaoRouteMapTestTags {
    const val MAP = "route_kakao_map"
}

/** 카카오맵 위에 그릴 때 쓰는 색(ARGB)·크기(px). DESIGN.md 경로 지도 토큰에서 만든다. */
private data class KakaoRouteStyle(
    val lineWidthPx: Float,
    val lineColor: Int,
    val toneColors: Map<RoutePaceTone, Int>,
    val breakColor: Int,
    val startTextColor: Int,
    val endTextColor: Int,
    val textSizePx: Int,
    val cameraPaddingPx: Int,
    val startText: String,
    val endText: String,
)

/**
 * 카카오맵 SDK v2 위에 경로 선(RouteLine), 끊긴 구간(다른 색 선), 출발·도착 라벨을 그리고 카메라를 경로 경계 상자에 맞춘다(T084).
 * `MapView`는 화면 생명주기에 맞춰 resume·pause하고 화면을 떠나면 finish한다(core:map `MapViewLifecycleEffect`).
 * 경로 좌표는 SDK 안에서만 쓰고 서버·로그로 보내지 않는다. 지도 타일 요청에는 보이는 영역이 실려 카카오로 간다(research 5절, 001 결정 대기).
 * 초기화·인증이 실패하면 [onMapError]를 불러 [RouteMap]이 RouteCanvas로 바꾼다.
 */
@Composable
fun KakaoRouteMap(
    route: RouteMapData,
    modifier: Modifier = Modifier,
    onMapError: () -> Unit,
) {
    val context = LocalContext.current
    val currentOnMapError by rememberUpdatedState(onMapError)
    val colors = LearnRunTheme.colors
    val sizes = LearnRunTheme.sizes
    val toneColors = routeToneColors()
    val density = LocalDensity.current
    val style =
        with(density) {
            KakaoRouteStyle(
                lineWidthPx = sizes.routeLine.toPx(),
                lineColor = colors.gpsGood.toArgb(),
                toneColors = toneColors.mapValues { it.value.toArgb() },
                breakColor = colors.gpsLost.toArgb(),
                startTextColor = colors.successText.toArgb(),
                endTextColor = colors.primaryText.toArgb(),
                textSizePx =
                    LearnRunTheme.typography.caption.fontSize
                        .roundToPx(),
                cameraPaddingPx = sizes.routeMarker.roundToPx() * 2,
                startText = stringResource(R.string.report_route_start),
                endText = stringResource(R.string.report_route_end),
            )
        }
    val mapView = remember { MapView(context) }
    val cover = rememberMapPauseCover()
    MapViewLifecycleEffect(mapView, cover)
    AndroidView(
        modifier =
            modifier
                .fillMaxWidth()
                .height(sizes.routeMapHeight)
                .clip(LearnRunTheme.shapes.inset)
                .mapPauseCover(cover, colors.surfaceSunken)
                .testTag(KakaoRouteMapTestTags.MAP),
        factory = {
            mapView.apply {
                start(
                    object : MapLifeCycleCallback() {
                        override fun onMapDestroy() = Unit

                        // 인증 실패·네이티브 오류. 예외 내용에 좌표가 없더라도 로그로 남기지 않는다.
                        override fun onMapError(error: Exception) = currentOnMapError()
                    },
                    object : KakaoMapReadyCallback() {
                        override fun onMapReady(map: KakaoMap) = map.drawRoute(route, style)
                    },
                )
            }
        },
    )
}

private fun RouteCoordinate.toLatLng(): LatLng = LatLng.from(latitude, longitude)

private fun KakaoMap.drawRoute(
    route: RouteMapData,
    style: KakaoRouteStyle,
) {
    val lineStyles = RouteLineStyles.from(RouteLineStyle.from(style.lineWidthPx, style.lineColor))
    val breakStyles = RouteLineStyles.from(RouteLineStyle.from(style.lineWidthPx, style.breakColor))
    // 끊긴 구간은 선을 나눠 회색 선으로 잇는다. 이어진 조각은 경로 색이다.
    // 1km 구간이 얹혀 있으면 구간 페이스 색 선으로 나눠 그린다.
    val lines =
        if (route.sections.isEmpty()) {
            route.pieces.filter { it.size >= 2 }.map { piece -> RouteLineSegment.from(piece.map { it.toLatLng() }, lineStyles) }
        } else {
            route.sections.filter { it.points.size >= 2 }.map { section ->
                val color = style.toneColors[section.tone] ?: style.lineColor
                RouteLineSegment.from(
                    section.points.map { it.toLatLng() },
                    RouteLineStyles.from(RouteLineStyle.from(style.lineWidthPx, color)),
                )
            }
        }
    val segments =
        lines +
            route.breaks.map { gap -> RouteLineSegment.from(listOf(gap.from.toLatLng(), gap.to.toLatLng()), breakStyles) }
    if (segments.isNotEmpty()) routeLineManager?.layer?.addRouteLine(RouteLineOptions.from(segments))

    val labels = labelManager?.layer
    route.start?.let { point ->
        labels?.addLabel(label(point, style.startText, style.startTextColor, style.textSizePx))
    }
    route.end?.let { point ->
        labels?.addLabel(label(point, style.endText, style.endTextColor, style.textSizePx))
    }
    route.bounds?.let { box ->
        val corners = arrayOf(LatLng.from(box.south, box.west), LatLng.from(box.north, box.east))
        moveCamera(CameraUpdateFactory.fitMapPoints(corners, style.cameraPaddingPx))
    }
}

private fun label(
    point: RouteCoordinate,
    text: String,
    color: Int,
    textSizePx: Int,
): LabelOptions =
    LabelOptions
        .from(point.toLatLng())
        .setStyles(LabelStyles.from(LabelStyle.from(LabelTextStyle.from(textSizePx, color))))
        .setTexts(LabelTextBuilder().setTexts(text))
