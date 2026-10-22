package com.learnrun.feature.report.route

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.learnrun.core.designsystem.route.RouteCanvas
import com.learnrun.core.designsystem.route.RouteMapData
import com.learnrun.feature.report.BuildConfig

/** 경로 지도를 무엇으로 그릴지. */
enum class RouteMapKind {
    KAKAO,
    CANVAS,
}

/**
 * 카카오맵과 [RouteCanvas] 중 하나를 고른다(research 5절, T084).
 * 플래그(`KAKAO_MAP_ENABLED`, release는 false 고정)가 꺼져 있거나 앱 키가 비었거나 SDK 초기화가 실패했거나
 * 기기 ABI가 SDK 지원 대상이 아니면 [RouteMapKind.CANVAS]다. 플래그가 꺼져 있으면 키가 있어도 카카오맵을 만들지 않는다.
 */
object RouteMapSelector {
    fun choose(
        enabled: Boolean,
        appKey: String,
        sdkInitialized: Boolean,
        abis: List<String>,
    ): RouteMapKind =
        when {
            !enabled -> RouteMapKind.CANVAS
            appKey.isBlank() -> RouteMapKind.CANVAS
            abis.none { it in KakaoMapInitializer.SUPPORTED_ABIS } -> RouteMapKind.CANVAS
            !sdkInitialized -> RouteMapKind.CANVAS
            else -> RouteMapKind.KAKAO
        }

    /** 이 빌드·기기의 선택. JVM 테스트와 x86_64 에뮬레이터는 항상 CANVAS다. */
    fun current(): RouteMapKind =
        choose(
            enabled = BuildConfig.KAKAO_MAP_ENABLED,
            appKey = BuildConfig.KAKAO_NATIVE_APP_KEY,
            sdkInitialized = KakaoMapInitializer.isInitialized,
            abis = Build.SUPPORTED_ABIS?.toList().orEmpty(),
        )
}

/**
 * 결과 화면 경로 블록. [kind]가 KAKAO여도 지도 오류(`MapLifeCycleCallback.onMapError`)가 나면 [RouteCanvas]로 바꾼다.
 * 경로 점이 없으면 지도를 띄우지 않고 "경로 없음"을 보인다. 지도가 늦게 떠도 다른 블록은 기다리지 않는다.
 */
@Composable
fun RouteMap(
    route: RouteMapData,
    modifier: Modifier = Modifier,
    kind: RouteMapKind = remember { RouteMapSelector.current() },
    kakaoMap: @Composable (route: RouteMapData, modifier: Modifier, onMapError: () -> Unit) -> Unit = { r, m, onError ->
        KakaoRouteMap(route = r, modifier = m, onMapError = onError)
    },
) {
    var mapFailed by remember { mutableStateOf(false) }
    if (kind == RouteMapKind.KAKAO && !mapFailed && !route.isEmpty) {
        kakaoMap(route, modifier) { mapFailed = true }
    } else {
        RouteCanvas(route = route, modifier = modifier)
    }
}
