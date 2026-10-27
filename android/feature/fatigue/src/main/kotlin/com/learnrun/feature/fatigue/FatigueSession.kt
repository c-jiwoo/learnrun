package com.learnrun.feature.fatigue

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.fatigue.CoachingDecision
import com.learnrun.core.domain.fatigue.FatigueEngine
import com.learnrun.core.domain.fatigue.FatigueRuleSet
import com.learnrun.core.domain.fatigue.SignalUpdate
import com.learnrun.core.domain.fatigue.coaching.CoachingPolicy
import com.learnrun.core.domain.fatigue.input.LiveFrameAssembler
import com.learnrun.core.domain.fatigue.input.RecordFrameSource
import com.learnrun.core.domain.interval.IntervalSegmentsReader
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.tracking.GuidanceRequest
import com.learnrun.core.domain.tracking.GuidanceResult
import com.learnrun.core.domain.tracking.GuidanceSource
import com.learnrun.core.domain.tracking.GuidanceTicket
import com.learnrun.core.domain.tracking.MetronomeRequests
import com.learnrun.core.domain.tracking.MetronomeSource
import com.learnrun.core.domain.tracking.RunEvent
import com.learnrun.core.domain.tracking.RunSample
import com.learnrun.core.domain.tracking.RunSessionReader
import com.learnrun.core.domain.tracking.SkipReason
import com.learnrun.core.domain.tracking.VoiceGuidance
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Qualifier
import javax.inject.Singleton

/** [FatigueSession]이 구독을 돌리는 앱 범위 scope. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class FatigueScope

/**
 * 달리는 중 피로 판정·코칭(contracts/live-coaching.md "세션 수명"). 앱 시작 때 [install]로 006 `RunSessionReader.events`를 구독한다.
 *
 * - `Started`에서 [FatigueContextLoader]로 맥락을 고정하고 1Hz 샘플을 5초 프레임으로 묶어 [FatigueEngine]에 넣는다. "워치만"이면 세션을 만들지 않는다.
 * - 신호가 열리고 닫힐 때 [FatigueSignalFeed]에 한 번씩 내고 001 `appendFatigueSignals`로 저장한다.
 * - [CoachingPolicy]가 고른 안내를 006 [VoiceGuidance]에 요청한다. `fatigue.cadence`면 먼저 메트로놈을 요청한다.
 *   `Spoken`이면 신호를 `spoken=true`로 바꾼다. 만료 시각(판정 + 10초)이 지난 안내는 요청하지 않는다.
 * - 프로세스가 다시 떠 중간 저장된 기록이 있으면 그 기록을 재생해 엔진 상태를 되살린다. 저장된 신호는 같은 id를 쓴다.
 * - `Finished`에서 구독을 끊고 메모리만 정리한다. 열린 신호 닫기와 판정 요약 저장은 `FatigueFinalizer`가 한다.
 */
@Singleton
class FatigueSession
    @Inject
    constructor(
        private val reader: RunSessionReader,
        private val segments: IntervalSegmentsReader,
        private val voice: VoiceGuidance,
        private val metronome: MetronomeRequests,
        private val runs: RunRepository,
        private val contexts: FatigueContextLoader,
        private val feed: FatigueSignalFeed,
        private val ids: IdGenerator,
        @FatigueScope private val scope: CoroutineScope,
    ) {
        private val rules = FatigueRuleSet.DEFAULT
        private val lock = Mutex()
        private var installed: Job? = null

        @Volatile private var active: Active? = null

        @Volatile private var initializing: Job? = null

        @Volatile private var initializingRunId: RunId? = null
        private var generation = 0L
        private val samplesDropped = AtomicBoolean()

        private class Pending(
            val decision: CoachingDecision,
            val timeout: Job,
        )

        private class Active(
            val runId: RunId,
            val engine: FatigueEngine,
            val assembler: LiveFrameAssembler,
            val policy: CoachingPolicy,
            val jobs: MutableList<Job> = mutableListOf(),
            val tickets: MutableMap<GuidanceTicket, Pending> = mutableMapOf(),
            val pendingSignals: MutableMap<Id, FatigueSignal> = mutableMapOf(),
            // 지금까지 본 신호(발화 여부 포함). 엔진이 닫는 신호에 발화 여부를 옮긴다.
            val signals: MutableMap<Id, FatigueSignal> = mutableMapOf(),
            var lastSampleAt: Instant? = null,
        )

        /** 앱 시작 때 한 번 부른다. */
        fun install() {
            if (installed != null) return
            installed = scope.launch { reader.events.collect { onEvent(it) } }
        }

        private suspend fun onEvent(event: RunEvent) {
            when (event) {
                is RunEvent.Started -> {
                    start(event.runId)
                }

                is RunEvent.Finished -> {
                    finish(event.runId)
                }

                is RunEvent.SamplesDropped -> {
                    samplesDropped.set(true)
                }

                else -> {
                    Unit
                }
            }
        }

        private suspend fun start(runId: RunId) {
            stop(preserveRunId = runId)
            lock.withLock {
                val version = generation
                initializingRunId = runId
                val job = scope.launch(start = CoroutineStart.LAZY) { begin(runId, version) }
                initializing = job
                job.start()
            }
        }

        private suspend fun begin(
            runId: RunId,
            version: Long,
        ) {
            try {
                initialize(runId, version)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // 초기화 실패가 이벤트 수집기를 죽이지 않게 한다. 다음 Started에서 다시 시도한다.
            } finally {
                if (currentCoroutineContext().isActive) {
                    lock.withLock {
                        if (generation == version && initializingRunId == runId) {
                            initializingRunId = null
                            initializing = null
                            feed.finish(runId)
                        }
                    }
                }
            }
        }

        private suspend fun initialize(
            runId: RunId,
            version: Long,
        ) {
            // Started는 snapshot보다 먼저 올 수 있다. null을 PHONE으로 해석하지 않고 저장된 출발 모드를 확인한다.
            val snapshot = reader.snapshot.value?.takeIf { it.runId == runId }
            if (snapshot?.mode == RunMode.WATCH) return
            val context = contexts.load(runId).getOrNull() ?: return
            val run = runs.observe(runId).first() ?: return
            if (!run.inProgress || run.mode == RunMode.WATCH) return
            val stored = run.tracking.fatigueSignals
            val engine =
                FatigueEngine(context, FatigueEngine.defaultDetectors(rules), rules) { kind, startedAt ->
                    stored.firstOrNull { it.kind == kind && it.startedAt == startedAt }?.id ?: ids.newId()
                }
            // 중간 저장된 기록이 있으면 재생해 엔진 상태를 되살린다.
            var replayedUntil: Instant? = null
            if (run.tracking.movingMs > 0) {
                val replaySegments = FatigueEngine.segmentsOf(run).toMutableList()
                RecordFrameSource.frames(run).forEachIndexed { index, frame ->
                    currentCoroutineContext().ensureActive()
                    if (index % 64 == 0) yield()
                    while (replaySegments.isNotEmpty() && !replaySegments.first().second.isAfter(frame.at)) {
                        val (kind, startedAt) = replaySegments.removeAt(0)
                        engine.onSegment(kind, startedAt)
                    }
                    engine.step(frame)
                    replayedUntil = frame.at
                }
            }
            val session =
                Active(
                    runId = runId,
                    engine = engine,
                    assembler = LiveFrameAssembler(cadenceSource = snapshot?.cadenceSource),
                    policy = CoachingPolicy(context.experience, rules),
                    lastSampleAt = replayedUntil,
                )
            stored.forEach { session.signals[it.id] = it }
            session.policy.restore(stored, run.tracking.voiceLogs)
            lock.withLock {
                currentCoroutineContext().ensureActive()
                if (generation != version || initializingRunId != runId) return
                if (reader.snapshot.value
                        ?.takeIf { it.runId == runId }
                        ?.mode == RunMode.WATCH
                ) {
                    return
                }
                feed.reset(runId, stored)
                active = session
                initializingRunId = null
                initializing = null
                // 결과 구독을 먼저 열어 즉시 반환되는 Skipped도 받는다.
                session.jobs += scope.launch(start = CoroutineStart.UNDISPATCHED) { voice.results.collect { onResult(session, it) } }
                session.jobs += scope.launch(start = CoroutineStart.UNDISPATCHED) { reader.samples.collect { onSample(session, it) } }
                session.jobs +=
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        segments.current.collect { segment ->
                            lock.withLock {
                                when {
                                    segment != null -> engine.onSegment(segment.kind, segment.startedAt)

                                    // 쿨다운이 끝나 구간이 없어졌다. 마지막 샘플 시각을 구간 끝으로 본다.
                                    session.lastSampleAt != null -> engine.onSegment(null, session.lastSampleAt!!)
                                }
                            }
                        }
                    }
            }
        }

        /** 구독을 끊고 메모리만 정리한다. */
        suspend fun finish(runId: RunId? = null) = stop(runId)

        private suspend fun stop(
            runId: RunId? = null,
            preserveRunId: RunId? = null,
        ) {
            if (runId != null && active?.runId != runId && initializingRunId != runId) return
            // emit·저장으로 suspend 중인 샘플 수집기도 취소해야 lock을 기다리며 종료가 막히지 않는다.
            initializing?.cancel()
            active?.jobs?.forEach { it.cancel() }
            lock.withLock {
                generation++
                initializingRunId?.let { if (it != preserveRunId) feed.finish(it) }
                initializing = null
                initializingRunId = null
                samplesDropped.set(false)
                active?.let { session ->
                    session.tickets.values.forEach { it.timeout.cancel() }
                    session.jobs.forEach { it.cancel() }
                    if (session.runId != preserveRunId) feed.finish(session.runId)
                }
                active = null
            }
        }

        private suspend fun onSample(
            session: Active,
            sample: RunSample,
        ) {
            lock.withLock {
                if (active !== session) return
                if (session.lastSampleAt?.let { !sample.at.isAfter(it) } == true) return
                session.lastSampleAt = sample.at
                if (samplesDropped.getAndSet(false)) session.assembler.markDropped()
                val frame = session.assembler.add(sample) ?: return
                val update = session.engine.step(frame)
                flushPending(session)
                publish(session, update)
                coach(session, frame.at, update.active.map { session.signals[it.id] ?: it })
            }
        }

        private suspend fun publish(
            session: Active,
            update: SignalUpdate,
        ) {
            (update.opened + update.closed).forEach { signal ->
                val spoken = session.signals[signal.id]?.spoken == true
                val merged = signal.copy(spoken = spoken || signal.spoken)
                session.signals[merged.id] = merged
                persist(session, merged)
                feed.publish(session.runId, merged)
            }
            // 과강도 지속 시간이 늘어 멈춤 안내로 바뀌는 경우도 반영한다.
            update.active
                .filter {
                    val previous = session.signals[it.id]
                    previous != null && (previous.causes != it.causes || previous.evidence != it.evidence)
                }.forEach { signal ->
                    val merged = signal.copy(spoken = session.signals[signal.id]!!.spoken)
                    session.signals[merged.id] = merged
                    feed.update(session.runId, merged)
                    persist(session, merged)
                }
        }

        private suspend fun coach(
            session: Active,
            now: Instant,
            open: List<FatigueSignal>,
        ) {
            val decision = session.policy.decide(now, open) ?: return
            val expiresAfterMs = decision.decidedAt.toEpochMilli() + rules.speechDeadlineMs - now.toEpochMilli()
            if (expiresAfterMs <= 0) {
                session.policy.onSkipped(decision, SkipReason.EXPIRED)
                return
            }
            try {
                if (decision.metronomeRequested) metronome.requestOn(MetronomeSource.FATIGUE, decision.triggerSignalId)
                val ticket =
                    voice.request(
                        GuidanceRequest(
                            phraseKey = decision.phraseKey,
                            source = GuidanceSource.FATIGUE,
                            expiresAfterMs = expiresAfterMs,
                            triggerSignalId = decision.triggerSignalId,
                            metronomeRequested = decision.metronomeRequested,
                            dedupeKey = "fatigue:${decision.phraseKey}",
                        ),
                    )
                val timeout =
                    scope.launch(start = CoroutineStart.LAZY) {
                        delay(expiresAfterMs + RESULT_GRACE_MS)
                        lock.withLock {
                            if (active !== session) return@withLock
                            val pending = session.tickets.remove(ticket) ?: return@withLock
                            session.policy.onSkipped(pending.decision, SkipReason.EXPIRED)
                        }
                    }
                session.tickets[ticket] = Pending(decision, timeout)
                timeout.start()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                session.policy.onSkipped(decision, SkipReason.TTS_UNAVAILABLE, now)
            }
        }

        private suspend fun onResult(
            session: Active,
            result: GuidanceResult,
        ) {
            lock.withLock {
                if (active !== session) return
                val pending = session.tickets.remove(result.ticket) ?: return
                pending.timeout.cancel()
                val decision = pending.decision
                when (result) {
                    is GuidanceResult.Spoken -> {
                        session.policy.onSpoken(decision, result.at)
                        val signal = session.signals[decision.triggerSignalId] ?: return
                        if (signal.spoken) return
                        val spoken = signal.copy(spoken = true)
                        session.signals[spoken.id] = spoken
                        feed.update(session.runId, spoken)
                        persist(session, spoken)
                    }

                    is GuidanceResult.Skipped -> {
                        session.policy.onSkipped(decision, result.reason, session.lastSampleAt ?: decision.decidedAt)
                    }
                }
            }
        }

        // 저장소 트랜잭션에서 신호만 갱신해 006 중간 저장의 진행 수치를 덮어쓰지 않는다.
        private suspend fun persist(
            session: Active,
            signal: FatigueSignal,
        ) {
            session.pendingSignals[signal.id] = signal
            flushPending(session)
        }

        private suspend fun flushPending(session: Active) {
            if (session.pendingSignals.isEmpty()) return
            try {
                val signals = session.pendingSignals.values.toList()
                if (runs.appendFatigueSignals(session.runId, signals) is DomainResult.Success) session.pendingSignals.clear()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // 일시 저장 실패는 다음 frame에 재시도한다. 최신 신호 상태가 id별로 남아 있다.
            }
        }

        private companion object {
            const val RESULT_GRACE_MS = 1_000L
        }
    }
