package com.learnrun.core.data.watch

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.tracking.WatchLiveData
import com.learnrun.core.domain.tracking.WatchLiveSample
import com.learnrun.core.domain.watch.WatchClockSync
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchLiveReceiver
import com.learnrun.core.domain.watch.WatchMessage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.update

/** phone이 워치에서 받은 메시지. 실제 구현은 Data Layer 수신이고, 테스트는 대역을 쓴다. */
interface WatchMessageInbox {
    fun messages(): Flow<WatchMessage>

    /** 등록 없는 메모리 통로의 기본값이다. OS 통로는 재정의해 실제 등록 성공 후 알리고, 실패는 Flow 오류로 전달한다. */
    fun messages(onRegistered: () -> Unit): Flow<WatchMessage> = messages().onStart { onRegistered() }
}

/**
 * 006 [WatchLiveData]의 013 구현(contracts/watch-live.md 1절). PHONE_WATCH run만 샘플을 낸다.
 *
 * - 워치 측정을 시작할 때 session bridge가 [open]으로 run과 시각 보정값을 등록한다. 등록하지 않은 run은 아무것도 내지 않는다.
 * - 006이 [open]보다 먼저 구독해도 등록을 기다렸다가 낸다.
 * - 시작 확인이 없어 PHONE으로 바꾸거나 run이 끝나면 [close]로 닫는다. 그 뒤 Flow는 끝나고 늦은 packet은 버린다.
 * - 메시지 Flow가 실패해도(연결 끊김) 006 Flow를 실패로 끝내지 않는다. 닫힐 때까지 샘플만 오지 않는다.
 * - 처음 반영한 packet마다 [trace]에 수신 시점을 남긴다(실기기 지연 측정, T052). 중복 seq는 남기지 않는다.
 */
class WatchLiveDataSource(
    private val inbox: WatchMessageInbox,
    private val trace: WatchLatencyTrace = WatchLatencyTrace.None,
) : WatchLiveData {
    // 닫을 때 [open]을 바꾼 새 값을 넣어야 StateFlow가 같은 값으로 보지 않고 구독자에게 알린다.
    private data class Entry(
        val receiver: WatchLiveReceiver,
        val open: Boolean = true,
    )

    private val runs = MutableStateFlow<Map<RunId, Entry>>(emptyMap())

    fun open(
        runId: RunId,
        clock: WatchClockSync,
    ) {
        runs.update { it + (runId to Entry(WatchLiveReceiver(runId, clock))) }
        trace.opened(runId, clock)
    }

    fun close(runId: RunId) {
        runs.update { current ->
            val entry = current[runId] ?: return@update current
            entry.receiver.close()
            current + (runId to entry.copy(open = false))
        }
    }

    override fun samples(runId: RunId): Flow<WatchLiveSample> =
        flow {
            val entry = runs.map { it[runId] }.filterNotNull().first()
            val packets: Flow<Event> =
                inbox
                    .messages()
                    .catch { }
                    .filterIsInstance<WatchLivePacket>()
                    .map { Event.Packet(it) }
            val closed: Flow<Event> = runs.filter { it[runId]?.open == false }.map { Event.Closed }
            merge(packets, closed)
                .takeWhile { it is Event.Packet }
                .collect { event ->
                    val packet = (event as Event.Packet).packet
                    entry.receiver.receive(packet)?.let { sample ->
                        trace.received(runId, packet.seq, sample.elapsedRealtimeNanos)
                        if (sample.cadenceSpm != null) trace.cadencePacket(runId, packet.seq, sample.elapsedRealtimeNanos, "phone_receive")
                        emit(sample)
                    }
                }
        }

    private sealed interface Event {
        data class Packet(
            val packet: WatchLivePacket,
        ) : Event

        data object Closed : Event
    }
}
