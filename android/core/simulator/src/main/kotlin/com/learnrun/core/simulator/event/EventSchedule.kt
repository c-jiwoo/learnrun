package com.learnrun.core.simulator.event

import com.learnrun.core.simulator.scenario.BatteryTarget
import com.learnrun.core.simulator.scenario.EventPayload
import com.learnrun.core.simulator.scenario.ScheduledEvent
import java.util.PriorityQueue

/**
 * 예약 이벤트를 가상 시각 순서로 꺼내고 입력 소스 상태(GPS 끊김, 워치 연결·측정·배터리, 휴대폰 배터리)를 관리한다(data-model 5절).
 *
 * 같은 시각에는 지속 구간 만료를 먼저, 그다음 새 이벤트를 (atMs, order) 순서로 처리한다.
 * 끊김은 활성 outageId 집합이라 겹친 구간이 모두 끝나야 복구된다. 워치 연결 끊김은 측정을 이어 가고, 워치 배터리 0은 측정을 멈춘다.
 * 실시간 조작은 [add]로 같은 규칙에 넣는다.
 */
class EventSchedule(
    events: List<ScheduledEvent>,
    initialPhoneBatteryPercent: Int = 100,
    initialWatchBatteryPercent: Int = 100,
) {
    enum class Kind { STARTED, EXPIRED, ENDED }

    /** 처리한 일 하나. 로그와 러너·앱 명령 전달에 쓴다. */
    data class Occurrence(
        val atMs: Long,
        val kind: Kind,
        val event: ScheduledEvent,
    )

    private class Expiry(
        val atMs: Long,
        val sequence: Long,
        val event: ScheduledEvent,
    )

    private class BatteryEntry(
        val sequence: Long,
        val percent: Int,
        val eventId: String?,
    )

    private val pending =
        PriorityQueue<Pair<Long, ScheduledEvent>>(
            compareBy<Pair<Long, ScheduledEvent>> {
                it.second.atMs
            }.thenBy { it.second.order }.thenBy { it.first },
        )
    private val expiries = PriorityQueue<Expiry>(compareBy<Expiry> { it.atMs }.thenBy { it.sequence })
    private var sequence = 0L

    private val gpsOutages = linkedSetOf<String>()
    private val watchDisconnects = linkedSetOf<String>()

    // 대상별 활성 배터리 값. 마지막에 시작한 값이 이긴다. 지속 시간 없는 값은 앞선 영구 값을 대신한다.
    private val batteries =
        mapOf(
            BatteryTarget.PHONE to mutableListOf(BatteryEntry(-1, initialPhoneBatteryPercent, null)),
            BatteryTarget.WATCH to mutableListOf(BatteryEntry(-1, initialWatchBatteryPercent, null)),
        )

    var nowMs: Long = 0
        private set

    init {
        events.forEach { add(it) }
    }

    /** 이벤트를 예약한다. 지난 시각은 거절한다. */
    fun add(event: ScheduledEvent) {
        require(event.atMs >= nowMs) { "지난 시각(${event.atMs} < $nowMs) 이벤트는 넣을 수 없다" }
        pending.add(sequence++ to event)
    }

    /** [targetMs]까지의 만료·이벤트를 순서대로 처리한다. */
    fun advanceTo(targetMs: Long): List<Occurrence> {
        require(targetMs >= nowMs) { "가상 시간은 되돌릴 수 없다" }
        val out = mutableListOf<Occurrence>()
        while (true) {
            val nextExpiry = expiries.peek()?.atMs
            val nextStart = pending.peek()?.second?.atMs
            val at = listOfNotNull(nextExpiry, nextStart).minOrNull() ?: break
            if (at > targetMs) break
            nowMs = at
            while (expiries.peek()?.atMs == at) expire(expiries.poll(), out)
            while (pending.peek()?.second?.atMs == at) start(pending.poll().second, out)
        }
        nowMs = targetMs
        return out
    }

    val state: SourceState
        get() =
            SourceState(
                gpsOutages = gpsOutages.toSet(),
                watchDisconnects = watchDisconnects.toSet(),
                phoneBatteryPercent = batteries.getValue(BatteryTarget.PHONE).last().percent,
                watchBatteryPercent = batteries.getValue(BatteryTarget.WATCH).last().percent,
            )

    private fun start(
        event: ScheduledEvent,
        out: MutableList<Occurrence>,
    ) {
        when (val payload = event.payload) {
            is EventPayload.GpsOutage -> {
                gpsOutages += payload.outageId
            }

            is EventPayload.WatchDisconnect -> {
                watchDisconnects += payload.outageId
            }

            is EventPayload.OutageEnd -> {
                // 지정한 끊김만 조기 종료한다. 다른 활성 구간은 유지한다.
                gpsOutages -= payload.outageId
                watchDisconnects -= payload.outageId
            }

            is EventPayload.Battery -> {
                val entries = batteries.getValue(payload.target)
                val entry = BatteryEntry(sequence++, payload.percent, event.eventId.takeIf { event.durationMs != null })
                if (event.durationMs == null) entries.removeAll { it.eventId == null }
                entries += entry
            }

            else -> {
                Unit
            }
        }
        out += Occurrence(nowMs, Kind.STARTED, event)
        event.endAtMs?.let { expiries.add(Expiry(it, sequence++, event)) }
    }

    private fun expire(
        expiry: Expiry,
        out: MutableList<Occurrence>,
    ) {
        val event = expiry.event
        val active =
            when (val payload = event.payload) {
                is EventPayload.GpsOutage -> gpsOutages.remove(payload.outageId)
                is EventPayload.WatchDisconnect -> watchDisconnects.remove(payload.outageId)
                is EventPayload.Battery -> batteries.getValue(payload.target).removeAll { it.eventId == event.eventId }
                else -> true
            }
        // OUTAGE_END로 이미 끝난 구간은 만료를 다시 알리지 않는다.
        if (active) out += Occurrence(nowMs, Kind.EXPIRED, event)
    }
}

data class SourceState(
    /** 활성 GPS 끊김 구간. 비어 있어야 fix를 낸다. */
    val gpsOutages: Set<String>,
    /** 활성 워치 연결 끊김 구간. 끊긴 동안 측정은 계속하고 값은 쌓아 둔다. */
    val watchDisconnects: Set<String>,
    val phoneBatteryPercent: Int,
    val watchBatteryPercent: Int,
) {
    val gpsAvailable: Boolean get() = gpsOutages.isEmpty()
    val watchConnected: Boolean get() = watchDisconnects.isEmpty()

    /** 방전되면 측정을 멈춘다. 연결 끊김만으로는 멈추지 않는다. */
    val watchMeasuring: Boolean get() = watchBatteryPercent > 0
}
