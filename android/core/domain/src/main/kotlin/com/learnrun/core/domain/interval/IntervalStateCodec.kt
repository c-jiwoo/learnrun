package com.learnrun.core.domain.interval

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.IntervalAdjustment
import com.learnrun.core.domain.model.run.IntervalAdjustmentReason
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalVariant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import java.util.UUID

/**
 * [IntervalRunState]를 006 `run_sessions.policyState` JSON으로 옮긴다. 006 복구는 policyInput 없이 상태를 되살리므로
 * 구성([IntervalPlan])도 같이 저장한다. 시각은 ISO 문자열, 페이스 초는 epoch ms 배열로 줄여 담는다.
 * 읽지 못하거나 검증에 실패하면 null을 돌려주고, 부르는 쪽이 처음부터 시작할지 정한다.
 */
internal object IntervalStateCodec {
    private const val VERSION = 1
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(state: IntervalRunState): String = json.encodeToString(Saved.serializer(), Saved.of(state))

    fun decode(text: String): IntervalRunState? {
        val saved = runCatching { json.decodeFromString(Saved.serializer(), text) }.getOrNull() ?: return null
        if (saved.version != VERSION) return null
        val state = runCatching { saved.toState() }.getOrNull() ?: return null
        val valid =
            state.plan.validate().isSuccess() &&
                state.progress.validate().isSuccess() &&
                state.records.size == state.plan.segments.size &&
                state.progress.segmentStatus.size == state.plan.segments.size
        return state.takeIf { valid }
    }

    private fun DomainResult<*>.isSuccess(): Boolean = this is DomainResult.Success

    @Serializable
    private class Saved(
        val version: Int,
        val plan: PlanJson,
        val progress: ProgressJson,
        val records: List<RecordJson?>,
        val paceAtMs: List<Long>,
        val pace: List<Double>,
        val warmupAnnounced: Boolean,
        val lastMovingMs: Long,
        val lastTickAt: String?,
        // U4에서 더한 값. 그 전에 저장한 상태도 읽히도록 기본값을 둔다.
        val lastDistanceMeters: Double = 0.0,
        val adjustments: List<AdjustmentJson> = emptyList(),
        val finishSuggestedAt: String? = null,
    ) {
        fun toState(): IntervalRunState {
            require(paceAtMs.size == pace.size)
            return IntervalRunState(
                plan = plan.toPlan(),
                progress = progress.toProgress(),
                records = records.map { it?.toRecord() },
                paceSeconds = paceAtMs.indices.map { PaceSecond(Instant.ofEpochMilli(paceAtMs[it]), pace[it]) },
                warmupAnnounced = warmupAnnounced,
                lastMovingMs = lastMovingMs,
                lastTickAt = lastTickAt?.let(Instant::parse),
                lastDistanceMeters = lastDistanceMeters,
                adjustments = adjustments.map { it.toAdjustment() },
                finishSuggestedAt = finishSuggestedAt?.let(Instant::parse),
            )
        }

        companion object {
            fun of(state: IntervalRunState): Saved {
                // 페이스가 없는 초는 모으지 않으므로 여기 값은 모두 있다.
                val paces = state.paceSeconds.filter { it.paceSecPerKm != null }
                return Saved(
                    version = VERSION,
                    plan = PlanJson.of(state.plan),
                    progress = ProgressJson.of(state.progress),
                    records = state.records.map { it?.let(RecordJson::of) },
                    paceAtMs = paces.map { it.at.toEpochMilli() },
                    pace = paces.map { it.paceSecPerKm!! },
                    warmupAnnounced = state.warmupAnnounced,
                    lastMovingMs = state.lastMovingMs,
                    lastTickAt = state.lastTickAt?.toString(),
                    lastDistanceMeters = state.lastDistanceMeters,
                    adjustments = state.adjustments.map(AdjustmentJson::of),
                    finishSuggestedAt = state.finishSuggestedAt?.toString(),
                )
            }
        }
    }

    @Serializable
    private class PaceJson(
        val fast: Double,
        val slow: Double,
    ) {
        fun toPace() = PaceRange(fast, slow)

        companion object {
            fun of(pace: PaceRange?) = pace?.let { PaceJson(it.fastSecPerKm, it.slowSecPerKm) }
        }
    }

    @Serializable
    private class SegmentJson(
        val index: Int,
        val kind: String,
        val plannedMs: Long,
        val targetPace: PaceJson?,
        val heartRateMin: Int?,
        val heartRateMax: Int?,
    ) {
        fun toSegment() = IntervalSegmentPlan(index, SegmentKind.valueOf(kind), plannedMs, targetPace?.toPace(), heartRateMin, heartRateMax)

        companion object {
            fun of(s: IntervalSegmentPlan) =
                SegmentJson(s.index, s.kind.name, s.plannedMs, PaceJson.of(s.targetPace), s.targetHeartRateMin, s.targetHeartRateMax)
        }
    }

    @Serializable
    private class PlanJson(
        val variant: String,
        val source: String,
        val stageTargetPace: PaceJson,
        val maxHeartRate: Int?,
        val maxHeartRateEstimated: Boolean?,
        val segments: List<SegmentJson>,
        val ruleVersion: String,
    ) {
        fun toPlan(): IntervalPlan {
            val basis =
                if (maxHeartRate != null && maxHeartRateEstimated != null) HeartRateBasis(maxHeartRate, maxHeartRateEstimated) else null
            return IntervalPlan(
                variant = IntervalVariant.valueOf(variant),
                source = IntervalSource.valueOf(source),
                stageTargetPace = stageTargetPace.toPace(),
                heartRateBasis = basis,
                segments = segments.map { it.toSegment() },
                ruleVersion = ruleVersion,
            )
        }

        companion object {
            fun of(plan: IntervalPlan) =
                PlanJson(
                    variant = plan.variant.name,
                    source = plan.source.name,
                    stageTargetPace = PaceJson(plan.stageTargetPace.fastSecPerKm, plan.stageTargetPace.slowSecPerKm),
                    maxHeartRate = plan.heartRateBasis?.maxHeartRate,
                    maxHeartRateEstimated = plan.heartRateBasis?.estimated,
                    segments = plan.segments.map(SegmentJson::of),
                    ruleVersion = plan.ruleVersion,
                )
        }
    }

    @Serializable
    private class ProgressJson(
        val currentIndex: Int,
        val segmentStartMovingMs: Long,
        val plannedMsOverride: Long?,
        val preAnnounced: Boolean,
        val paceOffsetSecPerKm: Int,
        val adjustmentCount: Int,
        val handledSignalIds: List<String>,
        val finishSuggested: Boolean,
        val segmentStatus: List<String>,
    ) {
        fun toProgress() =
            IntervalPolicyState(
                currentIndex = currentIndex,
                segmentStartMovingMs = segmentStartMovingMs,
                plannedMsOverride = plannedMsOverride,
                preAnnounced = preAnnounced,
                paceOffsetSecPerKm = paceOffsetSecPerKm,
                adjustmentCount = adjustmentCount,
                handledSignalIds = handledSignalIds.map { Id(UUID.fromString(it)) }.toSet(),
                finishSuggested = finishSuggested,
                segmentStatus = segmentStatus.map(SegmentStatus::valueOf),
            )

        companion object {
            fun of(p: IntervalPolicyState) =
                ProgressJson(
                    currentIndex = p.currentIndex,
                    segmentStartMovingMs = p.segmentStartMovingMs,
                    plannedMsOverride = p.plannedMsOverride,
                    preAnnounced = p.preAnnounced,
                    paceOffsetSecPerKm = p.paceOffsetSecPerKm,
                    adjustmentCount = p.adjustmentCount,
                    handledSignalIds = p.handledSignalIds.map { it.toString() }.sorted(),
                    finishSuggested = p.finishSuggested,
                    segmentStatus = p.segmentStatus.map { it.name },
                )
        }
    }

    @Serializable
    private class AdjustmentJson(
        val at: String,
        val reason: String,
        val signalId: String,
        val segmentIndex: Int,
        val fromPace: PaceJson?,
        val toPace: PaceJson?,
    ) {
        fun toAdjustment() =
            IntervalAdjustment(
                at = Instant.parse(at),
                reason = IntervalAdjustmentReason.valueOf(reason),
                signalId = Id(UUID.fromString(signalId)),
                segmentIndex = segmentIndex,
                fromPace = fromPace?.toPace(),
                toPace = toPace?.toPace(),
            )

        companion object {
            fun of(a: IntervalAdjustment) =
                AdjustmentJson(
                    a.at.toString(),
                    a.reason.name,
                    a.signalId.toString(),
                    a.segmentIndex,
                    PaceJson.of(a.fromPace),
                    PaceJson.of(a.toPace),
                )
        }
    }

    @Serializable
    private class RecordJson(
        val startedAt: String,
        val startMovingMs: Long,
        val startDistanceMeters: Double,
        val targetPace: PaceJson?,
        val endedAt: String?,
        val endMovingMs: Long?,
        val endDistanceMeters: Double?,
    ) {
        fun toRecord() =
            IntervalSegmentRecord(
                startedAt = Instant.parse(startedAt),
                startMovingMs = startMovingMs,
                startDistanceMeters = startDistanceMeters,
                targetPace = targetPace?.toPace(),
                endedAt = endedAt?.let(Instant::parse),
                endMovingMs = endMovingMs,
                endDistanceMeters = endDistanceMeters,
            )

        companion object {
            fun of(r: IntervalSegmentRecord) =
                RecordJson(
                    startedAt = r.startedAt.toString(),
                    startMovingMs = r.startMovingMs,
                    startDistanceMeters = r.startDistanceMeters,
                    targetPace = PaceJson.of(r.targetPace),
                    endedAt = r.endedAt?.toString(),
                    endMovingMs = r.endMovingMs,
                    endDistanceMeters = r.endDistanceMeters,
                )
        }
    }
}
