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
    val available = remember { KakaoMapAvailability.current() }
    var mapFailed by remember { mutableStateOf(false) }
    // 카카오맵은 지금 위치를 안 뒤에 띄워 처음부터 그 자리·따라가기 확대 수준으로 그린다. 위치 전에 띄우면 SDK 기본 위치(판교)를
    // 넓게 그렸다가 위치가 오면 확대해 다시 그려 지도가 두 번 바뀌었다(S15P31E104-683). 한 번 띄운 지도는 위치가 사라져도 그대로 둔다.
    var kakaoStarted by remember { mutableStateOf(false) }
    if (usesKakaoPreRunMap(available, kakaoStarted, location)) kakaoStarted = true
    val kakao = kakaoRunMapRenderer.takeIf { kakaoStarted }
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

/** 출발 전 지도를 카카오맵으로 그릴지. 카카오맵을 쓸 수 있고, 이미 띄웠거나 지금 위치를 알 때다(S15P31E104-683). */
internal fun usesKakaoPreRunMap(
    available: Boolean,
    started: Boolean,
    location: LocationFix?,
): Boolean = available && (started || location != null)
