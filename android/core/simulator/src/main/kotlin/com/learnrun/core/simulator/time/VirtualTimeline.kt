package com.learnrun.core.simulator.time

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.tracking.MonotonicClock
import com.learnrun.core.domain.tracking.RunWaiter
import com.learnrun.core.simulator.scenario.ScenarioClock
import com.learnrun.core.simulator.scenario.ScenarioParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.Instant
import java.time.ZoneId
import java.util.PriorityQueue
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.coroutines.resume

/**
 * 가상 시간 진행기(research 3절). 시나리오의 시작 시각·시간대·monotonic 원점·부팅 횟수를 고정하고,
 * 가상 경과 ms를 기준으로 [clock]·[monotonic]·[waiter]가 모두 같은 시간을 본다.
 *
 * 진행은 [advanceReal](실제 경과 × 배속) 또는 [advanceTo]로만 한다. 목표 시각까지의 deadline은 하나도 건너뛰지 않고
 * (시각, [Phase], 등록 순서) 순서로 처리하며, 각 deadline을 처리할 때 현재 시각은 그 deadline 시각이다.
 * 일시정지 중에는 진행하지 않고 대기 잔량을 그대로 둔다.
 *
 * [settle]은 deadline 하나를 처리한 뒤 부른다. JVM 테스트는 여기서 TestDispatcher를 비워 깨운 코루틴이 다음 deadline 전에 끝나게 한다.
 * 앱 재생은 엔진이 다른 스레드에서 돌아 비울 수 없으므로 상한(실제 ms)을 준다. [waiter]의 대기에서 깨운 코루틴이 다음 대기를
 * 걸 때까지 최대 [wakeSettleMs], [handOff]로 넘긴 입력을 엔진이 다 처리할 때까지 최대 [handOffSettleMs]만큼 다음 deadline을 미룬다.
 * 그래서 한 번에 여러 초를 진행해도 엔진 1초 tick이 빠지지 않고, 같은 초의 입력이 tick보다 먼저 들어간다(T117).
 * 음성 큐처럼 깨운 뒤 다시 대기로 돌아오지 않는 코루틴도 있어 [wakeSettleMs]는 짧게 둔다(T120).
 */
class VirtualTimeline(
    private val origin: ScenarioClock,
    startAtMs: Long = 0,
    initialSpeed: Int = 1,
    private val settle: () -> Unit = {},
    private val wakeSettleMs: Long = 0,
    private val handOffSettleMs: Long = wakeSettleMs,
) {
    /** 같은 시각 안의 처리 순서. 이벤트·명령 → 입력 채널 → 엔진 tick/wake → 파생 처리·저장. */
    enum class Phase { EVENT, INPUT, TICK, DERIVED }

    fun interface Handle {
        fun cancel()
    }

    private class Deadline(
        val atMs: Long,
        val phase: Phase,
        val sequence: Long,
        val action: () -> Unit,
        val waiter: Boolean = false,
    ) {
        @Volatile
        var cancelled = false
    }

    private val lock = Any()
    private val queue =
        PriorityQueue<Deadline>(compareBy<Deadline> { it.atMs }.thenBy { it.phase.ordinal }.thenBy { it.sequence })
    private var nextSequence = 0L

    // 대기에서 깨웠지만 아직 다음 대기를 걸지 않은 코루틴
    private val wakeLock = ReentrantLock()
    private val wokenChanged = wakeLock.newCondition()
    private val woken = HashSet<Job>()

    // 다른 스레드에 넘겼지만 아직 처리를 마치지 않은 입력 수
    private var inFlight = 0

    @Volatile
    var nowMs: Long = startAtMs
        private set

    @Volatile
    var speed: Int = initialSpeed
        set(value) {
            require(value in ScenarioParser.SPEEDS) { "배속은 1, 10, 60 중 하나다: $value" }
            field = value
        }

    @Volatile
    var paused: Boolean = false

    init {
        speed = initialSpeed
    }

    /** [atMs]에 [action]을 실행한다. 이미 지난 시각은 등록할 수 없다. */
    fun schedule(
        atMs: Long,
        phase: Phase,
        action: () -> Unit,
    ): Handle = schedule(atMs, phase, waiter = false, action)

    private fun schedule(
        atMs: Long,
        phase: Phase,
        waiter: Boolean,
        action: () -> Unit,
    ): Handle {
        val deadline =
            synchronized(lock) {
                require(atMs >= nowMs) { "지난 시각($atMs < $nowMs)에는 등록할 수 없다" }
                Deadline(atMs, phase, nextSequence++, action, waiter).also { queue.add(it) }
            }
        return Handle { deadline.cancelled = true }
    }

    /** 실제 경과 시간에 배속을 곱한 만큼 진행한다. 처리한 deadline 수를 돌려준다. */
    fun advanceReal(realElapsedMs: Long): Int {
        require(realElapsedMs >= 0) { "실제 경과 시간은 음수일 수 없다" }
        if (paused) return 0
        return advanceTo(nowMs + realElapsedMs * speed)
    }

    /** [targetMs]까지 진행한다. 일시정지 중이면 진행하지 않는다. */
    fun advanceTo(targetMs: Long): Int {
        require(targetMs >= nowMs) { "가상 시간은 되돌릴 수 없다($targetMs < $nowMs)" }
        if (paused) return 0
        var processed = 0
        while (true) {
            val next =
                synchronized(lock) {
                    val head = queue.peek()
                    if (head == null || head.atMs > targetMs) {
                        null
                    } else {
                        queue.poll()
                        nowMs = head.atMs
                        head
                    }
                } ?: break
            if (next.cancelled) continue
            next.action()
            processed++
            awaitSettled()
            settle()
            // deadline 처리 중 일시정지했으면 남은 deadline은 재개 뒤 처리한다.
            if (paused) return processed
        }
        nowMs = targetMs
        return processed
    }

    /** 다음 deadline 시각. 없으면 null이다. */
    fun nextDeadlineMs(): Long? =
        synchronized(lock) {
            queue.removeIf { it.cancelled }
            queue.peek()?.atMs
        }

    /** 앱 재생: 입력 [count]건을 다른 스레드(엔진)에 넘겼다. 그만큼 [handled]가 불릴 때까지 다음 deadline을 미룬다. */
    fun handOff(count: Int) {
        if (count <= 0 || handOffSettleMs <= 0) return
        wakeLock.withLock { inFlight += count }
    }

    /** 앱 재생: [handOff]로 넘긴 입력 하나를 처리했다. */
    fun handled() {
        if (handOffSettleMs <= 0) return
        wakeLock.withLock {
            // 상한을 넘겨 놓은 입력이 늦게 끝나도 음수로 내려가지 않는다.
            inFlight = (inFlight - 1).coerceAtLeast(0)
            if (inFlight == 0) wokenChanged.signalAll()
        }
    }

    /** [waiter]의 대기에 들어가 깨우기를 기다리는 코루틴이 있다. 앱 재생은 엔진이 첫 대기를 걸 때까지 시간을 흘리지 않는 데 쓴다. */
    fun hasSleepingWaiter(): Boolean = synchronized(lock) { queue.any { it.waiter && !it.cancelled } }

    fun instantAt(atMs: Long): Instant = origin.startedAt.toInstant().plusMillis(atMs)

    val clock: Clock =
        object : Clock {
            override fun now(): Instant = instantAt(nowMs)

            override fun zoneId(): ZoneId = origin.zoneId
        }

    val monotonic: MonotonicClock =
        object : MonotonicClock {
            override fun elapsedRealtimeNanos(): Long = origin.monotonicOriginNanos + nowMs * NANOS_PER_MS

            override fun bootCount(): Int = origin.bootCount
        }

    /** runner·음성 큐의 대기와 timeout을 가상 시간에 건다. 깨우는 시점은 엔진 tick/wake 단계다. */
    val waiter: RunWaiter =
        object : RunWaiter {
            override suspend fun delay(ms: Long) {
                if (ms <= 0) return
                val job = currentCoroutineContext()[Job]
                suspendCancellableCoroutine { continuation ->
                    val handle =
                        schedule(nowMs + ms, Phase.TICK, waiter = true) {
                            woke(job)
                            continuation.resume(Unit)
                        }
                    continuation.invokeOnCancellation { handle.cancel() }
                    // 다음 deadline을 등록한 뒤에 빼야 진행기가 그 시각을 지나치지 않는다.
                    asleep(job)
                }
            }

            override suspend fun <T> withTimeoutOrNull(
                ms: Long,
                block: suspend CoroutineScope.() -> T,
            ): T? {
                if (ms <= 0) return null
                val job = currentCoroutineContext()[Job]
                return coroutineScope {
                    var timedOut = false
                    val result = async { block() }
                    val handle =
                        schedule(nowMs + ms, Phase.TICK) {
                            timedOut = true
                            result.cancel(VirtualTimeout(ms))
                        }
                    asleep(job)
                    try {
                        result.await()
                    } catch (e: CancellationException) {
                        if (timedOut) null else throw e
                    } finally {
                        handle.cancel()
                    }
                }
            }
        }

    private fun woke(job: Job?) {
        if (job == null || wakeSettleMs <= 0) return
        wakeLock.withLock { woken += job }
    }

    private fun asleep(job: Job?) {
        if (job == null || wakeSettleMs <= 0) return
        wakeLock.withLock { if (woken.remove(job)) wokenChanged.signalAll() }
    }

    // 깨운 코루틴이 모두 다음 대기를 걸거나 끝나고 넘긴 입력을 다 처리할 때까지 기다린다. 상한을 넘기면 기다리던 것은 놓고 진행한다.
    private fun awaitSettled() {
        if (wakeSettleMs <= 0 && handOffSettleMs <= 0) return
        val start = System.nanoTime()
        val wakeUntil = start + wakeSettleMs * NANOS_PER_MS
        val handOffUntil = start + handOffSettleMs * NANOS_PER_MS
        wakeLock.withLock {
            while (true) {
                woken.removeAll { !it.isActive }
                val now = System.nanoTime()
                if (now >= wakeUntil) woken.clear()
                if (now >= handOffUntil) inFlight = 0
                if (woken.isEmpty() && inFlight == 0) return
                val until = minOf(if (woken.isEmpty()) Long.MAX_VALUE else wakeUntil, if (inFlight == 0) Long.MAX_VALUE else handOffUntil)
                wokenChanged.awaitNanos(minOf(until - now, WAKE_POLL_NANOS))
            }
        }
    }

    private class VirtualTimeout(
        ms: Long,
    ) : CancellationException("가상 시간 ${ms}ms timeout")

    private companion object {
        const val NANOS_PER_MS = 1_000_000L

        // 끝난 코루틴은 알림 없이 빠지므로 이 간격으로 다시 확인한다.
        const val WAKE_POLL_NANOS = 10_000_000L
    }
}
