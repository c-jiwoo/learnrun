package com.learnrun.wear.sensor

import androidx.health.services.client.data.BatchingMode
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseCapabilities
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseType
import kotlinx.coroutines.CancellationException

/** 휴대폰+워치 측정 구성. 심박 배치 주기 단축을 요청한다. 5초는 목표이며 케이던스 주기는 바꾸지 않는다. */
internal suspend fun exerciseConfig(capabilities: suspend () -> ExerciseCapabilities): ExerciseConfig =
    exerciseConfig(batchingOverrides(capabilities))

/** 요청할 배치 주기 단축. 기기가 지원하는 것만 고른다. */
internal suspend fun batchingOverrides(capabilities: suspend () -> ExerciseCapabilities): Set<BatchingMode> =
    try {
        capabilities().supportedBatchingModeOverrides.intersect(setOf(BatchingMode.HEART_RATE_5_SECONDS))
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        // 구형 Health Services·조회 실패에서도 기존 측정 구성을 유지한다.
        emptySet()
    }

/** 위치는 휴대폰이 재므로 GPS를 켜지 않는다. */
internal fun exerciseConfig(overrides: Set<BatchingMode>): ExerciseConfig =
    ExerciseConfig
        .builder(ExerciseType.RUNNING)
        .setDataTypes(setOf(DataType.HEART_RATE_BPM, DataType.STEPS_PER_MINUTE))
        .setIsAutoPauseAndResumeEnabled(false)
        .setIsGpsEnabled(false)
        .setBatchingModeOverrides(overrides)
        .build()
