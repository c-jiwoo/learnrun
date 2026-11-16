package com.learnrun.core.map

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
 * pause할 때 지도 surface도 숨기고 resume할 때 다시 보인다. 지도는 SurfaceView라 화면 전환 페이드(Compose alpha)를 따르지 않아서,
 * 뒤로 가기로 나가는 동안 화면은 흐려지는데 지도만 그대로 남는 잔상이 생겼다(S15P31E104-650). 나가는 화면은 뒤로 키·뒤로 제스처
 * 모두 전환이 시작될 때 RESUMED에서 내려오므로 ON_PAUSE에서 숨기면 페이드 내내 지도가 보이지 않는다. 제스처를 취소하면 다시 RESUMED가 돼 보인다.
 */
@Composable
fun MapViewLifecycleEffect(mapView: MapView) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val dispose =
            bindMapViewLifecycle(
                lifecycle,
                onResume = {
                    showMapSurface(mapView, mapView.surfaceView, shown = true)
                    mapView.resume()
                },
                onPause = {
                    mapView.pause()
                    showMapSurface(mapView, mapView.surfaceView, shown = false)
                },
                onFinish = mapView::finish,
            )
        onDispose { dispose() }
    }
}

/** 지도 틀과 그 안 SurfaceView를 함께 보이거나 숨긴다. SurfaceView는 부모가 INVISIBLE이어도 surface가 남을 수 있어 둘 다 바꾼다. */
internal fun showMapSurface(
    container: View,
    surface: View?,
    shown: Boolean,
) {
    val visibility = if (shown) View.VISIBLE else View.INVISIBLE
    container.visibility = visibility
    surface?.visibility = visibility
}
