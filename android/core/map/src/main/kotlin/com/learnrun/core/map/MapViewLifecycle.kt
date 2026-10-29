package com.learnrun.core.map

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

/** 화면 생명주기에 [mapView]를 묶는다. composition을 떠나면 observer를 지우고 지도를 finish한다. */
@Composable
fun MapViewLifecycleEffect(mapView: MapView) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val dispose = bindMapViewLifecycle(lifecycle, mapView::resume, mapView::pause, mapView::finish)
        onDispose { dispose() }
    }
}
