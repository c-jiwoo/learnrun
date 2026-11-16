package com.learnrun.core.map

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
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
 * [surface]의 지금 그림을 떠서 [onDone]에 넘긴다. 실패하거나 [CAPTURE_TIMEOUT_MILLIS] 안에 끝나지 않으면 null을 넘긴다.
 * [onDone]은 main 스레드에서 한 번만 불린다. 덮개가 지도보다 1~2프레임 넘게 늦지 않게 기다리는 시간을 짧게 둔다.
 */
internal fun captureMapSurface(
    surface: SurfaceView?,
    onDone: (ImageBitmap?) -> Unit,
) {
    val handler = Handler(Looper.getMainLooper())
    var done = false
    val finish = { image: ImageBitmap? ->
        if (!done) {
            done = true
            onDone(image)
        }
    }
    val holderSurface = surface?.holder?.surface
    if (surface == null || surface.width <= 0 || surface.height <= 0 || holderSurface?.isValid != true) {
        finish(null)
        return
    }
    handler.postDelayed({ finish(null) }, CAPTURE_TIMEOUT_MILLIS)
    val bitmap = Bitmap.createBitmap(surface.width, surface.height, Bitmap.Config.ARGB_8888)
    runCatching {
        PixelCopy.request(surface, bitmap, { result ->
            finish(if (result == PixelCopy.SUCCESS) bitmap.asImageBitmap() else null)
        }, handler)
    }.onFailure { finish(null) }
}

/** 지도 그림을 기다리는 최대 시간. 약 2프레임이다. */
internal const val CAPTURE_TIMEOUT_MILLIS = 32L
