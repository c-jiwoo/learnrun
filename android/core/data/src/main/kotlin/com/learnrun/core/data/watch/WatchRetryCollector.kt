package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.fatigue.HeartRateBackfillNotifications
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.port.CompletionOrigin
import com.learnrun.core.domain.port.RunCompleted
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingSupplement
import com.learnrun.core.domain.watch.CadenceReading
import com.learnrun.core.domain.watch.HeartRateReading
import com.learnrun.core.domain.watch.WatchAckTracker
import com.learnrun.core.domain.watch.WatchCadenceMerge
import com.learnrun.core.domain.watch.WatchLivePacket
import com.learnrun.core.domain.watch.WatchPacketAck
import com.learnrun.core.domain.watch.WatchProtocol
import com.learnrun.core.domain.watch.WatchSampleMerge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.util.logging.Logger

/**
 * 워치 packet에 누적 ACK를 보내고, 실시간 기록에 빠진 심박·케이던스를 종료 기록에 워치 재전송 값으로 넣는다(013 US3, T051).
 *
 * - ACK는 기록에 저장된 packet에만 보낸다. 달리는 중에는 006이 checkpoint로 저장한 실시간 값에 이미 들어간 packet을
 *   [liveSettleDelay]마다 ACK해 워치 버퍼와 phone 보관을 줄인다. 아직 반영되지 않은 packet(끊긴 구간)은 종료 기록에
 *   저장한 뒤 ACK한다. 저장 전 phone이 종료돼도 워치 원본이 남아 다시 받을 수 있다.
 *   이미 저장한 packet이 다시 오면 ACK를 다시 보낸다. ACK 전송에 실패하면 [ackDelay] 뒤 [ackRetries]번까지 다시 보낸다.
 *   마지막 ACK는 [WatchClockStore]에 남긴다.
 * - 보충: 받은 심박 packet을 run별로 모았다가, 그 run이 이 기기에서 끝나거나 이미 끝난 run이면 [settleDelay] 뒤
 *   001 심박·케이던스 보충 묶음으로 저장한다. 006이 실시간으로 남긴 값과 겹치는 값은 [WatchSampleMerge](심박 1초)와
 *   [WatchCadenceMerge](케이던스 기록 간격 5초)가 거른다. 두 묶음을 모두 저장해야 packet을 ACK한다.
 *   시각은 측정을 시작할 때 남긴 [WatchClockAnchor]로 phone 시각에 맞춘다.
 * - 저장 실패 시 packet을 유지하고 [liveSettleDelay] 뒤 다시 저장한다. 워치가 다시 보내거나 기록이 끝나도 최신 기록과 다시 병합한다.
 * - 계정 DB가 닫혀 있으면([accounts]가 null) 기록이 없는지 알 수 없으므로 ACK하지 않고 두었다가 열릴 때 다시 본다.
 * - 기록 시간 밖 값은 Health Connect와 같이 넣지 않는다. 처리한 packet이므로 ACK한다.
 * - 종료된 기록에 시각 변환값이 없으면 값을 넣을 수 없고 다시 생기지도 않으므로 그대로 ACK한다.
 * - 이 계정에 기록이 없는 run(시작 확인 뒤 기록을 만들지 못함, 삭제, 다른 계정)은 이 기기가 시작한 지 [orphanGrace]가
 *   지났거나 시작한 적이 없으면 다시 생기지 않는 것으로 보고 ACK해 워치가 버리게 한다. 그 전에는 기다린다.
 */
class WatchRetryCollector(
    private val inbox: WatchMessageInbox,
    private val outbox: WatchMessageOutbox,
    private val runs: RunRepository,
    private val completions: Flow<RunCompleted>,
    private val accounts: Flow<Id?>,
    private val clocks: WatchClockStore,
    private val notifications: HeartRateBackfillNotifications?,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val ackDelay: Duration = ACK_DELAY,
    private val ackRetries: Int = ACK_RETRIES,
    private val settleDelay: Duration = SETTLE_DELAY,
    private val liveSettleDelay: Duration = LIVE_SETTLE_DELAY,
    private val orphanGrace: Duration = ORPHAN_GRACE,
    private val writer: WatchHeartRateWriter = WatchHeartRateWriter(runs),
) {
    private val mutex = Mutex()
    private val tracker = WatchAckTracker()
    private val restored = mutableSetOf<RunId>()
    private val ackJobs = mutableMapOf<RunId, Job>()
    private val ackFailures = mutableMapOf<RunId, Int>()
    private val held = mutableMapOf<RunId, MutableMap<Long, WatchLivePacket>>()
    private val storeJobs = mutableMapOf<RunId, Job>()
    private val delaying = mutableMapOf<RunId, Job>()
    private val retrying = mutableSetOf<RunId>()
    private val inProgress = mutableSetOf<RunId>()

    fun install() {
        inbox
            .messages()
            .catch { logger.warning("워치 packet 수신 실패: ${it.javaClass.simpleName}") }
            .filterIsInstance<WatchLivePacket>()
            .onEach { packet -> guarded("수신") { mutex.withLock { receive(packet) } } }
            .launchIn(scope)
        completions
            .filter { it.origin in OWN_ORIGINS }
            .onEach { completed ->
                guarded("종료 처리") { mutex.withLock { scheduleStore(completed.runId, Duration.ZERO, preempt = true) } }
            }.launchIn(scope)
        // 계정 DB가 열리면 닫혀 있는 동안 보류한 packet을 다시 본다.
        accounts
            .filterNotNull()
            .onEach {
                guarded("계정 열림") {
                    mutex.withLock { held.keys.toList().forEach { runId -> scheduleStore(runId, storeDelay(runId), preempt = true) } }
                }
            }.launchIn(scope)
    }

    /**
     * 보관 중인 packet을 지금 저장하고 끝날 때까지 기다린다. 기다리는 중인 예약은 앞당기고 진행 중인 저장은 그대로 기다린다.
     * 종료 직후 Health Connect 보충이 워치 재전송 값보다 먼저 같은 구간을 채우지 않게 그 앞에서 부른다(FR-020).
     * 아직 워치에 남아 있는 packet은 기다리지 않는다.
     */
    suspend fun settle(runId: RunId) {
        val job =
            mutex.withLock {
                scheduleStore(runId, Duration.ZERO, preempt = true)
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
            ackFailures.remove(runId)
            scheduleAck(runId)
            return
        }
        // 심박이 없는 packet도 저장 처리 뒤 seq를 확정해야 누적 ACK에 빈 번호가 생기지 않는다.
        held.getOrPut(runId) { mutableMapOf() }.putIfAbsent(packet.seq, packet)
        // 저장 실패 뒤 재시도를 기다리는 중이면 새 packet이 온 김에 앞당긴다. 보통의 묶음 대기는 수신마다 뒤로 미루지 않는다.
        scheduleStore(runId, storeDelay(runId), preempt = runId in retrying)
    }

    private fun storeDelay(runId: RunId): Duration = if (runId in inProgress) liveSettleDelay else settleDelay

    private fun scheduleAck(
        runId: RunId,
        force: Boolean = false,
    ) {
        if (tracker.throughSeq(runId) == null || (!force && ackJobs[runId]?.isActive == true)) return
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
        mutex.withLock {
            val failures =
                if (sent) {
                    clocks.saveAck(runId, through)
                    ackFailures.remove(runId)
                    0
                } else {
                    (ackFailures[runId] ?: 0) + 1
                }
            if (!sent) ackFailures[runId] = failures
            // 보내는 사이 ACK 값이 올랐거나 보내지 못했으면 다시 보낸다. 연속 실패는 횟수를 제한하고 다음 수신 때 다시 한다.
            if (tracker.throughSeq(runId) != through || (!sent && failures <= ackRetries)) scheduleAck(runId, force = true)
        }
    }

    /** [preempt]면 아직 기다리는 중인 예약을 앞당긴다. 진행 중인 저장은 취소하지 않는다. */
    private fun scheduleStore(
        runId: RunId,
        after: Duration,
        preempt: Boolean = false,
    ) {
        if (held[runId].isNullOrEmpty()) return
        val current = storeJobs[runId]
        if (current?.isActive == true) {
            if (!preempt || delaying[runId] !== current) return
            current.cancel()
        }
        val job =
            scope.launch {
                delay(after.toMillis())
                mutex.withLock {
                    delaying.remove(runId)
                    retrying.remove(runId)
                }
                store(runId)
            }
        storeJobs[runId] = job
        delaying[runId] = job
    }

    private suspend fun store(runId: RunId) {
        val done =
            try {
                storeHeld(runId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.warning("워치 재전송 심박 저장 실패: ${e.javaClass.simpleName}")
                false
            }
        if (done) return
        // 워치가 다시 보내지 않아도(연결 끊김) phone이 다시 저장한다. 이 job이 끝난 것으로 보고 새로 예약한다.
        val self = currentCoroutineContext()[Job]
        mutex.withLock {
            if (storeJobs[runId] === self) storeJobs.remove(runId)
            scheduleStore(runId, liveSettleDelay)
            if (storeJobs[runId]?.isActive == true) retrying += runId
        }
    }

    /** 보관한 packet을 처리한다. 저장에 실패해 다시 해야 하면 false. */
    private suspend fun storeHeld(runId: RunId): Boolean {
        val packets = mutex.withLock { held[runId]?.values?.toList() }.orEmpty()
        if (packets.isEmpty()) return true
        // 계정 DB가 닫혀 있으면 기록이 없는지 알 수 없다. 열릴 때 다시 본다.
        if (accounts.first() == null) return true
        val run = runs.observe(runId).first()
        if (run == null) {
            if (orphaned(runId)) complete(runId, packets)
            return true
        }
        val anchor = clocks.clock(runId)
        val end = run.tracking.endedAt
        if (end == null) {
            // 달리는 중: 006이 checkpoint로 저장한 실시간 값에 이미 들어간 packet만 ACK한다. 나머지는 끝날 때 다시 본다.
            mutex.withLock { inProgress += runId }
            val reflected = packets.filter { reflected(it, run, anchor) }
            if (reflected.isNotEmpty()) complete(runId, reflected)
            return true
        }
        mutex.withLock { inProgress -= runId }
        if (run.mode == RunMode.PHONE_WATCH && anchor == null) {
            complete(runId, packets)
            return true
        }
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
                val latestEnd = latest.tracking.endedAt
                when {
                    latestEnd == null -> {
                        null
                    }

                    latest.mode != RunMode.PHONE_WATCH -> {
                        latest.tracking.heartRateSamples.orEmpty()
                    }

                    else -> {
                        WatchSampleMerge.addWatchRetry(
                            latest.tracking.heartRateSamples.orEmpty(),
                            readings.filter { it.at in latest.startedAt..latestEnd },
                        )
                    }
                }
            }
        if (result is DomainResult.Failure) {
            logger.warning("워치 재전송 심박 저장 실패: ${result.error}")
            return false
        }
        // 심박 저장은 이미 커밋됐으므로 케이던스 저장·재시도와 관계없이 알린다.
        if ((result as DomainResult.Success).value) notifications?.notifyStored(runId)
        val cadences =
            packets
                .filter { it.cadenceSpm != null && anchor != null }
                .map { CadenceReading(checkNotNull(anchor).toInstant(it.watchElapsedRealtimeNanos), checkNotNull(it.cadenceSpm)) }
        val cadenceResult = writeCadence(runId, cadences)
        if (cadenceResult is DomainResult.Failure) {
            logger.warning("워치 재전송 케이던스 저장 실패: ${cadenceResult.error}")
            return false
        }
        complete(runId, packets)
        return true
    }

    /**
     * 케이던스 재전송 값을 기록 시간 안의 빈 곳에만 넣는다. 심박 저장과 같이 다른 쓰기와 경합하면 최신 기록으로 다시 병합한다.
     * 휴대폰+워치가 아닌 기록이나 넣을 값이 없으면 저장하지 않는다.
     */
    private suspend fun writeCadence(
        runId: RunId,
        readings: List<CadenceReading>,
    ): DomainResult<Unit> {
        repeat(CADENCE_WRITE_ATTEMPTS) {
            val latest = runs.observe(runId).first() ?: return DomainResult.Success(Unit)
            val latestEnd = latest.tracking.endedAt
            if (latestEnd == null || latest.mode != RunMode.PHONE_WATCH) return DomainResult.Success(Unit)
            val existing = latest.tracking.cadenceSamples
            val merged = WatchCadenceMerge.addWatchRetry(existing, readings.filter { it.at in latest.startedAt..latestEnd })
            if (WatchCadenceMerge.sameSamples(existing, merged)) return DomainResult.Success(Unit)
            val result = runs.supplementTracking(runId, TrackingSupplement.Cadence(merged))
            if (result is DomainResult.Success) return result
            val error = (result as DomainResult.Failure).error
            val raced =
                error is DomainError.Conflict ||
                    (error is DomainError.Validation && error.code == ValidationCodes.NOT_ALLOWED && error.field == "cadenceSamples")
            if (!raced) return result
        }
        return DomainResult.Failure(DomainError.Conflict("CADENCE_SAMPLES_CHANGED"))
    }

    /** 달리는 중인 기록에 심박·케이던스가 이미 들어갔거나 넣을 것이 없는 packet. 시각 변환값이 없으면 끝날 때까지 둔다. */
    private fun reflected(
        packet: WatchLivePacket,
        run: RunRecord,
        anchor: WatchClockAnchor?,
    ): Boolean {
        if (run.mode != RunMode.PHONE_WATCH) return true
        val hasHeartRate = (packet.heartRateBpm ?: 0) >= MIN_BPM
        val hasCadence = packet.cadenceSpm != null
        if (!hasHeartRate && !hasCadence) return true
        anchor ?: return false
        val at = anchor.toInstant(packet.watchElapsedRealtimeNanos)
        return (!hasHeartRate || WatchSampleMerge.hasSampleNear(run.tracking.heartRateSamples.orEmpty(), at)) &&
            (!hasCadence || WatchCadenceMerge.hasSampleNear(run.tracking.cadenceSamples, at))
    }

    /** 이 기기가 시작한 적 없거나 시작한 지 [orphanGrace]가 지났는데도 기록이 없는 run. */
    private fun orphaned(runId: RunId): Boolean {
        val startedAt = clocks.clock(runId)?.phoneAt ?: return true
        return Duration.between(startedAt, clock.now()) > orphanGrace
    }

    /** 수집 코루틴이 예외로 죽지 않게 한다. 실패한 packet은 보관에 남아 다음 수신·종료·재시도에서 다시 본다. */
    private suspend fun guarded(
        what: String,
        block: suspend () -> Unit,
    ) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("워치 packet $what 실패: ${e.javaClass.simpleName}")
        }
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
            ackFailures.remove(runId)
            scheduleAck(runId)
        }
    }

    companion object {
        private val logger = Logger.getLogger(WatchRetryCollector::class.java.name)

        /** 이 기기가 종료 기록을 만든 완료. 다른 기기 기록을 내려받은 SYNC_RESTORE는 그 기기가 넣는다. */
        private val OWN_ORIGINS = setOf(CompletionOrigin.LOCAL_FINISH, CompletionOrigin.WATCH_TRANSFER)
        val ACK_DELAY: Duration = Duration.ofSeconds(2)

        /** ACK 전송 실패 뒤 이어서 다시 보내는 횟수(초안 값). 넘으면 다음 수신 때 다시 보낸다. */
        const val ACK_RETRIES = 3

        /** 재전송을 묶어 저장하려고 첫 packet 뒤 기다리는 시간(초안 값). 수신마다 뒤로 미루지 않는다. */
        val SETTLE_DELAY: Duration = Duration.ofSeconds(3)

        /** 달리는 중 checkpoint에 들어간 packet을 ACK하려고 기록을 다시 읽는 간격(초안 값). 저장 실패 뒤 재시도 간격으로도 쓴다. */
        val LIVE_SETTLE_DELAY: Duration = Duration.ofSeconds(30)

        /** 기록이 없는 run의 packet을 버리기 전에 기다리는 시간(초안 값). 계정 전환 뒤 돌아올 여지를 둔다. */
        val ORPHAN_GRACE: Duration = Duration.ofDays(1)

        private const val MIN_BPM = 1

        /** 케이던스 저장이 다른 쓰기와 경합할 때 최신 기록으로 다시 병합하는 횟수. 심박 저장([WatchHeartRateWriter])과 같다. */
        private const val CADENCE_WRITE_ATTEMPTS = 3
    }
}
