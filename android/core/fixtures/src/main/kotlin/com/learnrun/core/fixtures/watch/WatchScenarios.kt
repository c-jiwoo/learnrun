package com.learnrun.core.fixtures.watch

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchStatus
import com.learnrun.core.fixtures.tracking.TrackReplaySource
import java.time.Instant
import java.util.UUID

/** 013 테스트가 실제 워치 없이 쓰는 공통 표본. */
object WatchScenarios {
    // Asia/Seoul 15:00. 10분 뒤는 같은 날, 하루 뒤는 다른 날이다.
    val STARTED_AT: Instant = TrackReplaySource.DEFAULT_START
    val RUN_ID: RunId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000013"))
    val OTHER_RUN_ID: RunId = Id(UUID.fromString("0a6b1d4e-2f8c-4e71-8c55-3b9d00000113"))
    val DELETION_ID: Id = Id(UUID.fromString("5d1e7a20-3c4b-4f6a-9e8d-7c6b00000013"))
    const val NODE_ID = "galaxy-watch-node-1"

    // 설치·권한 허용까지 차례로 거치는 연결 흐름.
    val CONNECT_FLOW = listOf(WatchStatus.NOT_PAIRED, WatchStatus.NO_PERMISSION, WatchStatus.CONNECTED)

    // 측정 권한을 거절해 연결되지 않는 흐름.
    val PERMISSION_DENIED_FLOW = listOf(WatchStatus.NOT_PAIRED, WatchStatus.NO_PERMISSION)

    // 연결된 워치가 끊겼다가 돌아오는 흐름.
    val DISCONNECT_FLOW = listOf(WatchStatus.CONNECTED, WatchStatus.DISCONNECTED, WatchStatus.CONNECTED)

    // 3분 단절 표본의 끊긴 시간(spec US3 Independent Test).
    const val DISCONNECT_SECONDS = 180L

    /** 1초 간격으로 seq가 [fromSeq]부터 늘어나는 정상 live packet. */
    fun livePackets(
        runId: RunId,
        count: Int,
        fromSeq: Long = 0,
        startNanos: Long = 0,
    ): List<WatchLivePacket> =
        List(count) { index ->
            val seq = fromSeq + index
            WatchLivePacket(
                runId = runId,
                seq = seq,
                watchElapsedRealtimeNanos = startNanos + index * NANOS_PER_SECOND,
                cadenceSpm = 165.0,
                heartRateBpm = 140 + (seq % 10).toInt(),
                trusted = true,
            )
        }

    private const val NANOS_PER_SECOND = 1_000_000_000L
}
