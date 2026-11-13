package com.learnrun.feature.foundation.account

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.max
import kotlin.math.min

/**
 * 고른 사진을 서버에 올릴 프로필 사진으로 바꾼다(019 FR-019, research R12). 가운데를 정사각형으로 자르고 512px로 줄인 JPEG다.
 * HEIC·세로로 긴 사진·10MB 넘는 사진도 기기에서 줄여 올린다(spec Edge Cases). 512KB를 넘으면 화질을 낮춰 다시 줄인다.
 * 화면 크기가 아니라 저장 크기라 디자인 토큰을 쓰지 않는다.
 */
internal object AvatarImageEncoder {
    const val SIZE_PX = 512
    const val MAX_BYTES = 512 * 1024
    private const val START_QUALITY = 85
    private const val MIN_QUALITY = 45
    private const val QUALITY_STEP = 10

    /** 열 수 없는 사진이면 null이다. 메인 스레드에서 부르지 않는다. */
    fun encode(
        context: Context,
        uri: Uri,
    ): ByteArray? {
        val decoded =
            try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    // 짧은 변이 512px 아래로 내려가지 않는 만큼만 줄여 읽는다.
                    val shortSide = min(info.size.width, info.size.height)
                    decoder.setTargetSampleSize(max(1, shortSide / SIZE_PX))
                }
            } catch (_: IOException) {
                return null
            } catch (_: IllegalArgumentException) {
                return null
            }
        return square(decoded)?.let(::compress)
    }

    /** 가운데 정사각형을 잘라 [SIZE_PX] 이하로 맞춘다. */
    fun square(bitmap: Bitmap): Bitmap? {
        val side = min(bitmap.width, bitmap.height)
        if (side <= 0) return null
        val cropped = Bitmap.createBitmap(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side)
        val target = min(side, SIZE_PX)
        return if (target == side) cropped else Bitmap.createScaledBitmap(cropped, target, target, true)
    }

    fun compress(bitmap: Bitmap): ByteArray? {
        var quality = START_QUALITY
        while (quality >= MIN_QUALITY) {
            val bytes =
                ByteArrayOutputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
                    out.toByteArray()
                }
            if (bytes.size <= MAX_BYTES) return bytes
            quality -= QUALITY_STEP
        }
        return null
    }
}
