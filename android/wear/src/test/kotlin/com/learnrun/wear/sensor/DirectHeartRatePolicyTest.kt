package com.learnrun.wear.sensor

import android.hardware.SensorManager
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 직접 심박 센서의 접촉 상태를 기존 신뢰 정책에 맞춰 변환하는지 검증한다. */
class DirectHeartRatePolicyTest {
    @Test
    fun `접촉 없음과 신뢰 불가는 정상 범위의 양수 심박도 신뢰하지 않는다`() {
        assertFalse(directHeartRateTrusted(120, SensorManager.SENSOR_STATUS_NO_CONTACT))
        assertFalse(directHeartRateTrusted(120, SensorManager.SENSOR_STATUS_UNRELIABLE))
    }

    @Test
    fun `낮은 정확도부터 정상 심박을 신뢰하되 심박 범위 검사도 유지한다`() {
        val accuracies =
            listOf(
                SensorManager.SENSOR_STATUS_ACCURACY_LOW,
                SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM,
                SensorManager.SENSOR_STATUS_ACCURACY_HIGH,
            )
        for (accuracy in accuracies) {
            assertTrue(directHeartRateTrusted(120, accuracy))
        }
        assertFalse(directHeartRateTrusted(231, SensorManager.SENSOR_STATUS_ACCURACY_HIGH))
    }
}
