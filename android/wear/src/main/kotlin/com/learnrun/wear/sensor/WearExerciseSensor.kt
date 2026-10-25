package com.learnrun.wear.sensor

import android.content.Context
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.HeartRateAccuracy
import androidx.health.services.client.data.SampleDataPoint
import androidx.health.services.client.endExercise
import androidx.health.services.client.pauseExercise
import androidx.health.services.client.resumeExercise
import androidx.health.services.client.startExercise
import com.learnrun.core.domain.watch.HeartRatePolicy
import com.learnrun.wear.connection.WearMeasurement
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlin.math.roundToInt

/** 워치가 잰 값 하나. 시각은 워치 부팅 기준 단조 시각(ns)이고 phone 보정 전 값이다. */
data class WearSensorSample(
    val elapsedRealtimeNanos: Long,
    val heartRateBpm: Int?,
    val cadenceSpm: Double?,
    val trusted: Boolean,
)

/**
 * Health Services 운동 세션으로 심박·케이던스를 받는다(013 T015, research 6절).
 *
 * - PHONE_WATCH에서는 위치를 phone이 재므로 GPS를 켜지 않는다. 자동 일시정지도 phone 명령을 따른다.
 * - 심박과 케이던스는 서로 다른 시각에 들어오므로 데이터 포인트마다 샘플 하나를 낸다. 없는 값은 null이다.
 * - 센서가 신뢰 불가·접촉 없음으로 표시했거나 30~230bpm 밖이면 지우지 않고 trusted=false로 둔다(FR-013).
 * - 시작·일시정지·재개·종료는 phone 명령을 받은 router가 부른다.
 */
class WearExerciseSensor(
    context: Context,
) : WearMeasurement {
    private val client = HealthServices.getClient(context.applicationContext).exerciseClient

    private val updates = MutableSharedFlow<WearSensorSample>(extraBufferCapacity = SAMPLE_BUFFER)

    private val callback =
        object : ExerciseUpdateCallback {
            override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
                toSamples(update).forEach { updates.tryEmit(it) }
            }

            override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit

            override fun onRegistered() = Unit

            override fun onRegistrationFailed(throwable: Throwable) = Unit

            override fun onAvailabilityChanged(
                dataType: DataType<*, *>,
                availability: Availability,
            ) = Unit
        }

    /**
     * 측정 중 샘플. 콜백은 [start]가 세션보다 먼저 등록하므로 첫 업데이트를 놓치지 않는다.
     * 구독자가 잠깐 늦어도 [SAMPLE_BUFFER]개까지는 버퍼에 남는다. 구독은 [start]보다 먼저 해야 한다.
     */
    fun samples(): Flow<WearSensorSample> = updates.asSharedFlow()

    override suspend fun start() {
        client.setUpdateCallback(callback)
        try {
            client.startExercise(CONFIG)
        } catch (e: Exception) {
            // 시작하지 못하면 콜백을 남겨 두지 않는다. 실패는 router가 REJECTED로 phone에 알린다.
            client.clearUpdateCallbackAsync(callback)
            throw e
        }
    }

    override suspend fun pause() {
        client.pauseExercise()
    }

    override suspend fun resume() {
        client.resumeExercise()
    }

    override suspend fun end() {
        try {
            client.endExercise()
        } finally {
            client.clearUpdateCallbackAsync(callback)
        }
    }

    private companion object {
        const val SAMPLE_BUFFER = 256

        val CONFIG: ExerciseConfig =
            ExerciseConfig
                .builder(ExerciseType.RUNNING)
                .setDataTypes(setOf(DataType.HEART_RATE_BPM, DataType.STEPS_PER_MINUTE))
                .setIsAutoPauseAndResumeEnabled(false)
                .setIsGpsEnabled(false)
                .build()

        val UNTRUSTED_STATUS =
            setOf(HeartRateAccuracy.SensorStatus.UNRELIABLE, HeartRateAccuracy.SensorStatus.NO_CONTACT)

        fun toSamples(update: ExerciseUpdate): List<WearSensorSample> {
            val heartRates =
                update.latestMetrics.getData(DataType.HEART_RATE_BPM).map { point ->
                    val bpm = point.value.roundToInt()
                    val sensorTrusted = (point.accuracy as? HeartRateAccuracy)?.sensorStatus !in UNTRUSTED_STATUS
                    WearSensorSample(point.nanos(), bpm, null, HeartRatePolicy.isTrusted(bpm, sensorTrusted))
                }
            val cadences =
                update.latestMetrics.getData(DataType.STEPS_PER_MINUTE).map { point ->
                    WearSensorSample(point.nanos(), null, point.value.toDouble(), trusted = true)
                }
            return (heartRates + cadences).sortedBy { it.elapsedRealtimeNanos }
        }

        fun SampleDataPoint<*>.nanos(): Long = timeDurationFromBoot.toNanos()
    }
}
