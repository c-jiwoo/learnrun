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
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.report.MinutePaceSeries
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

/** detector가 1분 창 하나를 볼 때 받는 값. */
data class EngineTick(
    // 이번에 끝난 창.
    val window: MinuteMetric,
    // 이번 창까지 최근 창(이동 시간 순서). 인터벌 달리기는 같은 종류 구간 창만.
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
 * - 인터벌 달리기는 FAST끼리·RECOVERY끼리만 비교한다(research 8절). [onSegment]로 구간 시작을 받는다. 초반 기준은 같은 종류
 *   구간을 이어 잡지만, 지속 판정과 최근 창은 구간 하나 안에서만 본다. 다음 구간의 창이 오면 앞 구간의 열린 신호를 그 구간
 *   마지막 판정 창 끝 시각으로 닫는다.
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

    // 판정 묶음. 일반 달리기는 하나(null), 인터벌은 구간 종류마다 하나.
    private class Lane {
        val windows = mutableListOf<MinuteMetric>()
        var judgedMs = 0L
        var baseline: Baseline? = null

        // 인터벌 레인만. 기준을 잡는 창(구간을 이어서), 지금 보는 구간 번호와 그 구간 마지막 판정 창 끝 시각.
        val baselineWindows = mutableListOf<MinuteMetric>()
        var segmentIndex = -1
        var lastJudgedEnd: Instant? = null
    }

    private data class GateKey(
        val detector: Int,
        val lane: IntervalKind?,
    )

    private class OpenSignal(
        var signal: FatigueSignal,
        val contributors: MutableSet<GateKey>,
        var endedAt: Instant? = null,
    )

    private val windows = MinuteMetricWindows(rules = rules)
    private val baselineTracker = BaselineTracker(rules)
    private val lanes = mutableMapOf<IntervalKind?, Lane>()
    private val gates = mutableMapOf<GateKey, PersistenceGate>()
    private val open = mutableMapOf<GateKey, OpenSignal>()
    private val closed = mutableListOf<FatigueSignal>()
    private val interval = context.runKind == RunKind.INTERVAL
    private val heartRateLane = Lane()
    private var lastHeartRateAt: Instant? = null
    private var resetHeartRateAt: Instant? = null

    // 신뢰 여부와 관계없이 마지막으로 심박을 받은 시각. 모든 입력이 끊기면 미신뢰 표본으로 연 안전 안내도 닫는다.
    private var lastAnyHeartRateAt: Instant? = null
    private var resetAnyHeartRateAt: Instant? = null

    // 인터벌 구간 시작. 시각 순서다.
    private val segments = mutableListOf<Pair<IntervalKind?, Instant>>()

    /** 일반 달리기의 초반 기준. 인터벌 달리기는 [laneBaseline]으로 본다. */
    val baseline: Baseline? get() = baselineTracker.baseline

    fun laneBaseline(kind: IntervalKind): Baseline? = lanes[kind]?.baseline

    /** 지금까지 열린 신호와 닫힌 신호. `startedAt` 순서다. */
    val signals: List<FatigueSignal>
        get() = (closed + open.values.distinct().map { it.signal }).sortedWith(compareBy({ it.startedAt }, { it.kind }))

    /** 007 구간이 바뀌었을 때 부른다. [kind]가 null이면 구간이 끝났다(쿨다운 이후). */
    fun onSegment(
        kind: IntervalKind?,
        startedAt: Instant,
    ) {
        if (segments.lastOrNull()?.second?.isAfter(startedAt) == true) return
        segments += kind to startedAt
    }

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
                if (detector is OverloadDetector) resetHeartRateGate(GateKey(index, null), lastAnyHeartRateAt!!, ended)
            }
        }
        val trustedGap = lastHeartRateAt?.plusMillis(rules.hrGapMs)?.let { !frame.at.isBefore(it) } == true
        if (trustedGap && resetHeartRateAt != lastHeartRateAt) {
            resetHeartRateAt = lastHeartRateAt
            heartRateLane.windows.clear()
            detectors.forEachIndexed { index, detector ->
                if (detector is OverloadDetector) resetHeartRateGate(GateKey(index, null), lastHeartRateAt!!, ended)
            }
        }
        windows.add(frame).forEach { window ->
            val heartRateEligible = window.startMovingMs >= rules.warmupExcludeMs && (!interval || segmentKindOf(window) != null)
            val previous = heartRateLane.windows.lastOrNull()
            if (!heartRateEligible || previous?.endMovingMs?.let { it != window.startMovingMs } == true) {
                detectors.forEachIndexed { index, detector ->
                    if (detector is OverloadDetector) resetHeartRateGate(GateKey(index, null), previous?.endedAt ?: window.startedAt, ended)
                }
                heartRateLane.windows.clear()
            }
            // 입력이 모두 끊겨 닫은 뒤에는 끊기기 전 시각의 창(페이스 필터로 늦게 도착)으로 다시 열지 않는다.
            val beforeInputGap = resetAnyHeartRateAt?.let { !window.endedAt.isAfter(it) } == true
            if (heartRateEligible && !beforeInputGap && (!trustedGap || window.heartRateIrregular)) {
                heartRateLane.windows += window
                trim(heartRateLane)
                judge(null, heartRateLane, window, Baseline(null, 1.0, 0.0, false, 0), opened, ended, heartRateOnly = true)
            }
            if (interval) judgeInterval(window, opened, ended) else judgeSteady(window, opened, ended)
        }
        return SignalUpdate(frame.at, opened, ended, open.values.distinct().map { it.signal })
    }

    /** 달리기가 끝났을 때 열린 신호를 [endedAt]으로 닫는다. 인터벌 구간 신호는 그 구간 마지막 판정 창 끝 시각으로 닫는다. */
    fun finish(endedAt: Instant): List<FatigueSignal> {
        val ended = mutableListOf<FatigueSignal>()
        gates.forEach { (key, gate) ->
            val at = key.lane?.let { lanes[it]?.lastJudgedEnd } ?: endedAt
            gate.close(minOf(at, endedAt))?.let { close(key, it.endedAt, ended) }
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
        val lane = lanes.getOrPut(null) { Lane() }
        lane.windows += window
        trim(lane)
        if (ready == null || window.startMovingMs < rules.warmupExcludeMs) return
        judge(null, lane, window, ready, opened, ended)
    }

    private fun judgeInterval(
        window: MinuteMetric,
        opened: MutableList<FatigueSignal>,
        ended: MutableList<FatigueSignal>,
    ) {
        // 뒤 구간의 창이 오면 앞 구간 레인을 끊는다. 판정하지 않는 창(전환 앞뒤·회복·쿨다운)도 구간이 지났다는 표시다.
        val segmentIndex = segments.indexOfLast { !it.second.isAfter(window.startedAt) }
        lanes.forEach { (kind, lane) -> if (kind != null && lane.segmentIndex in 0 until segmentIndex) endSegment(kind, lane, ended) }
        if (window.startMovingMs < rules.warmupExcludeMs) return
        val kind = segmentKindOf(window) ?: return
        val lane = lanes.getOrPut(kind) { Lane() }
        lane.segmentIndex = segmentIndex
        val ready = lane.baseline
        if (ready == null) {
            lane.baselineWindows += window
            val needed = (rules.intervalBaselineMs / MinutePaceSeries.WINDOW_MS).toInt()
            val paced = lane.baselineWindows.filter { it.judgedPaceSecPerKm != null }
            if (paced.size >= needed) lane.baseline = baselineOf(paced.take(needed))
            return
        }
        lane.windows += window
        trim(lane)
        lane.lastJudgedEnd = window.endedAt
        judge(kind, lane, window, ready, opened, ended)
    }

    // 구간이 끝난 레인의 열린 신호를 닫고 지속 판정·최근 창을 비운다. 기준은 남긴다.
    private fun endSegment(
        kind: IntervalKind,
        lane: Lane,
        ended: MutableList<FatigueSignal>,
    ) {
        val endedAt = lane.lastJudgedEnd
        gates.filterKeys { it.lane == kind }.forEach { (key, gate) ->
            val event = if (endedAt != null) gate.close(endedAt) else null
            gate.reset()
            event?.let { close(key, it.endedAt, ended) }
        }
        lane.windows.clear()
        lane.segmentIndex = -1
        lane.lastJudgedEnd = null
    }

    // 창 전체가 FAST·RECOVERY 구간 하나 안에 있고 전환 앞뒤 intervalTransitionExcludeMs 밖이면 그 종류.
    private fun segmentKindOf(window: MinuteMetric): IntervalKind? {
        val index = segments.indexOfLast { !it.second.isAfter(window.startedAt) }
        if (index < 0) return null
        val (kind, startedAt) = segments[index]
        if (kind != IntervalKind.FAST && kind != IntervalKind.RECOVERY) return null
        val margin = rules.intervalTransitionExcludeMs
        if (window.startedAt.isBefore(startedAt.plusMillis(margin))) return null
        val next = segments.getOrNull(index + 1)?.second
        if (next != null && window.endedAt.plusMillis(margin).isAfter(next)) return null
        return kind
    }

    private fun judge(
        laneKey: IntervalKind?,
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
            val key = GateKey(index, laneKey)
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

    private fun baselineOf(windows: List<MinuteMetric>): Baseline {
        val paces = windows.map { it.judgedPaceSecPerKm!! }
        val cadences = windows.mapNotNull { it.cadenceSpm }
        return Baseline(
            cadenceSpm = cadences.takeIf { it.isNotEmpty() }?.average(),
            paceSecPerKm = paces.average(),
            paceRangeSecPerKm = paces.max() - paces.min(),
            gapAvailable = windows.all { it.gapPaceSecPerKm != null },
            windowCount = windows.size,
        )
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

        /**
         * 저장 기록을 같은 판정 경로로 다시 돌린다. 끝까지 열린 신호는 열린 채로 돌려준다(닫기는 종료 계산이 한다).
         * 인터벌 구간은 001 `intervals`의 시작 시각을 프레임 시각에 맞춰 [onSegment]로 넣는다.
         */
        fun replay(
            run: RunRecord,
            context: FatigueContext,
            detectors: List<FatigueDetector> = defaultDetectors(),
            rules: FatigueRuleSet = FatigueRuleSet.DEFAULT,
        ): FatigueEngine {
            val engine = FatigueEngine(context, detectors, rules) { kind, startedAt -> replayId(run.id, kind, startedAt) }
            val segments = segmentsOf(run).toMutableList()
            RecordFrameSource.frames(run).forEach { frame ->
                while (segments.isNotEmpty() && !segments.first().second.isAfter(frame.at)) {
                    val (kind, startedAt) = segments.removeAt(0)
                    engine.onSegment(kind, startedAt)
                }
                engine.step(frame)
            }
            return engine
        }

        /** 저장 기록의 인터벌 구간을 [onSegment] 입력으로 바꾼다. 마지막 구간이 끝나면 null 구간을 넣는다. */
        fun segmentsOf(run: RunRecord): List<Pair<IntervalKind?, Instant>> {
            val intervals =
                run.tracking.intervals
                    .orEmpty()
                    .filter { it.startedAt != null }
                    .sortedBy { it.startedAt }
            val starts = intervals.map { it.kind to it.startedAt!! }
            val lastEnd = intervals.lastOrNull()?.endedAt ?: return starts
            return starts + (null to lastEnd)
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
