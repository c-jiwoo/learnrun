package com.learnrun.core.map

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize

/**
 * 지도가 pause될 때 지도 자리에 까는 덮개(S15P31E104-650).
 *
 * 지도는 SurfaceView라 화면 전환 페이드(Compose alpha)를 따르지 않는다. 그래서 pause할 때 SurfaceView의 마지막 그림을 떠서
 * Compose가 그리는 그림으로 같은 자리에 깔고 지도 틀을 숨긴다. 덮개는 화면과 같이 그려지므로 페이드를 그대로 따라 사라진다.
 * 그림을 못 뜨면 [snapshot] 없이 바탕색 덮개만 깐다. 덮개를 깔기 전에 resume되면 늦게 온 그림은 버린다.
 */
@Stable
class MapPauseCover internal constructor() {
    /** 덮개를 깔았는지. 참이면 지도 틀은 숨겨져 있다. */
    var shown by mutableStateOf(false)
        private set

    /** 덮개로 그릴 지도 마지막 그림. 못 떴으면 null이고 바탕색만 그린다. */
    var snapshot by mutableStateOf<ImageBitmap?>(null)
        private set

    private var request = 0

    /** pause가 시작됐다. 돌려준 번호로 [cover]를 불러야 덮개가 깔린다. */
    internal fun pause(): Int = ++request

    /** [token] 요청이 아직 유효하면 덮개를 깔고 참을 돌려준다. 그 사이 resume됐거나 이미 깔았으면 거짓이다. */
    internal fun cover(
        token: Int,
        image: ImageBitmap?,
    ): Boolean {
        if (token != request || shown) return false
        snapshot = image
        shown = true
        return true
    }

    /** [token]이 아직 마지막 pause 요청인지(그 뒤 resume·새 pause가 없었는지). */
    internal fun isCurrent(token: Int): Boolean = token == request

    /** resume했다. 덮개를 걷고 진행 중인 요청을 무효로 만든다. */
    internal fun resume() {
        request++
        shown = false
        snapshot = null
    }
}

/** [cover]가 깔려 있으면 지도 위에 마지막 그림(없으면 [placeholder] 색)을 그린다. 지도 `AndroidView`의 modifier에 붙인다. */
fun Modifier.mapPauseCover(
    cover: MapPauseCover,
    placeholder: Color,
): Modifier =
    drawWithContent {
        drawContent()
        if (cover.shown) {
            val image = cover.snapshot
            if (image == null) {
                drawRect(placeholder)
            } else {
                drawImage(
                    image,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(image.width, image.height),
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                )
            }
        }
    }

/**
 * 지도 pause·resume 순서를 맡는다. [MapViewLifecycleEffect]가 실제 MapView로, 테스트가 가짜 캡처로 쓴다.
 *
 * pause: 그림 뜨기를 시작하고, 끝나면(성공·실패·시간 초과 모두) 같은 콜백 안에서 덮개를 깔고 [container]를 숨긴 뒤 지도를 pause한다.
 * 지도를 먼저 pause하지 않아 마지막 그림이 pause 처리와 엇갈리지 않는다. 덮개를 까는 시점은 늦추지 않는다.
 * resume: 덮개를 걷고 [container]를 다시 보인 뒤, 지도가 pause된 상태면 resume한다. 그림이 오기 전에 resume되면
 * 지도는 pause되지 않은 채라 다시 resume하지 않고, 늦게 온 그림은 recycle한다.
 */
internal class MapPauseController(
    private val cover: MapPauseCover,
    private val container: View,
    private val capture: (onDone: (Bitmap?) -> Unit) -> Unit,
    private val pauseMap: () -> Unit,
    private val resumeMap: () -> Unit,
) {
    private var mapResumed = false
    private var disposed = false

    fun onResume() {
        cover.resume()
        container.visibility = View.VISIBLE
        if (!mapResumed) {
            mapResumed = true
            resumeMap()
        }
    }

    fun onPause() {
        val token = cover.pause()
        capture { bitmap ->
            if (disposed || !cover.isCurrent(token)) {
                // resume·새 pause·해제로 버려진 그림. 한 번도 그리지 않았으니 바로 recycle한다.
                bitmap?.recycle()
                return@capture
            }
            if (cover.cover(token, bitmap?.asImageBitmap())) container.visibility = View.INVISIBLE
            if (mapResumed) {
                mapResumed = false
                pauseMap()
            }
        }
    }

    /** 화면을 떠나 지도를 finish하기 전에 부른다. 이후 도착한 그림은 버린다. */
    fun dispose() {
        disposed = true
    }
}

/**
 * [surface]의 지금 그림을 떠서 [onDone]에 넘긴다. 실패하거나 [CAPTURE_TIMEOUT_MILLIS] 안에 끝나지 않으면 null을 넘긴다.
 * [onDone]은 main 스레드에서 한 번만 불린다. 덮개가 지도보다 1~2프레임 넘게 늦지 않게 기다리는 시간을 짧게 둔다.
 * 시간 초과 뒤 도착했거나 실패한 그림은 여기서 recycle한다.
 */
internal fun captureMapSurface(
    surface: SurfaceView?,
    onDone: (Bitmap?) -> Unit,
) {
    val holderSurface = surface?.holder?.surface
    if (surface == null || surface.width <= 0 || surface.height <= 0 || holderSurface?.isValid != true) {
        onDone(null)
        return
    }
    val handler = Handler(Looper.getMainLooper())
    var done = false
    val timeout =
        Runnable {
            if (!done) {
                done = true
                onDone(null)
            }
        }
    handler.postDelayed(timeout, CAPTURE_TIMEOUT_MILLIS)
    val bitmap = Bitmap.createBitmap(surface.width, surface.height, Bitmap.Config.ARGB_8888)
    val onCopied = { result: Int ->
        handler.removeCallbacks(timeout)
        if (done || result != PixelCopy.SUCCESS) {
            bitmap.recycle()
            if (!done) {
                done = true
                onDone(null)
            }
        } else {
            done = true
            onDone(bitmap)
        }
    }
    runCatching { PixelCopy.request(surface, bitmap, { result -> onCopied(result) }, handler) }
        .onFailure { onCopied(PixelCopy.ERROR_UNKNOWN) }
}

/** 지도 그림을 기다리는 최대 시간. 약 2프레임이다. */
internal const val CAPTURE_TIMEOUT_MILLIS = 32L
