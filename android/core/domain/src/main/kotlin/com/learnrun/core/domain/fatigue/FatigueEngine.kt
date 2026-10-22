package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.fatigue.baseline.Baseline
import com.learnrun.core.domain.fatigue.baseline.BaselineTracker
import com.learnrun.core.domain.fatigue.detect.PersistenceGate
import com.learnrun.core.domain.fatigue.input.RecordFrameSource
import com.learnrun.core.domain.fatigue.window.MinuteMetricWindows
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.RunRecord
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

/** detector가 한 tick에 보는 값. */
data class EngineTick(
    val frame: LiveRunFrame,
    // 이번 tick에 끝난 1분 창.
    val newWindows: List<MinuteMetric>,
    // 최근 10분 창(이동 시간 순서).
    val recentWindows: List<MinuteMetric>,
    val baseline: Baseline,
    val context: FatigueContext,
)

/** detector 한 tick 결과. [condition]이 [requiredMs] 이상 이어지면 신호를 연다. */
data class DetectorResult(
    val condition: Boolean,
    val requiredMs: Long,
    val causes: List<String> = emptyList(),
    val evidence: Map<String, Double> = emptyMap(),
)

/** 조건 하나를 보는 판정기. 원인별 detector는 User Story phase에서 더한다. */
interface FatigueDetector {
    val kind: FatigueSignalKind

    /** 판정할 수 없는 tick이면 null. 지속 시간을 늘리지도 끊지도 않는다. */
    fun evaluate(tick: EngineTick): DetectorResult?
}

/**
 * 008 판정 엔진(research 1절). 입력 프레임만으로 상태를 바꾸는 결정적 상태 기계다. 달리는 중에는 [step]에 5초 프레임을,
 * 재생에서는 [replay]가 [RecordFrameSource] 프레임을 같은 경로로 넣는다.
 *
 * - 시작 후 [FatigueRuleSet.warmupExcludeMs](이동 시간)와 초반 기준이 잡히기 전에는 판정하지 않는다.
 * - RUNNING이 아닌 프레임과 `dropped` 프레임은 판정하지 않는다(SC-007). 지속 시간은 판정한 프레임의 시간만 센다.
 *   006은 신호 끊김도 이동 시간으로 세므로 프레임의 `movingMs`를 그대로 쓰지 않는다.
 * - detector마다 [PersistenceGate]로 신호를 열고 닫는다. 신호 id는 [idFactory]로 만든다.
 */
class FatigueEngine(
    private val context: FatigueContext,
    private val detectors: List<FatigueDetector> = emptyList(),
    private val rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
    private val idFactory: (FatigueSignalKind, Instant) -> Id,
) {
    /** 달리는 중 판정. 신호 id는 [IdGenerator]로 만든다. */
    constructor(
        context: FatigueContext,
        idGenerator: IdGenerator,
        detectors: List<FatigueDetector> = emptyList(),
        rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
    ) : this(context, detectors, rules, { _, _ -> idGenerator.newId() })

    private val windows = MinuteMetricWindows()
    private val baselineTracker = BaselineTracker(rules)

    // detector 순서와 같은 인덱스의 지속 판정. 열린 신호도 같은 인덱스로 둔다.
    private val gates = detectors.map { PersistenceGate(rules) }
    private val open = sortedMapOf<Int, FatigueSignal>()
    private val closed = mutableListOf<FatigueSignal>()

    // 판정한 프레임의 시간만 더한 시계. 지속 판정은 이 시계로 센다.
    private var judgedMs = 0L
    private var lastMovingMs = 0L

    val baseline: Baseline? get() = baselineTracker.baseline

    /** 지금까지 열린 신호와 닫힌 신호. `startedAt` 순서다. */
    val signals: List<FatigueSignal> get() = (closed + open.values).sortedWith(compareBy({ it.startedAt }, { it.kind }))

    fun step(frame: LiveRunFrame): SignalUpdate {
        val newWindows = windows.add(frame)
        newWindows.forEach { baselineTracker.add(it) }
        val baseline = baselineTracker.baseline
        val elapsed = (frame.movingMs - lastMovingMs).coerceAtLeast(0)
        lastMovingMs = frame.movingMs
        if (baseline == null || !judgeable(frame)) return SignalUpdate.none(frame.at, open.values.toList())
        judgedMs += elapsed

        val tick = EngineTick(frame, newWindows, windows.recent, baseline, context)
        val opened = mutableListOf<FatigueSignal>()
        val ended = mutableListOf<FatigueSignal>()
        detectors.forEachIndexed { index, detector ->
            val result = detector.evaluate(tick) ?: return@forEachIndexed
            when (val event = gates[index].update(frame.at, judgedMs, result.condition, result.requiredMs)) {
                is PersistenceGate.Event.Opened -> {
                    val signal = newSignal(detector.kind, event.startedAt, result)
                    open[index] = signal
                    opened += signal
                }

                is PersistenceGate.Event.Closed -> {
                    close(index, event.endedAt)?.let { ended += it }
                }

                null -> {
                    Unit
                }
            }
        }
        return SignalUpdate(frame.at, opened, ended, open.values.toList())
    }

    /** 달리기가 끝났을 때 열린 신호를 [endedAt]으로 닫는다. */
    fun finish(endedAt: Instant): List<FatigueSignal> =
        gates.indices.mapNotNull { index ->
            val event = gates[index].close(endedAt) ?: return@mapNotNull null
            close(index, event.endedAt)
        }

    private fun judgeable(frame: LiveRunFrame): Boolean =
        frame.state == FrameState.RUNNING && !frame.dropped && frame.movingMs > rules.warmupExcludeMs

    private fun newSignal(
        kind: FatigueSignalKind,
        startedAt: Instant,
        result: DetectorResult,
    ) = FatigueSignal(
        id = idFactory(kind, startedAt),
        kind = kind,
        startedAt = startedAt,
        endedAt = null,
        causes = result.causes,
        evidence = result.evidence,
        sensitive = context.sensitive,
        spoken = false,
        ruleVersion = rules.version,
    )

    private fun close(
        index: Int,
        endedAt: Instant,
    ): FatigueSignal? {
        val signal = open.remove(index) ?: return null
        return signal.copy(endedAt = endedAt).also { closed += it }
    }

    companion object {
        // RFC 9562 DNS namespace에서 이름으로 만든 008 재생 신호 namespace. 시각·기기에 의존하지 않는다.
        private val REPLAY_NAMESPACE: UUID = uuidV5(UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8"), "learnrun-fatigue-signal")

        /** 재생 신호 id. 같은 기록을 다시 재생해도 같은 값이다. */
        fun replayId(
            runId: RunId,
            kind: FatigueSignalKind,
            startedAt: Instant,
        ): Id = Id(uuidV5(REPLAY_NAMESPACE, "$runId:$kind:${startedAt.toEpochMilli()}"))

        /**
         * 저장 기록을 같은 판정 경로로 다시 돌린다. 끝까지 열린 신호는 열린 채로 돌려준다(닫기는 종료 계산이 한다).
         * "워치만" 마감과 프로세스 재시작 뒤 복원에 쓴다.
         */
        fun replay(
            run: RunRecord,
            context: FatigueContext,
            detectors: List<FatigueDetector> = emptyList(),
            rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
        ): FatigueEngine {
            val engine = FatigueEngine(context, detectors, rules) { kind, startedAt -> replayId(run.id, kind, startedAt) }
            RecordFrameSource.frames(run).forEach { engine.step(it) }
            return engine
        }

        private fun uuidV5(
            namespace: UUID,
            name: String,
        ): UUID {
            val namespaceBytes =
                ByteBuffer
                    .allocate(16)
                    .putLong(namespace.mostSignificantBits)
                    .putLong(namespace.leastSignificantBits)
                    .array()
            val digest = MessageDigest.getInstance("SHA-1")
            digest.update(namespaceBytes)
            val hash = digest.digest(name.toByteArray(Charsets.UTF_8))
            hash[6] = ((hash[6].toInt() and 0x0f) or 0x50).toByte()
            hash[8] = ((hash[8].toInt() and 0x3f) or 0x80).toByte()
            val bytes = ByteBuffer.wrap(hash)
            return UUID(bytes.long, bytes.long)
        }
    }
}
