package com.learnrun.feature.fatigue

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
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.port.RunRepository
import com.learnrun.core.domain.port.TrackingPatch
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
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
 * - 신호가 열리고 닫힐 때 [FatigueSignalFeed]에 한 번씩 내고 001 `appendTracking`으로 저장한다.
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
        private var active: Active? = null

        private class Active(
            val runId: RunId,
            val engine: FatigueEngine,
            val assembler: LiveFrameAssembler,
            val policy: CoachingPolicy,
            val jobs: MutableList<Job> = mutableListOf(),
            val tickets: MutableMap<GuidanceTicket, CoachingDecision> = mutableMapOf(),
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
                is RunEvent.Started -> begin(event.runId)
                is RunEvent.Finished -> finish()
                is RunEvent.SamplesDropped -> lock.withLock { active?.assembler?.markDropped() }
                else -> Unit
            }
        }

        private suspend fun begin(runId: RunId) {
            finish()
            val snapshot = reader.snapshot.value
            if (snapshot?.mode == RunMode.WATCH) return
            val context = contexts.load(runId).getOrNull() ?: return
            val run = runs.observe(runId).first()
            val stored = run?.tracking?.fatigueSignals.orEmpty()
            val engine =
                FatigueEngine(context, FatigueEngine.defaultDetectors(rules), rules) { kind, startedAt ->
                    stored.firstOrNull { it.kind == kind && it.startedAt == startedAt }?.id ?: ids.newId()
                }
            // 중간 저장된 기록이 있으면 재생해 엔진 상태를 되살린다.
            if (run != null && run.tracking.movingMs > 0) {
                val replaySegments = FatigueEngine.segmentsOf(run).toMutableList()
                RecordFrameSource.frames(run).forEach { frame ->
                    while (replaySegments.isNotEmpty() && !replaySegments.first().second.isAfter(frame.at)) {
                        val (kind, startedAt) = replaySegments.removeAt(0)
                        engine.onSegment(kind, startedAt)
                    }
                    engine.step(frame)
                }
            }
            val session =
                Active(
                    runId = runId,
                    engine = engine,
                    assembler = LiveFrameAssembler(cadenceSource = snapshot?.cadenceSource),
                    policy = CoachingPolicy(context.experience, rules),
                )
            stored.forEach { session.signals[it.id] = it }
            feed.reset(runId, stored)
            lock.withLock { active = session }
            session.jobs += scope.launch { reader.samples.collect { onSample(session, it) } }
            session.jobs += scope.launch { voice.results.collect { onResult(session, it) } }
            session.jobs +=
                scope.launch {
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

        /** 구독을 끊고 메모리만 정리한다. */
        suspend fun finish() {
            val session = lock.withLock { active.also { active = null } } ?: return
            session.jobs.forEach { it.cancel() }
        }

        private suspend fun onSample(
            session: Active,
            sample: RunSample,
        ) {
            lock.withLock {
                if (active !== session) return
                session.lastSampleAt = sample.at
                val frame = session.assembler.add(sample) ?: return
                val update = session.engine.step(frame)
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
                feed.publish(session.runId, merged)
                persist(session.runId, merged)
            }
            // 열린 신호에 원인이 더해졌으면 상태만 바꾼다.
            update.active.filter { session.signals[it.id] != null && session.signals[it.id]!!.causes != it.causes }.forEach { signal ->
                val merged = signal.copy(spoken = session.signals[signal.id]!!.spoken)
                session.signals[merged.id] = merged
                feed.update(session.runId, merged)
                persist(session.runId, merged)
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
            session.tickets[ticket] = decision
        }

        private suspend fun onResult(
            session: Active,
            result: GuidanceResult,
        ) {
            lock.withLock {
                if (active !== session) return
                val decision = session.tickets.remove(result.ticket) ?: return
                when (result) {
                    is GuidanceResult.Spoken -> {
                        session.policy.onSpoken(decision, result.at)
                        val signal = session.signals[decision.triggerSignalId] ?: return
                        if (signal.spoken) return
                        val spoken = signal.copy(spoken = true)
                        session.signals[spoken.id] = spoken
                        feed.update(session.runId, spoken)
                        persist(session.runId, spoken)
                    }

                    is GuidanceResult.Skipped -> {
                        session.policy.onSkipped(decision, result.reason)
                    }
                }
            }
        }

        // 006 중간 저장과 같은 patch로 신호만 더한다. 수치는 저장된 현재 값을 그대로 실어 바꾸지 않는다.
        private suspend fun persist(
            runId: RunId,
            signal: FatigueSignal,
        ) {
            val tracking = runs.observe(runId).first()?.tracking ?: return
            runs.appendTracking(runId, tracking.patchWith(signal))
        }

        private fun Tracking.patchWith(signal: FatigueSignal) =
            TrackingPatch(
                elapsedMs = elapsedMs,
                movingMs = movingMs,
                maxContinuousMovingMs = maxContinuousMovingMs,
                durationGoalAchieved = durationGoalAchieved,
                distanceMeters = distanceMeters,
                averagePaceSecPerKm = averagePaceSecPerKm,
                stepCount = stepCount,
                fatigueSignals = listOf(signal),
            )
    }
