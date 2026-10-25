package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunCompleted
import com.learnrun.core.domain.port.RunRepository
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
import java.util.logging.Logger

/**
 * 워치 packet에 누적 ACK를 보내고, 실시간 기록에 빠진 심박을 종료 기록에 워치 재전송 값으로 넣는다(013 US3, T051).
 *
 * - ACK는 종료 기록에 저장한 뒤에만 보낸다. 저장 전 phone이 종료돼도 워치 원본이 남아 다시 받을 수 있다.
 *   이미 저장한 packet이 다시 오면 ACK를 다시 보낸다. 마지막 ACK는 [WatchClockStore]에 남긴다.
 * - 보충: 받은 심박 packet을 run별로 모았다가, 그 run이 이 기기에서 끝나거나 이미 끝난 run이면 [settleDelay] 뒤
 *   001 심박 보충 묶음으로 저장한다. 006이 실시간으로 남긴 값과 1초 안에 겹치는 값은 [WatchSampleMerge]가 거른다.
 *   시각은 측정을 시작할 때 남긴 [WatchClockAnchor]로 phone 시각에 맞춘다. 변환값이 없으면 ACK하지 않는다.
 * - 저장 실패 시 packet을 유지한다. 다음 워치 재전송이나 종료 이벤트에서 최신 기록과 다시 병합한다.
 * - 기록 시간 밖 값은 Health Connect와 같이 넣지 않는다. 처리한 packet이므로 ACK한다.
 * - 이 계정에 기록이 없는 run(시작 확인 뒤 기록을 만들지 못함, 삭제, 다른 계정)은 이 기기가 시작한 지 [orphanGrace]가
 *   지났거나 시작한 적이 없으면 다시 생기지 않는 것으로 보고 ACK해 워치가 버리게 한다. 그 전에는 기다린다.
 */
class WatchRetryCollector(
    private val inbox: WatchMessageInbox,
    private val outbox: WatchMessageOutbox,
    private val runs: RunRepository,
    private val completions: Flow<RunCompleted>,
    private val clocks: WatchClockStore,
    private val notifications: HeartRateBackfillNotifications?,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val ackDelay: Duration = ACK_DELAY,
    private val settleDelay: Duration = SETTLE_DELAY,
    private val orphanGrace: Duration = ORPHAN_GRACE,
    private val writer: WatchHeartRateWriter = WatchHeartRateWriter(runs),
) {
    private val mutex = Mutex()
    private val tracker = WatchAckTracker()
    private val restored = mutableSetOf<RunId>()
    private val ackJobs = mutableMapOf<RunId, Job>()
    private val held = mutableMapOf<RunId, MutableMap<Long, WatchLivePacket>>()
    private val storeJobs = mutableMapOf<RunId, Job>()

    fun install() {
        inbox
            .messages()
            .catch { logger.warning("워치 packet 수신 실패: ${it.javaClass.simpleName}") }
            .filterIsInstance<WatchLivePacket>()
            .onEach { packet -> mutex.withLock { receive(packet) } }
            .launchIn(scope)
        completions
            .filter { it.origin == CompletionOrigin.LOCAL_FINISH }
            .onEach { completed -> mutex.withLock { scheduleStore(completed.runId, Duration.ZERO) } }
            .launchIn(scope)
    }

    /**
     * 보관 중인 packet을 저장하고 끝날 때까지 기다린다. 예약된 저장이 있으면 그것을 기다린다.
     * 종료 직후 Health Connect 보충이 워치 재전송 값보다 먼저 같은 구간을 채우지 않게 그 앞에서 부른다(FR-020).
     * 아직 워치에 남아 있는 packet은 기다리지 않는다.
     */
    suspend fun settle(runId: RunId) {
        val job =
            mutex.withLock {
                storeJobs[runId]?.takeIf { it.isActive }
                    ?: scope.launch { store(runId) }.also { storeJobs[runId] = it }
            }
        job.join()
    }

    private fun receive(packet: WatchLivePacket) {
        if (!WatchProtocol.isCompatible(packet.protocolVersion) || packet.seq < 0 || packet.watchElapsedRealtimeNanos < 0) return
        val runId = packet.runId
        if (restored.add(runId)) clocks.ackedThrough(runId)?.let { tracker.restore(runId, it) }
        val before = tracker.throughSeq(runId)
        val duplicate = before != null && packet.seq <= before
        if (duplicate) {
            scheduleAck(runId)
            return
        }
        // 심박이 없는 packet도 저장 처리 뒤 seq를 확정해야 누적 ACK에 빈 번호가 생기지 않는다.
        held.getOrPut(runId) { mutableMapOf() }.putIfAbsent(packet.seq, packet)
        scheduleStore(runId, settleDelay)
    }

    private fun scheduleAck(runId: RunId) {
        if (tracker.throughSeq(runId) == null || ackJobs[runId]?.isActive == true) return
        ackJobs[runId] =
            scope.launch {
                delay(ackDelay.toMillis())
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
            } catch (e: Exception) {
                logger.warning("워치 packet ACK 전송 실패: ${e.javaClass.simpleName}")
                false
            }
        if (!sent) return
        clocks.saveAck(runId, through)
    }

    private fun scheduleStore(
        runId: RunId,
        after: Duration,
    ) {
        if (held[runId].isNullOrEmpty()) return
        // 수신이 계속되더라도 예약을 뒤로 미루거나 진행 중인 저장을 취소하지 않는다.
        if (storeJobs[runId]?.isActive == true) return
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
        if (run == null) {
            if (orphaned(runId)) complete(runId, packets)
            return
        }
        // 아직 달리는 중이면 모은 채로 두고 이 기기에서 끝날 때 다시 본다.
        run.tracking.endedAt ?: return
        val anchor = clocks.clock(runId)
        if (run.mode == RunMode.PHONE_WATCH && anchor == null) return
        val readings =
            packets
                .filter { (it.heartRateBpm ?: 0) >= MIN_BPM && anchor != null }
                .map {
                    HeartRateReading(
                        checkNotNull(anchor).toInstant(it.watchElapsedRealtimeNanos),
                        checkNotNull(it.heartRateBpm),
                        it.trusted,
                    )
                }
        val result =
            writer.write(runId) { latest ->
                val end = latest.tracking.endedAt
                when {
                    end == null -> {
                        null
                    }

                    latest.mode != RunMode.PHONE_WATCH -> {
                        latest.tracking.heartRateSamples.orEmpty()
                    }

                    else -> {
                        WatchSampleMerge.addWatchRetry(
                            latest.tracking.heartRateSamples.orEmpty(),
                            readings.filter { it.at in latest.startedAt..end },
                        )
                    }
                }
            }
        if (result is DomainResult.Failure) {
            logger.warning("워치 재전송 심박 저장 실패: ${result.error}")
            return
        }
        complete(runId, packets)
        if ((result as DomainResult.Success).value) notifications?.notifyStored(runId)
    }

    /** 이 기기가 시작한 적 없거나 시작한 지 [orphanGrace]가 지났는데도 기록이 없는 run. */
    private fun orphaned(runId: RunId): Boolean {
        val startedAt = clocks.clock(runId)?.phoneAt ?: return true
        return Duration.between(startedAt, clock.now()) > orphanGrace
    }

    /** 처리를 마친 packet을 보관에서 빼고 누적 ACK 대상으로 확정한다. */
    private suspend fun complete(
        runId: RunId,
        packets: List<WatchLivePacket>,
    ) {
        val done = packets.map { it.seq }.toSet()
        mutex.withLock {
            held[runId]?.keys?.removeAll(done)
            packets.forEach { tracker.record(runId, it.seq) }
            scheduleAck(runId)
        }
    }

    companion object {
        private val logger = Logger.getLogger(WatchRetryCollector::class.java.name)
        val ACK_DELAY: Duration = Duration.ofSeconds(2)

        /** 재전송을 묶어 저장하려고 첫 packet 뒤 기다리는 시간(초안 값). 수신마다 뒤로 미루지 않는다. */
        val SETTLE_DELAY: Duration = Duration.ofSeconds(3)

        /** 기록이 없는 run의 packet을 버리기 전에 기다리는 시간(초안 값). 계정 전환 뒤 돌아올 여지를 둔다. */
        val ORPHAN_GRACE: Duration = Duration.ofDays(1)

        private const val MIN_BPM = 1
    }
}
