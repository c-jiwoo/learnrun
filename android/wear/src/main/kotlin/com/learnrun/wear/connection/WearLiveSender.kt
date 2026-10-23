package com.learnrun.wear.connection

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.wear.sensor.WearSensorSample
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

/**
 * 측정 중인 run의 센서 샘플을 순서 번호를 붙여 phone에 보낸다(013 T017, data-model 4절).
 *
 * - seq는 run마다 0부터 늘어나고 phone은 같은 `(runId, seq)`를 한 번만 반영한다.
 * - 시각은 워치 단조 시각 그대로 보내고 보정은 phone이 한다.
 * - 보내기가 실패해도(연결 끊김) 측정을 멈추지 않는다. 끊긴 동안의 재전송 버퍼는 US3에서 붙인다.
 */
class WearLiveSender(
    private val outbox: WearPhoneOutbox,
) {
    suspend fun stream(
        runId: RunId,
        samples: Flow<WearSensorSample>,
    ) {
        var seq = 0L
        samples.collect { sample ->
            val packet =
                WatchLivePacket(
                    runId = runId,
                    seq = seq++,
                    watchElapsedRealtimeNanos = sample.elapsedRealtimeNanos,
                    cadenceSpm = sample.cadenceSpm,
                    heartRateBpm = sample.heartRateBpm,
                    trusted = sample.trusted,
                )
            try {
                outbox.send(packet)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Unit
            }
        }
    }
}
