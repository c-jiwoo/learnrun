package com.learnrun.core.data.watch

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.tracking.Remaining
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState
import com.learnrun.core.domain.watch.WatchClockSync
import com.learnrun.core.domain.watch.WatchRunDisplaySnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.logging.Logger

/** 최신 표시만 전송한다. 센서 재전송·명령 처리와 독립적이며 과거 snapshot은 큐에 쌓지 않는다. */
internal class PhoneWatchDisplayPublisher(
    private val outbox: WatchMessageOutbox,
    private val nowNanos: () -> Long,
    private val clockForRun: (RunId) -> WatchClockSync?,
) {
    fun start(
        reader: RunSessionReader,
        activeRun: StateFlow<RunId?>,
        scope: CoroutineScope,
    ) = scope.launch {
        var seq = 0L
        activeRun.collectLatest { runId ->
            if (runId == null) return@collectLatest
            var previous: RunSessionSnapshot? = null
            var generatedAt = 0L
            while (isActive) {
                val cycleStartedAt = nowNanos()
                val snapshot = reader.snapshot.value
                val clock = snapshot?.let { clockForRun(it.runId) }
                // 일시정지는 고정된 값이 정상이다. 실행 중 갱신이 멎은 값만 만료시킨다.
                if (snapshot !== previous || snapshot?.state == RunSessionState.PAUSED) {
                    generatedAt = cycleStartedAt
                    previous = snapshot
                }
                if (snapshot != null && clock != null && snapshot.runId == runId &&
                    snapshot.mode == RunMode.PHONE_WATCH &&
                    (snapshot.state == RunSessionState.RUNNING || snapshot.state == RunSessionState.PAUSED) &&
                    nowNanos() - generatedAt <= WatchRunDisplaySnapshot.FRESHNESS_NANOS
                ) {
                    // phone 프로세스 재생성 뒤에도 같은 부팅의 지난 번호보다 크게 보낸다.
                    seq = maxOf(seq + 1, nowNanos())
                    val message = snapshot.toWatchDisplay(seq, (generatedAt + clock.offsetNanos).coerceAtLeast(0))
                    try {
                        val result = withTimeoutOrNull(INTERVAL_MS) { outbox.send(message) }
                        if (result !is DomainResult.Success) logger.fine("워치 표시 전송 미완료; 다음 주기에 최신 값을 보낸다")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.warning("워치 표시 전송 실패: ${e.javaClass.simpleName}")
                    }
                }
                val elapsedMs = (nowNanos() - cycleStartedAt) / NANOS_PER_MS
                delay((INTERVAL_MS - elapsedMs).coerceAtLeast(0))
            }
        }
    }

    private companion object {
        // 실기기에서 통신 지연·배터리를 확인한 뒤 조정할 잠정 주기다.
        const val INTERVAL_MS = 1_000L
        const val NANOS_PER_MS = 1_000_000L
        val logger: Logger = Logger.getLogger(PhoneWatchDisplayPublisher::class.java.name)
    }
}

internal fun RunSessionSnapshot.toWatchDisplay(
    seq: Long,
    watchGeneratedAtNanos: Long,
): WatchRunDisplaySnapshot {
    val time = (remaining as? Remaining.Time)?.ms
    val distanceRemaining = (remaining as? Remaining.Distance)?.meters
    // 시간 축(늘리기)은 워치에서도 남은 시간만 보이므로 남은 거리를 넘기지 않는다(2026-11-17, S15P31E104-685).
    val meters = if (time != null) null else remainingDistanceMeters ?: distanceRemaining
    val continuousDistance = currentContinuousDistanceMeters ?: distanceMeters
    val progress =
        when {
            goalCompleted -> {
                1.0
            }

            time != null -> {
                continuousGoalMs?.takeIf { it > 0 }?.let { (1.0 - time.toDouble() / it).coerceIn(0.0, 1.0) }
            }

            distanceRemaining != null -> {
                (goalDistanceMeters ?: (continuousDistance + distanceRemaining))
                    .takeIf { it > 0 }
                    ?.let { (continuousDistance / it).coerceIn(0.0, 1.0) } ?: 0.0
            }

            else -> {
                null
            }
        }
    return WatchRunDisplaySnapshot(
        runId,
        seq,
        watchGeneratedAtNanos,
        state,
        elapsedMs,
        distanceMeters,
        currentPaceSecPerKm,
        paceState,
        cadenceSpm,
        time,
        meters,
        goalCompleted,
        progress,
        signalLost,
    )
}
