package com.learnrun.wear.sensor

import androidx.health.services.client.data.BatchingMode
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseCapabilities
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseType
import kotlinx.coroutines.CancellationException

/** PHONE_WATCH만 심박 배치 주기 단축을 요청한다. 5초는 목표이며 케이던스 주기는 바꾸지 않는다. */
internal suspend fun exerciseConfig(
    standalone: Boolean,
    capabilities: suspend () -> ExerciseCapabilities,
): ExerciseConfig = exerciseConfig(standalone, batchingOverrides(standalone, capabilities))

/** 요청할 배치 주기 단축. 기기가 지원하는 것만 고르고 WATCH 단독은 기본 배치를 쓴다. */
internal suspend fun batchingOverrides(
    standalone: Boolean,
    capabilities: suspend () -> ExerciseCapabilities,
): Set<BatchingMode> =
    if (standalone) {
        emptySet()
    } else {
        try {
            capabilities().supportedBatchingModeOverrides.intersect(setOf(BatchingMode.HEART_RATE_5_SECONDS))
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // 구형 Health Services·조회 실패에서도 기존 측정 구성을 유지한다.
            emptySet()
        }
    }

internal fun exerciseConfig(
    standalone: Boolean,
    overrides: Set<BatchingMode>,
): ExerciseConfig {
    val dataTypes =
        if (standalone) {
            setOf(DataType.HEART_RATE_BPM, DataType.STEPS_PER_MINUTE, DataType.LOCATION, DataType.SPEED)
        } else {
            setOf(DataType.HEART_RATE_BPM, DataType.STEPS_PER_MINUTE)
        }
    return ExerciseConfig
        .builder(ExerciseType.RUNNING)
        .setDataTypes(dataTypes)
        .setIsAutoPauseAndResumeEnabled(false)
        .setIsGpsEnabled(standalone)
        .setBatchingModeOverrides(overrides)
        .build()
}
