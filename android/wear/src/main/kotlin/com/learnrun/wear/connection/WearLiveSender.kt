package com.learnrun.wear.connection

import com.learnrun.core.data.watch.WatchLatencyTrace
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.wear.sensor.WearSensorSample
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * 측정 중인 run의 센서 샘플을 순서 번호를 붙여 phone에 보낸다(013 T017, data-model 4절).
 *
 * - seq는 run마다 0부터 늘어나고 phone은 같은 `(runId, seq)`를 한 번만 반영한다. 프로세스가 다시 떠서 같은 run을
 *   이어 보내면 보관·ACK한 seq 다음부터 센다([WearRetrySender.nextSeq]). 0부터 다시 세면 phone이 중복으로 버린다.
 * - 시각은 워치 단조 시각 그대로 보내고 보정은 phone이 한다.
 * - 받은 샘플은 바로 버퍼에 남기고([WearRetrySender.store]) 보내기는 따로 이어 간다. 보내기가 느리거나 중간에 멈춰도
 *   버퍼에 남은 packet은 재전송이 보낸다. 보내기가 실패해도(연결 끊김) 측정을 멈추지 않는다.
 * - 보내기를 마친 packet마다 [trace]에 송신 시점을 남긴다(실기기 지연 측정, T052). 표본을 받아 seq를 붙인 시점도 남겨
 *   Health Services가 늦게 넘긴 것인지 보내기 줄이 막힌 것인지 가른다(S15P31E104-429).
 * - [samples]가 끝나면 남은 packet을 다 보낸 뒤 돌아온다.
 */
class WearLiveSender(
    private val sender: WearRetrySender,
    private val trace: WatchLatencyTrace = WatchLatencyTrace.None,
) {
    suspend fun stream(
        runId: RunId,
        samples: Flow<WearSensorSample>,
    ) = coroutineScope {
        val pending = Channel<WatchLivePacket>(Channel.UNLIMITED)
        launch {
            for (packet in pending) {
                sender.transmit(packet)
                trace.sent(runId, packet.seq, packet.watchElapsedRealtimeNanos)
                if (packet.cadenceSpm !=
                    null
                ) {
                    trace.cadencePacket(runId, packet.seq, packet.watchElapsedRealtimeNanos, "watch_send_complete")
                }
            }
        }
        var seq = sender.nextSeq(runId)
        try {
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
                trace.collected(runId, packet.seq, packet.watchElapsedRealtimeNanos, heartRate = packet.heartRateBpm != null)
                sender.store(packet)
                pending.send(packet)
            }
        } finally {
            pending.close()
        }
    }
}
