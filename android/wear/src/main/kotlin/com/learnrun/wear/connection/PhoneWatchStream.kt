package com.learnrun.wear.connection

import com.learnrun.core.domain.model.RunId
import com.learnrun.wear.run.PhoneWatchDisplay
import com.learnrun.wear.sensor.WearSensorSample
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.logging.Logger

/**
 * PHONE_WATCH 측정 샘플 송신과 화면 tick(013 T017).
 *
 * - [start]는 센서가 첫 값을 내기 전에 구독을 마친다. 샘플은 받는 즉시 재전송 버퍼에 남고 전송은 따로 이어진다([WearLiveSender]).
 * - [finish]는 메시지 큐를 막지 않는다. 끝난 run의 남은 샘플 전송을 큐 밖에서 [drainTimeoutMs]까지 이어 가고,
 *   넘으면 전송만 멈춘다. 받은 샘플은 이미 버퍼에 있어 [afterDrain]과 주기 재전송이 보낸다.
 *   그 사이 새 run을 시작해도 앞 run의 전송·정리가 새 run의 송신이나 표시를 건드리지 않는다.
 * - [stopNow]는 시작 실패처럼 보낼 샘플이 없을 때 바로 내린다.
 */
internal class PhoneWatchStream(
    private val scope: CoroutineScope,
    private val sender: WearLiveSender,
    private val display: PhoneWatchDisplay,
    private val drainTimeoutMs: Long = DRAIN_TIMEOUT_MS,
) {
    @Volatile private var streaming: Job? = null

    @Volatile private var runId: RunId? = null
    private var ticker: Job? = null
    private val drains = mutableSetOf<Job>()

    /** 지금 측정을 보내는 run. 없으면 null이다. */
    val streamingRun: RunId?
        get() = runId.takeIf { streaming?.isActive == true }

    // 끝났지만 남은 샘플을 아직 보내는 run.
    private val draining = mutableSetOf<RunId>()

    /** 측정 중이거나 끝난 run의 남은 샘플을 아직 보내는 중이면 true다. 계정 삭제를 미룰 때 본다. */
    val isBusy: Boolean
        get() = streamingRun != null || synchronized(drains) { drains.any { it.isActive } }

    /**
     * 지금 보내는 중인 run(측정 중 + 끝난 뒤 남은 샘플 전송 중). 재전송은 이 run들의 packet 중 보내기에 실패한 것만 다시 보낸다.
     * 남은 전송이 끝나면 빠지고, 그 뒤 재전송이 버퍼에 남은 packet을 모두 보낸다.
     */
    val sendingRuns: Set<RunId>
        get() = synchronized(drains) { draining.toSet() } + setOfNotNull(streamingRun)

    fun start(
        run: RunId,
        samples: Flow<WearSensorSample>,
    ) {
        streaming?.cancel()
        ticker?.cancel()
        runId = run
        ticker =
            scope.launch {
                while (isActive) {
                    delay(TICK_MS)
                    display.tick()
                }
            }
        // 다른 run으로 바뀐 뒤 이어 보내는 샘플은 표시에 넣지 않는다.
        streaming =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                sender.stream(run, samples.onEach { if (runId == run) display.sample(it) })
            }
    }

    /** 끝난 run의 남은 샘플을 큐 밖에서 보낸다. 전송이 끝나거나 시간이 지나면 [afterDrain]을 부른다. */
    fun finish(afterDrain: suspend () -> Unit) {
        val job = streaming
        val run = runId
        streaming = null
        runId = null
        ticker?.cancel()
        ticker = null
        val drain =
            scope.launch(start = CoroutineStart.LAZY) {
                try {
                    if (job != null && withTimeoutOrNull(drainTimeoutMs) { job.join() } == null) {
                        logger.warning("종료 뒤 남은 샘플 전송이 ${drainTimeoutMs}ms 안에 끝나지 않아 재전송에 넘김 runId=$run")
                        job.cancel()
                    }
                } finally {
                    if (run != null) synchronized(drains) { draining -= run }
                    quietly(afterDrain)
                }
            }
        synchronized(drains) {
            drains.removeAll { !it.isActive }
            drains += drain
            if (run != null) draining += run
        }
        drain.start()
    }

    /** 보낼 샘플이 없을 때(시작 실패) 바로 내린다. */
    fun stopNow() {
        streaming?.cancel()
        streaming = null
        runId = null
        ticker?.cancel()
        ticker = null
    }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            logger.warning("종료 뒤 정리 실패: ${error.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TICK_MS = 1_000L

        // 종료 뒤 남은 샘플 전송을 기다리는 최대 시간(초안 값). 넘으면 버퍼에 남은 packet은 재전송이 맡는다.
        const val DRAIN_TIMEOUT_MS = 10_000L
        val logger: Logger = Logger.getLogger(PhoneWatchStream::class.java.name)
    }
}
