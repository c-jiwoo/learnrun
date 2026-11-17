package com.learnrun.core.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kakao.vectormap.MapView

/**
 * [lifecycle]에 맞춰 지도를 resume·pause하고, 돌려준 함수를 부르면 observer를 지우고 [onFinish]를 한 번 부른다.
 * 화면이 꺼지면 ON_PAUSE가 와서 지도를 그리지 않는다(017 FR-015). 해제 함수는 여러 번 불러도 한 번만 정리한다.
 */
fun bindMapViewLifecycle(
    lifecycle: Lifecycle,
    onResume: () -> Unit,
    onPause: () -> Unit,
    onFinish: () -> Unit,
): () -> Unit {
    val observer =
        LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> onResume()
                Lifecycle.Event.ON_PAUSE -> onPause()
                else -> Unit
            }
        }
    lifecycle.addObserver(observer)
    var disposed = false
    return {
        if (!disposed) {
            disposed = true
            lifecycle.removeObserver(observer)
            onFinish()
        }
    }
}

/**
 * 화면 생명주기에 [mapView]를 묶는다. composition을 떠나면 observer를 지우고 지도를 finish한다.
 *
 * 지도는 SurfaceView라 화면 전환 페이드(Compose alpha)를 따르지 않아서, 뒤로 가기로 나가는 동안 화면은 흐려지는데 지도만 그대로 남는
 * 잔상이 생겼다(S15P31E104-650). 나가는 화면은 뒤로 키·뒤로 제스처 모두 전환이 시작될 때 RESUMED에서 내려오므로 ON_PAUSE에서
 * 지도 마지막 그림을 떠 돌려준 [MapPauseCover]로 같은 자리에 깔고 지도 틀을 숨긴다. 덮개는 화면과 같이 페이드한다.
 * 제스처를 취소하거나 앱으로 돌아오면 ON_RESUME에서 덮개를 걷고 지도를 다시 보인다. 순서는 [MapPauseController]가 맡는다.
 *
 * SurfaceView 자체는 숨기지 않는다. 숨기면 surface를 없애느라 지도 엔진을 기다려 몇 프레임 멈췄다. 틀(FrameLayout)만 숨기면
 * surface는 남아 있지만 그려지지 않아 불투명한 화면 아래에 가려진다.
 *
 * [cover]는 [rememberMapPauseCover]로 만들어 지도 `AndroidView`의 modifier에 [mapPauseCover]로 붙인다.
 */
@Composable
fun MapViewLifecycleEffect(
    mapView: MapView,
    cover: MapPauseCover,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val controller =
            MapPauseController(
                cover = cover,
                container = mapView,
                capture = { onDone -> captureMapSurface(mapView.surfaceView, onDone) },
                pauseMap = mapView::pause,
                resumeMap = mapView::resume,
            )
        val dispose =
            bindMapViewLifecycle(
                lifecycle,
                onResume = controller::onResume,
                onPause = controller::onPause,
                onFinish = {
                    controller.dispose()
                    mapView.finish()
                },
            )
        onDispose { dispose() }
    }
}

/** 지도 하나에 쓸 pause 덮개. */
@Composable
fun rememberMapPauseCover(): MapPauseCover = remember { MapPauseCover() }
