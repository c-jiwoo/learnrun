package com.learnrun.core.simulator.random

import java.security.MessageDigest
import kotlin.math.sqrt

/**
 * simulator-1 GPS 오차 난수(scenario-format 생성 규약). 상태 없는 SHA-256 counter라 같은 (seed, index)면 언제나 같은 값이고,
 * 앞선 샘플이 누락됐는지·배속·웹 연결 여부가 다음 값에 영향을 주지 않는다. 보안 용도로 쓰지 않는다.
 */
object DeterministicNoise {
    const val GPS_CHANNEL = "gps"
    private const val TWO_POW_32 = 4_294_967_296.0
    private val SQRT_2 = sqrt(2.0)

    /** UTF-8 `seed|channel|index|component` digest 앞 32bit(unsigned big-endian) / 2^32. [0, 1) 범위다. */
    fun unit(
        seed: Long,
        channel: String,
        index: Long,
        component: String,
    ): Double {
        val digest = MessageDigest.getInstance("SHA-256").digest("$seed|$channel|$index|$component".toByteArray(Charsets.UTF_8))
        val high =
            ((digest[0].toLong() and 0xFF) shl 24) or
                ((digest[1].toLong() and 0xFF) shl 16) or
                ((digest[2].toLong() and 0xFF) shl 8) or
                (digest[3].toLong() and 0xFF)
        return high / TWO_POW_32
    }

    /** 동·북 방향 오차(m). 각 성분이 (2u−1)×error/√2라 반경이 [errorMeters]를 넘지 않는다. */
    fun gpsOffsetMeters(
        seed: Long,
        sampleIndex: Long,
        errorMeters: Double,
    ): Offset {
        if (errorMeters == 0.0) return Offset.ZERO
        val scale = errorMeters / SQRT_2
        return Offset(
            eastMeters = (2 * unit(seed, GPS_CHANNEL, sampleIndex, "east") - 1) * scale,
            northMeters = (2 * unit(seed, GPS_CHANNEL, sampleIndex, "north") - 1) * scale,
        )
    }

    data class Offset(
        val eastMeters: Double,
        val northMeters: Double,
    ) {
        companion object {
            val ZERO = Offset(0.0, 0.0)
        }
    }
}
