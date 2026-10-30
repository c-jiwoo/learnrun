package com.learnrun.wear.sensor

import androidx.health.services.client.data.BatchingMode
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseCapabilities
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 실제 SDK config는 Bundle.EMPTY를 사용하므로 Android 환경에서 검사한다. 센서는 시작하지 않는다. */
@RunWith(AndroidJUnit4::class)
class ExerciseConfigurationTest {
    @Test
    fun companionRequestsSupportedHeartRateBatching() =
        runBlocking {
            val config = exerciseConfig(false) { ExerciseCapabilities(emptyMap(), setOf(BatchingMode.HEART_RATE_5_SECONDS)) }
            assertEquals(setOf(BatchingMode.HEART_RATE_5_SECONDS), config.batchingModeOverrides)
            assertEquals(setOf(DataType.HEART_RATE_BPM, DataType.STEPS_PER_MINUTE), config.dataTypes)
            assertFalse(config.isGpsEnabled)
            assertFalse(config.isAutoPauseAndResumeEnabled)
        }

    @Test
    fun unsupportedAndFailedQueryKeepNormalCompanionMeasurement() =
        runBlocking {
            val unsupported = exerciseConfig(false) { ExerciseCapabilities(emptyMap(), emptySet()) }
            val failed = exerciseConfig(false) { throw IllegalStateException("capabilities unavailable") }
            for (config in listOf(unsupported, failed)) {
                assertTrue(config.batchingModeOverrides.isEmpty())
                assertEquals(setOf(DataType.HEART_RATE_BPM, DataType.STEPS_PER_MINUTE), config.dataTypes)
                assertFalse(config.isGpsEnabled)
            }
        }

    @Test
    fun standaloneKeepsNormalBatchingAndGpsWithoutQueryingCapabilities() =
        runBlocking {
            val config = exerciseConfig(true) { error("Standalone must not query batching support") }
            assertTrue(config.batchingModeOverrides.isEmpty())
            assertEquals(setOf(DataType.HEART_RATE_BPM, DataType.STEPS_PER_MINUTE, DataType.LOCATION, DataType.SPEED), config.dataTypes)
            assertTrue(config.isGpsEnabled)
            assertFalse(config.isAutoPauseAndResumeEnabled)
        }
}
