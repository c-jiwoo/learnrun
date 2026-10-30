package com.learnrun.wear.connection

import com.learnrun.core.domain.model.RunId
import com.learnrun.wear.run.PhoneWatchDisplay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.logging.Logger

/** 휴대폰+워치 측정이 쓰는 foreground service 사용. 실제 구현은 [ForegroundLeases]의 심박 종류다. */
interface PhoneWatchForeground {
    /** 사용을 하나 늘리고 서비스가 떠 있으면 true다. */
    fun acquire(): Boolean

    fun release()

    /** 앞서 못 띄웠으면 다시 띄운다. */
    fun ensureStarted(): Boolean

    object None : PhoneWatchForeground {
        override fun acquire() = true

        override fun release() = Unit

        override fun ensureStarted() = true
    }
}

/**
 * 휴대폰+워치 측정(013 T017): 센서 세션 조작에 송신·표시·foreground service·워치만 GPS 준비를 붙인다.
 *
 * - 시작: 워치만 달리기가 기록 중이면 바로 실패한다(router가 REJECTED). 같은 운동 세션을 쓰므로 그 기록을 끝내지 않는다.
 *   송신을 먼저 구독하고 [onActive]로 GPS 준비를 멈춘 뒤 서비스를 띄우고 센서를 시작한다. 서비스를 못 띄웠으면
 *   센서가 시작된 뒤 한 번 더 띄운다. 센서가 시작된 뒤에만 [onStarted]로 같은 번호의 준비값을 지운다.
 * - 종료: 센서가 밀린 값과 마지막 묶음까지 내고 샘플 Flow를 끝낼 때까지만 기다린다(직렬 큐 안).
 *   남은 샘플 송신은 큐 밖에서 [drainTimeoutMs]까지 이어 간다. 그래서 종료 직후 새 시작도 바로 처리한다.
 *   샘플은 받는 즉시 재전송 버퍼에 남기고([WearLiveSender]) 전송만 따로 하므로, 시간이 지나 전송을 멈춰도
 *   버퍼에 남은 packet은 [flushRetry]와 주기 재전송이 보낸다.
 *   이어지는 송신은 그 run의 Job만 보고, 새 run의 송신·표시를 건드리지 않는다.
 * - phone은 종료 확인을 기다리지 않고, 늦게 온 packet은 끝난 기록에 보충한다(WatchRetryCollector).
 */
class PhoneWatchMeasurement(
    private val sensor: WearSampleSource,
    private val currentRunId: () -> RunId?,
    private val sender: WearLiveSender,
    private val display: PhoneWatchDisplay,
    private val scope: CoroutineScope,
    private val standaloneRunning: () -> Boolean = { false },
    private val onActive: suspend (active: Boolean) -> Unit = {},
    private val onStarted: suspend (RunId) -> Unit = {},
    private val foreground: PhoneWatchForeground = PhoneWatchForeground.None,
    private val flushRetry: suspend () -> Unit = {},
    private val drainTimeoutMs: Long = DRAIN_TIMEOUT_MS,
) : WearMeasurement {
    @Volatile
    private var streaming: Job? = null

    @Volatile
    private var streamingRunId: RunId? = null
    private var ticker: Job? = null
    private var foregroundHeld = false
    private val drains = mutableSetOf<Job>()

    /** 지금 측정을 보내는 run. 없으면 null이다. */
    val streamingRun: RunId?
        get() = streamingRunId.takeIf { streaming?.isActive == true }

    /** 측정 중이거나 끝난 run의 남은 샘플을 아직 보내는 중이면 true다. 계정 삭제를 미룰 때 본다. */
    val isBusy: Boolean
        get() = streamingRun != null || synchronized(drains) { drains.any { it.isActive } }

    override suspend fun start() {
        // 같은 운동 세션을 쓰므로 워치만 기록 중에 시작하면 그 기록이 끝난다. 시작하지 않고 거절한다.
        check(!standaloneRunning()) { "워치만 달리기 기록 중이라 휴대폰+워치 측정을 시작하지 않는다" }
        val runId = checkNotNull(currentRunId())
        streaming?.cancel()
        ticker?.cancel()
        streamingRunId = runId
        display.start()
        ticker =
            scope.launch {
                while (isActive) {
                    delay(TICK_MS)
                    display.tick()
                }
            }
        // 센서가 첫 값을 내기 전에 구독을 마친다. 다른 run으로 바뀐 뒤에 이어 보내는 샘플은 표시에 넣지 않는다.
        streaming =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                sender.stream(runId, sensor.samples().onEach { if (streamingRunId == runId) display.sample(it) })
            }
        // 같은 운동 세션을 쓰는 워치만 GPS 준비를 먼저 멈춘다.
        onActive(true)
        // 화면이 꺼져도 시작 직후부터 프로세스가 살아 있도록 운동을 시작하기 전에 서비스를 띄운다.
        val held = foreground.acquire()
        foregroundHeld = true
        try {
            sensor.start()
        } catch (e: Exception) {
            stopNow()
            throw e
        }
        // 백그라운드 시작 제한으로 못 띄웠으면 운동이 시작된 뒤 한 번 더 띄운다.
        if (!held && !foreground.ensureStarted()) logger.warning("휴대폰+워치 측정 foreground service를 띄우지 못함")
        // 측정이 실제로 시작된 뒤에만 같은 번호의 워치만 준비값을 쓴 것으로 지운다.
        onStarted(runId)
    }

    override suspend fun pause() {
        sensor.pause()
        display.pause(true)
    }

    override suspend fun resume() {
        sensor.resume()
        display.pause(false)
    }

    override suspend fun end() {
        val job = streaming
        val held = foregroundHeld
        val runId = streamingRunId
        streaming = null
        streamingRunId = null
        foregroundHeld = false
        ticker?.cancel()
        ticker = null
        try {
            sensor.end()
        } finally {
            display.finish()
            // 측정이 운동 세션을 끝내 GPS 준비 상태도 사라졌다. 남은 워치만 준비값이 있으면 다시 준비한다.
            onActive(false)
            drain(job, runId, held)
        }
    }

    // 끝난 run의 남은 샘플을 큐 밖에서 보낸다. 시간 안에 못 끝내면 멈추고 남은 packet은 재전송이 맡는다.
    private fun drain(
        job: Job?,
        runId: RunId?,
        held: Boolean,
    ) {
        val drain =
            scope.launch(start = CoroutineStart.LAZY) {
                try {
                    if (job != null && withTimeoutOrNull(drainTimeoutMs) { job.join() } == null) {
                        // 받은 샘플은 이미 버퍼에 있다. 전송만 멈추고 아래 재전송에 넘긴다.
                        logger.warning("종료 뒤 남은 샘플 전송이 ${drainTimeoutMs}ms 안에 끝나지 않아 재전송에 넘김 runId=$runId")
                        job.cancel()
                    }
                } finally {
                    if (held) foreground.release()
                    flushQuietly()
                }
            }
        synchronized(drains) {
            drains.removeAll { !it.isActive }
            drains += drain
        }
        drain.start()
    }

    // 시작이 실패했다. 보낼 샘플이 없으므로 바로 내린다.
    private suspend fun stopNow() {
        streaming?.cancel()
        streaming = null
        streamingRunId = null
        ticker?.cancel()
        ticker = null
        display.finish()
        if (foregroundHeld) foreground.release()
        foregroundHeld = false
        onActive(false)
        scope.launch { flushQuietly() }
    }

    private suspend fun flushQuietly() {
        try {
            flushRetry()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warning("워치 packet 재전송 실패: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TICK_MS = 1_000L

        // 종료 뒤 남은 샘플을 버퍼에 넣고 보내는 데 기다리는 최대 시간(초안 값). 넘으면 남은 packet은 재전송이 맡는다.
        const val DRAIN_TIMEOUT_MS = 10_000L
        val logger: Logger = Logger.getLogger(PhoneWatchMeasurement::class.java.name)
    }
}
