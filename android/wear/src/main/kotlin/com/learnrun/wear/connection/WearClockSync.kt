package com.learnrun.wear.connection

import com.learnrun.core.domain.watch.WatchClockPing
import com.learnrun.core.domain.watch.WatchClockPong

/**
 * phone 시각 보정 요청에 워치 단조 시각으로 답한다(contracts/watch-live.md 3절).
 * 받은 시각과 보내는 시각을 따로 남겨 phone이 워치 처리 시간을 왕복 지연에서 뺄 수 있게 한다.
 */
class WearClockSync(
    private val elapsedRealtimeNanos: () -> Long,
) {
    fun respond(
        ping: WatchClockPing,
        receivedAtNanos: Long,
    ): WatchClockPong =
        WatchClockPong(
            phoneSentNanos = ping.phoneSentNanos,
            watchReceivedNanos = receivedAtNanos,
            watchSentNanos = elapsedRealtimeNanos(),
        )
}
