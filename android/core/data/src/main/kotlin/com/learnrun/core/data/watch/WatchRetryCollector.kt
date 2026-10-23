package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunCompleted
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.watch.HeartRateReading
import com.learnrun.core.domain.watch.WatchAckTracker
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.core.domain.watch.WatchProtocol
import com.learnrun.core.domain.watch.WatchSampleMerge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration

/**
 * 워치 packet에 누적 ACK를 보내고, 실시간 기록에 빠진 심박을 종료 기록에 워치 재전송 값으로 넣는다(013 US3, T051).
 *
 * - ACK: run별로 빠짐없이 받은 마지막 seq를 [ACK_EVERY]개마다 보내고, 그보다 적게 쌓이면 [ackDelay] 뒤 보낸다.
 *   이미 ACK한 packet이 다시 오면 워치가 ACK를 놓친 것이라 다시 보낸다. 보낸 값은 [WatchClockStore]에 남겨
 *   앱을 다시 띄워도 그 seq부터 이어 센다.
 * - 보충: 받은 심박 packet을 run별로 모았다가, 그 run이 이 기기에서 끝나거나 이미 끝난 run이면 [settleDelay] 뒤
 *   001 심박 보충 묶음으로 저장한다. 006이 실시간으로 남긴 값과 1초 안에 겹치는 값은 [WatchSampleMerge]가 거른다.
 *   시각은 측정을 시작할 때 남긴 [WatchClockAnchor]로 phone 시각에 맞춘다. 변환값이 없거나 PHONE_WATCH 기록이 아니면 버린다.
 * - 모은 packet은 메모리에만 둔다. 저장 전에 앱이 죽으면 그 구간은 Health Connect 보충([WatchBackfillCoordinator])이 맡는다.
 */
class WatchRetryCollector(
    private val inbox: WatchMessageInbox,
    private val outbox: WatchMessageOutbox,
    private val runs: RunRepository,
    private val completions: Flow<RunCompleted>,
    private val clocks: WatchClockStore,
    private val notifications: HeartRateBackfillNotifications?,
    private val scope: CoroutineScope,
    private val ackDelay: Duration = ACK_DELAY,
    private val settleDelay: Duration = SETTLE_DELAY,
) {
    private val mutex = Mutex()
    private val tracker = WatchAckTracker()
    private val restored = mutableSetOf<RunId>()
    private val sentAck = mutableMapOf<RunId, Long>()
    private val ackJobs = mutableMapOf<RunId, Job>()
    private val held = mutableMapOf<RunId, MutableMap<Long, WatchLivePacket>>()
    private val storeJobs = mutableMapOf<RunId, Job>()

    fun install() {
        inbox
            .messages()
            .catch { }
            .filterIsInstance<WatchLivePacket>()
            .onEach { packet -> mutex.withLock { receive(packet) } }
            .launchIn(scope)
        completions
            .filter { it.origin == CompletionOrigin.LOCAL_FINISH }
            .onEach { completed -> mutex.withLock { scheduleStore(completed.runId, Duration.ZERO) } }
            .launchIn(scope)
    }

    private fun receive(packet: WatchLivePacket) {
        if (!WatchProtocol.isCompatible(packet.protocolVersion) || packet.seq < 0 || packet.watchElapsedRealtimeNanos < 0) return
        val runId = packet.runId
        if (restored.add(runId)) clocks.ackedThrough(runId)?.let { tracker.restore(runId, it) }
        val before = tracker.throughSeq(runId)
        val duplicate = before != null && packet.seq <= before
        tracker.record(runId, packet.seq)
        scheduleAck(runId, duplicate)
        // 001 심박 표본은 1 이상만 받는다. 값이 없거나 0이면 보충하지 않는다.
        val bpm = packet.heartRateBpm ?: return
        if (bpm < MIN_BPM || duplicate) return
        held.getOrPut(runId) { mutableMapOf() }.putIfAbsent(packet.seq, packet)
        scheduleStore(runId, settleDelay)
    }

    private fun scheduleAck(
        runId: RunId,
        duplicate: Boolean,
    ) {
        val through = tracker.throughSeq(runId) ?: return
        val last = sentAck[runId] ?: -1L
        val due = through - last >= ACK_EVERY
        if (!due && through <= last && !duplicate) return
        if (!due && ackJobs[runId]?.isActive == true) return
        ackJobs[runId]?.cancel()
        ackJobs[runId] =
            scope.launch {
                if (!due) delay(ackDelay.toMillis())
                sendAck(runId)
            }
    }

    private suspend fun sendAck(runId: RunId) {
        val through = mutex.withLock { tracker.throughSeq(runId) } ?: return
        val sent =
            try {
                outbox.send(WatchPacketAck(runId, through)) is DomainResult.Success
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        if (!sent) return
        mutex.withLock { sentAck[runId] = maxOf(sentAck[runId] ?: -1L, through) }
        clocks.saveAck(runId, through)
    }

    private fun scheduleStore(
        runId: RunId,
        after: Duration,
    ) {
        if (held[runId].isNullOrEmpty()) return
        storeJobs[runId]?.cancel()
        storeJobs[runId] =
            scope.launch {
                delay(after.toMillis())
                store(runId)
            }
    }

    private suspend fun store(runId: RunId) {
        val packets = mutex.withLock { held[runId]?.values?.toList() }.orEmpty()
        if (packets.isEmpty()) return
        val run = runs.observe(runId).first()
        // 아직 달리는 중이거나 기록이 아직 없으면 모은 채로 두고 이 기기에서 끝날 때 다시 본다.
        val endedAt = run?.tracking?.endedAt ?: return
        val anchor = clocks.clock(runId)
        if (run.mode != RunMode.PHONE_WATCH || anchor == null) {
            mutex.withLock { held.remove(runId) }
            return
        }
        val readings =
            packets
                .map { HeartRateReading(anchor.toInstant(it.watchElapsedRealtimeNanos), checkNotNull(it.heartRateBpm), it.trusted) }
                .filter { it.at in run.startedAt..endedAt }
        val existing = run.tracking.heartRateSamples.orEmpty()
        val merged = WatchSampleMerge.addWatchRetry(existing, readings)
        val stored =
            merged.size != existing.size &&
                runs.supplementTracking(runId, TrackingSupplement.HeartRate(merged)) is DomainResult.Success
        // 저장에 실패해도 다시 모으지 않는다. 남은 공백은 Health Connect 보충이 다시 본다.
        val done = packets.map { it.seq }.toSet()
        mutex.withLock { held[runId]?.keys?.removeAll(done) }
        if (stored) notifications?.notifyStored(runId)
    }

    companion object {
        const val ACK_EVERY = 10L
        val ACK_DELAY: Duration = Duration.ofSeconds(2)

        /** 재전송이 몰려 올 때 한 번에 저장하려고 마지막 packet 뒤 기다리는 시간(초안 값). */
        val SETTLE_DELAY: Duration = Duration.ofSeconds(3)

        private const val MIN_BPM = 1
    }
}
