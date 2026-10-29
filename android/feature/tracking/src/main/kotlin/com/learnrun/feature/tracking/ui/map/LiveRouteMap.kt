package com.learnrun.feature.tracking.ui.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import com.learnrun.core.designsystem.component.LiveRouteCameraMode
import com.learnrun.core.designsystem.component.LiveRouteFreeView
import com.learnrun.core.designsystem.component.LiveRouteTrackMap
import com.learnrun.core.designsystem.component.RunMapDefaults
import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.designsystem.component.RunMapTagPlacement
import com.learnrun.core.designsystem.route.LiveRouteMapData

object LiveRouteMapTestTags {
    const val TRACK = "live_route_track"
    const val KAKAO = "live_route_kakao"
}

/** 작은 지도·펼친 지도가 렌더러에 넘기는 값(017 contracts 3절). 카카오맵과 대체 화면이 같은 값을 그린다. */
@Immutable
data class LiveRouteMapArgs(
    val route: LiveRouteMapData,
    val dot: RunMapDot,
    val tag: String?,
    val contentDescription: String,
    val mode: LiveRouteCameraMode = LiveRouteCameraMode.FOLLOW,
    val padTop: Dp = RunMapDefaults.PadTop,
    val padBottom: Dp = RunMapDefaults.PadBottom,
    val padSide: Dp = RunMapDefaults.PadSide,
    val kilometerPaces: List<String>? = null,
    val tagPlacement: RunMapTagPlacement = RunMapTagPlacement.ABOVE,
    val showHeading: Boolean = true,
    val gesturesEnabled: Boolean = false,
    val freeView: LiveRouteFreeView = LiveRouteFreeView.NONE,
) {
    override fun toString(): String = "LiveRouteMapArgs(route=$route, dot=$dot, mode=$mode)"
}

/** 카카오맵 렌더러. 지도를 띄운 뒤 SDK 오류가 나면 `onMapError`를, 사용자가 손으로 지도를 움직이면 `onUserMove`를 부른다. */
typealias KakaoRunMapRenderer =
    @Composable (args: LiveRouteMapArgs, onMapError: () -> Unit, onUserMove: () -> Unit, modifier: Modifier) -> Unit

/**
 * 달리는 중 지도 진입점(017 contracts 3절). 카카오맵을 쓸 수 있고 이번 run에 지도 오류가 없었으면 [kakao]로,
 * 아니면 지도 배경 없이 실제 경로를 그리는 대체 화면으로 그린다. 오류가 나면 지도 자리만 바뀌고 다른 화면 영역은 그대로다.
 * 타일을 못 받는 것은 오류가 아니다. 그때도 경로와 지금 위치는 카카오맵 위에 그대로 그린다.
 *
 * @param kakao null이면(키·플래그가 없거나 SDK를 쓸 수 없는 기기) 항상 대체 화면이다.
 * @param mapFailed 이번 run에 지도 오류가 이미 났는지. 화면 밖([LiveRouteMapFailures])에서 들고 있다.
 * @param onUserMove 펼친 지도에서 손으로 지도를 움직였다. 대체 화면은 움직인 화면을, 카카오맵은 null을 넘긴다(카메라는 SDK가 들고 있다).
 */
@Composable
fun LiveRouteMap(
    args: LiveRouteMapArgs,
    kakao: KakaoRunMapRenderer?,
    mapFailed: Boolean,
    onMapError: () -> Unit,
    modifier: Modifier = Modifier,
    onUserMove: (LiveRouteFreeView?) -> Unit = {},
) {
    if (kakao != null && !mapFailed) {
        kakao(args, onMapError, { onUserMove(null) }, modifier.testTag(LiveRouteMapTestTags.KAKAO))
        return
    }
    LiveRouteTrackMap(
        route = args.route,
        dot = args.dot,
        contentDescription = args.contentDescription,
        tag = args.tag,
        mode = args.mode,
        padTop = args.padTop,
        padBottom = args.padBottom,
        padSide = args.padSide,
        kilometerPaces = args.kilometerPaces,
        tagPlacement = args.tagPlacement,
        showHeading = args.showHeading,
        freeView = args.freeView,
        onFreeViewChange = if (args.gesturesEnabled) onUserMove else null,
        modifier = modifier.testTag(LiveRouteMapTestTags.TRACK),
    )
}
