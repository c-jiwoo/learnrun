package com.learnrun.app.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.learnrun.core.designsystem.component.RunMapDefaults
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.route.LiveRouteCurrentMark
import com.learnrun.core.designsystem.route.LiveRouteMapData
import com.learnrun.core.designsystem.route.RouteCoordinate
import com.learnrun.core.domain.tracking.LocationFix
import com.learnrun.core.map.KakaoMapAvailability
import com.learnrun.feature.tracking.ui.map.LiveRouteMap
import com.learnrun.feature.tracking.ui.map.LiveRouteMapArgs
import com.learnrun.feature.tracking.ui.map.kakaoRunMapRenderer

/**
 * 출발 전 지도 카드(017 US5). 달리는 중 지도와 같은 진입점이라 카카오맵을 쓸 수 있으면 카카오맵 위에,
 * 아니면 지도 배경 없이 지금 위치만 그린다. 경로는 없다. 지도 오류가 나면 이 화면에 있는 동안 대체 화면을 쓴다.
 */
@Composable
fun PreRunLocationMap(
    dot: RunMapDot,
    tag: String,
    contentDescription: String,
    location: LocationFix?,
    modifier: Modifier = Modifier,
) {
    val kakao = remember { kakaoRunMapRenderer.takeIf { KakaoMapAvailability.current() } }
    var mapFailed by remember { mutableStateOf(false) }
    val route =
        remember(location) {
            LiveRouteMapData(
                pieces = emptyList(),
                kilometers = emptyList(),
                current = location?.let { LiveRouteCurrentMark(RouteCoordinate(it.latitude, it.longitude), it.accuracyMeters, null) },
            )
        }
    LiveRouteMap(
        args =
            LiveRouteMapArgs(
                route = route,
                dot = dot,
                tag = tag,
                contentDescription = contentDescription,
                padTop = RunMapDefaults.CardPadding,
                padBottom = RunMapDefaults.CardPadding,
                showHeading = false,
            ),
        kakao = kakao,
        mapFailed = mapFailed,
        onMapError = { mapFailed = true },
        modifier = modifier,
    )
}
