package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.fatigue.baseline.Baseline
import com.learnrun.core.domain.fatigue.baseline.BaselineTracker
import com.learnrun.core.domain.fatigue.detect.CadenceDropDetector
import com.learnrun.core.domain.fatigue.detect.FatigueCauses
import com.learnrun.core.domain.fatigue.detect.OverloadDetector
import com.learnrun.core.domain.fatigue.detect.PaceInstabilityDetector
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

/** detector가 1분 창 하나를 볼 때 받는 값. */
data class EngineTick(
    // 이번에 끝난 창.
    val window: MinuteMetric,
    // 이번 창까지 최근 창(이동 시간 순서).
    val recentWindows: List<MinuteMetric>,
    val baseline: Baseline,
    val context: FatigueContext,
)

/** detector 한 창 결과. [condition]이 [requiredMs] 이상 이어지면 신호를 연다. */
data class DetectorResult(
    val condition: Boolean,
    val requiredMs: Long,
    val causes: List<String> = emptyList(),
    val evidence: Map<String, Double> = emptyMap(),
)

/** 조건 하나를 보는 판정기. */
interface FatigueDetector {
    val kind: FatigueSignalKind

    /** 판정할 수 없는 창이면 null. 지속 시간을 늘리지도 끊지도 않는다. */
    fun evaluate(tick: EngineTick): DetectorResult?
}

/**
 * 008 판정 엔진(research 1·4절). 입력 프레임만으로 상태를 바꾸는 결정적 상태 기계다. 달리는 중에는 [step]에 5초 프레임을,
 * 재생에서는 [replay]가 [RecordFrameSource] 프레임을 같은 경로로 넣는다.
 *
 * - 판정은 1분 창이 끝날 때 그 창 단위로 한다. 창이 참이면 창 시작~끝 동안 참으로 보고 신호 시각은 창 시작 시각이다.
 * - 초반 기준이 잡히기 전 창과 시작 후 [FatigueRuleSet.warmupExcludeMs] 안 창은 판정하지 않는다.
 * - 지속 시간은 판정한 창의 이동 시간만 센다. dropped·신호 끊김 구간은 창에 들어가지 않으므로 지속 시간을 늘리지 않는다(SC-007).
 * - 같은 종류 신호가 열려 있는 동안 다른 원인이 참이 되면 새 신호를 만들지 않고 그 신호에 원인을 더한다. 한 창에서는 열기를 닫기보다
 *   먼저 처리해 막 닫히는 신호에 이어 붙인다. 닫힌 신호는 다시 열지 않는다. 원인은 [FatigueCauses.ORDER] 순서다.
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
        detectors: List<FatigueDetector> = defaultDetectors(),
        rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
    ) : this(context, detectors, rules, { _, _ -> idGenerator.newId() })

    // 판정 묶음. 페이스·케이던스 판정과 심박 판정이 각각 하나다.
    private class Lane {
        val windows = mutableListOf<MinuteMetric>()
        var judgedMs = 0L
    }

    private data class GateKey(
        val detector: Int,
    )

    private class OpenSignal(
        var signal: FatigueSignal,
        val contributors: MutableSet<GateKey>,
        var endedAt: Instant? = null,
    )

    private val windows = MinuteMetricWindows(rules = rules)
    private val baselineTracker = BaselineTracker(rules)
    private val steadyLane = Lane()
    private val gates = mutableMapOf<GateKey, PersistenceGate>()
    private val open = mutableMapOf<GateKey, OpenSignal>()
    private val closed = mutableListOf<FatigueSignal>()
    private val heartRateLane = Lane()
    private var lastHeartRateAt: Instant? = null
    private var resetHeartRateAt: Instant? = null

    // 신뢰 여부와 관계없이 마지막으로 심박을 받은 시각. 모든 입력이 끊기면 미신뢰 표본으로 연 안전 안내도 닫는다.
    private var lastAnyHeartRateAt: Instant? = null
    private var resetAnyHeartRateAt: Instant? = null

    /** 초반 기준. */
    val baseline: Baseline? get() = baselineTracker.baseline

    /** 지금까지 열린 신호와 닫힌 신호. `startedAt` 순서다. */
    val signals: List<FatigueSignal>
        get() = (closed + open.values.distinct().map { it.signal }).sortedWith(compareBy({ it.startedAt }, { it.kind }))

    fun step(frame: LiveRunFrame): SignalUpdate {
        val opened = mutableListOf<FatigueSignal>()
        val ended = mutableListOf<FatigueSignal>()
        frame.heartRate.filter { it.trusted }.maxOfOrNull { it.at }?.let {
            lastHeartRateAt = maxOf(lastHeartRateAt ?: it, it)
        }
        frame.heartRate.maxOfOrNull { it.at }?.let { lastAnyHeartRateAt = maxOf(lastAnyHeartRateAt ?: it, it) }
        val anyGap = lastAnyHeartRateAt?.plusMillis(rules.hrGapMs)?.let { !frame.at.isBefore(it) } == true
        if (anyGap && resetAnyHeartRateAt != lastAnyHeartRateAt) {
            resetAnyHeartRateAt = lastAnyHeartRateAt
            heartRateLane.windows.clear()
            detectors.forEachIndexed { index, detector ->
                if (detector is OverloadDetector) resetHeartRateGate(GateKey(index), lastAnyHeartRateAt!!, ended)
            }
        }
        val trustedGap = lastHeartRateAt?.plusMillis(rules.hrGapMs)?.let { !frame.at.isBefore(it) } == true
        if (trustedGap && resetHeartRateAt != lastHeartRateAt) {
            resetHeartRateAt = lastHeartRateAt
            heartRateLane.windows.clear()
            detectors.forEachIndexed { index, detector ->
                if (detector is OverloadDetector) resetHeartRateGate(GateKey(index), lastHeartRateAt!!, ended)
            }
        }
        windows.add(frame).forEach { window ->
            val heartRateEligible = window.startMovingMs >= rules.warmupExcludeMs
            val previous = heartRateLane.windows.lastOrNull()
            if (!heartRateEligible || previous?.endMovingMs?.let { it != window.startMovingMs } == true) {
                detectors.forEachIndexed { index, detector ->
                    if (detector is OverloadDetector) resetHeartRateGate(GateKey(index), previous?.endedAt ?: window.startedAt, ended)
                }
                heartRateLane.windows.clear()
            }
            // 입력이 모두 끊겨 닫은 뒤에는 끊기기 전 시각의 창(페이스 필터로 늦게 도착)으로 다시 열지 않는다.
            val beforeInputGap = resetAnyHeartRateAt?.let { !window.endedAt.isAfter(it) } == true
            if (heartRateEligible && !beforeInputGap && (!trustedGap || window.heartRateIrregular)) {
                heartRateLane.windows += window
                trim(heartRateLane)
                judge(heartRateLane, window, Baseline(null, 1.0, 0.0, false, 0), opened, ended, heartRateOnly = true)
            }
            judgeSteady(window, opened, ended)
        }
        return SignalUpdate(frame.at, opened, ended, open.values.distinct().map { it.signal })
    }

    /** 달리기가 끝났을 때 열린 신호를 [endedAt]으로 닫는다. */
    fun finish(endedAt: Instant): List<FatigueSignal> {
        val ended = mutableListOf<FatigueSignal>()
        gates.forEach { (key, gate) ->
            gate.close(endedAt)?.let { close(key, it.endedAt, ended) }
        }
        return ended
    }

    private fun judgeSteady(
        window: MinuteMetric,
        opened: MutableList<FatigueSignal>,
        ended: MutableList<FatigueSignal>,
    ) {
        val ready = baselineTracker.baseline
        baselineTracker.add(window)
        steadyLane.windows += window
        trim(steadyLane)
        if (ready == null || window.startMovingMs < rules.warmupExcludeMs) return
        judge(steadyLane, window, ready, opened, ended)
    }

    private fun judge(
        lane: Lane,
        window: MinuteMetric,
        baseline: Baseline,
        opened: MutableList<FatigueSignal>,
        ended: MutableList<FatigueSignal>,
        heartRateOnly: Boolean = false,
    ) {
        val start = lane.judgedMs
        val end = start + (window.endMovingMs - window.startMovingMs).coerceAtLeast(0)
        lane.judgedMs = end
        val tick = EngineTick(window, lane.windows.toList(), baseline, context)
        val opens = mutableListOf<() -> Unit>()
        val closes = mutableListOf<() -> Unit>()
        detectors.forEachIndexed { index, detector ->
            if ((detector is OverloadDetector) != heartRateOnly) return@forEachIndexed
            val key = GateKey(index)
            val result = detector.evaluate(tick)
            if (result == null) {
                if (heartRateOnly) resetHeartRateGate(key, window.startedAt, ended)
                return@forEachIndexed
            }
            if (heartRateOnly && result.condition) {
                open[key]?.let { entry ->
                    val duration = window.endMovingMs - window.startMovingMs
                    val continuousMs =
                        if (result.evidence.getValue("overloadMs") > 0) {
                            maxOf(result.evidence.getValue("overloadMs"), entry.signal.evidence.getValue("overloadMs") + duration)
                        } else {
                            0.0
                        }
                    entry.signal = entry.signal.copy(evidence = entry.signal.evidence + result.evidence + ("overloadMs" to continuousMs))
                }
            }
            val gate = gates.getOrPut(key) { PersistenceGate(rules) }
            // 창 시작과 끝에 같은 값을 넣어 창 동안 조건이 그대로였다고 본다.
            listOfNotNull(
                gate.update(window.startedAt, start, result.condition, result.requiredMs),
                gate.update(window.endedAt, end, result.condition, result.requiredMs),
            ).forEach { event ->
                when (event) {
                    is PersistenceGate.Event.Opened -> opens += { open(key, detector.kind, event.startedAt, result, opened) }
                    is PersistenceGate.Event.Closed -> closes += { close(key, event.endedAt, ended) }
                }
            }
        }
        opens.forEach { it() }
        closes.forEach { it() }
    }

    private fun resetHeartRateGate(
        key: GateKey,
        at: Instant,
        ended: MutableList<FatigueSignal>,
    ) {
        gates[key]?.close(at)?.let { close(key, it.endedAt, ended) }
        gates[key]?.reset()
    }

    private fun open(
        key: GateKey,
        kind: FatigueSignalKind,
        startedAt: Instant,
        result: DetectorResult,
        opened: MutableList<FatigueSignal>,
    ) {
        val same = open.values.firstOrNull { it.signal.kind == kind }
        if (same != null) {
            same.signal =
                same.signal.copy(
                    causes = FatigueCauses.sorted(same.signal.causes + result.causes),
                    evidence = same.signal.evidence + result.evidence,
                )
            same.contributors += key
            open[key] = same
            opened.replaceAll { if (it.id == same.signal.id) same.signal else it }
            return
        }
        val signal =
            FatigueSignal(
                id = idFactory(kind, startedAt),
                kind = kind,
                startedAt = startedAt,
                endedAt = null,
                causes = FatigueCauses.sorted(result.causes),
                evidence = result.evidence,
                sensitive = context.sensitive,
                spoken = false,
                ruleVersion = rules.version,
            )
        open[key] = OpenSignal(signal, mutableSetOf(key))
        opened += signal
    }

    // 합친 신호는 원인이 모두 풀렸을 때 가장 늦게 풀린 시각으로 닫는다.
    private fun close(
        key: GateKey,
        endedAt: Instant,
        ended: MutableList<FatigueSignal>,
    ) {
        val entry = open.remove(key) ?: return
        entry.contributors -= key
        entry.endedAt = maxOf(entry.endedAt ?: endedAt, endedAt)
        if (entry.contributors.isNotEmpty()) return
        val signal = entry.signal.copy(endedAt = maxOf(entry.signal.startedAt, entry.endedAt!!))
        closed += signal
        ended += signal
    }

    private fun trim(lane: Lane) {
        val latest = lane.windows.last().endMovingMs
        lane.windows.removeAll { it.endMovingMs < latest - MinuteMetricWindows.DEFAULT_RETAIN_MS }
    }

    companion object {
        // RFC 9562 DNS namespace에서 이름으로 만든 008 재생 신호 namespace. 시각·기기에 의존하지 않는다.
        private val REPLAY_NAMESPACE: UUID = uuidV5(UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8"), "learnrun-fatigue-signal")

        /** 휴대폰 피로 판정 detector(US1). */
        fun defaultDetectors(rules: FatigueRuleSet = FatigueRuleSet.DEFAULT): List<FatigueDetector> =
            listOf(CadenceDropDetector(rules), PaceInstabilityDetector(rules), OverloadDetector(rules))

        /** 재생 신호 id. 같은 기록을 다시 재생해도 같은 값이다. */
        fun replayId(
            runId: RunId,
            kind: FatigueSignalKind,
            startedAt: Instant,
        ): Id = Id(uuidV5(REPLAY_NAMESPACE, "$runId:$kind:${startedAt.toEpochMilli()}"))

        /** 저장 기록을 같은 판정 경로로 다시 돌린다. 끝까지 열린 신호는 열린 채로 돌려준다(닫기는 종료 계산이 한다). */
        fun replay(
            run: RunRecord,
            context: FatigueContext,
            detectors: List<FatigueDetector> = defaultDetectors(),
            rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
        ): FatigueEngine {
            val engine = FatigueEngine(context, detectors, rules) { kind, startedAt -> replayId(run.id, kind, startedAt) }
            RecordFrameSource.frames(run).forEach { frame -> engine.step(frame) }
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
