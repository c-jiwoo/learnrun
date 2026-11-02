package com.learnrun.wear.connection

import com.learnrun.core.data.watch.WatchLatencyTrace
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.wear.sensor.WearSensorSample
import kotlinx.coroutines.flow.Flow

/**
 * 측정 중인 run의 센서 샘플을 순서 번호를 붙여 phone에 보낸다(013 T017, data-model 4절).
 *
 * - seq는 run마다 0부터 늘어나고 phone은 같은 `(runId, seq)`를 한 번만 반영한다. 프로세스가 다시 떠서 같은 run을
 *   이어 보내면 보관·ACK한 seq 다음부터 센다([WearRetrySender.nextSeq]). 0부터 다시 세면 phone이 중복으로 버린다.
 * - 시각은 워치 단조 시각 그대로 보내고 보정은 phone이 한다.
 * - 보관과 재전송은 [WearRetrySender]가 맡는다. 보내기가 실패해도(연결 끊김) 측정을 멈추지 않는다.
 * - 보내기를 마친 packet마다 [trace]에 송신 시점을 남긴다(실기기 지연 측정, T052).
 */
class WearLiveSender(
    private val sender: WearRetrySender,
    private val trace: WatchLatencyTrace = WatchLatencyTrace.None,
) {
    suspend fun stream(
        runId: RunId,
        samples: Flow<WearSensorSample>,
    ) {
        var seq = sender.nextSeq(runId)
        samples.collect { sample ->
            val packetSeq = seq++
            sender.send(
                WatchLivePacket(
                    runId = runId,
                    seq = packetSeq,
                    watchElapsedRealtimeNanos = sample.elapsedRealtimeNanos,
                    cadenceSpm = sample.cadenceSpm,
                    heartRateBpm = sample.heartRateBpm,
                    trusted = sample.trusted,
                ),
            )
            trace.sent(runId, packetSeq, sample.elapsedRealtimeNanos)
        }
    }
}
