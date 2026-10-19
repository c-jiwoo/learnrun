package com.learnrun.run

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonMappingException
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.learnrun.shared.contract.ContractVersion
import com.learnrun.shared.error.BusinessRuleException
import com.learnrun.shared.error.ConflictException
import com.learnrun.shared.error.ErrorCodes
import com.learnrun.shared.error.ValidationException
import com.learnrun.shared.event.RunSection
import com.learnrun.shared.model.Axis
import com.learnrun.shared.model.Goal
import com.learnrun.shared.model.PaceRange
import com.learnrun.stage.RunKind
import org.springframework.stereotype.Component
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.reflect.KClass
import kotlin.reflect.KType
import kotlin.reflect.full.memberProperties
import kotlin.reflect.full.primaryConstructor

/** 형식 검사를 통과한 영역 payload. [present]는 payload JSON에 실제로 있던 최상위 키다. */
sealed interface RunPayload {
    val section: RunSection
    val present: Set<String>
}

data class StartPayload(
    val value: RunStart,
    override val present: Set<String>,
) : RunPayload {
    override val section get() = RunSection.START
}

data class TrackingPayload(
    val value: Tracking,
    override val present: Set<String>,
) : RunPayload {
    override val section get() = RunSection.TRACKING
}

data class ReportPayload(
    val value: Report,
    override val present: Set<String>,
) : RunPayload {
    override val section get() = RunSection.REPORT
}

data class JudgementPayload(
    val value: Judgement,
    override val present: Set<String>,
) : RunPayload {
    override val section get() = RunSection.JUDGEMENT
}

data class ParsedMutation(
    val mutation: RunMutation,
    val payload: RunPayload,
)

/** 종료 뒤 tracking 보충 묶음(data-model 16절). 값은 runs.supplemented_groups에 남긴다. */
enum class SupplementGroup(
    val fields: Set<String>,
) {
    // 009. 짝인 gapSource는 Report에 저장한다.
    GAP(setOf("gapSplits")),

    // 008
    FATIGUE(setOf("fatigueSignals", "fatigueEvaluation")),
}

sealed interface TrackingChange {
    data object Unchanged : TrackingChange

    /** 아직 종료되지 않았거나 처음 쓰는 tracking. 영역 전체를 바꾼다. */
    data object Replaced : TrackingChange

    data class Supplemented(
        val group: SupplementGroup,
    ) : TrackingChange
}

/**
 * run payload 검사(openapi run schema, data-model 5·6·12·16·17절).
 * - [validate]: 상태와 무관한 형식·값 검사. 위반은 400이고 batch 전체를 받지 않는다.
 * - check*Change, [checkAgainstStart]: 저장된 값과 비교하는 전이 검사. 위반은 409(확정 값 변경)나 422다.
 */
@Component
class RunPayloadValidator(
    objectMapper: ObjectMapper,
) {
    private val mapper: ObjectMapper =
        objectMapper
            .copy()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)

    fun validate(batch: RunBatch): List<ParsedMutation> {
        val issues = mutableListOf<String>()
        if (!ContractVersion.isSupported(batch.contractVersion)) issues += "contractVersion must be one of ${ContractVersion.SUPPORTED}"
        if (batch.items.isEmpty() || batch.items.size > MAX_ITEMS) issues += "items must have 1..$MAX_ITEMS entries"
        if (issues.isNotEmpty()) fail(issues)
        val parsed =
            batch.items.mapIndexedNotNull { i, item ->
                val path = "items[$i]"
                if (item.baseRevision < 0) issues += "$path.baseRevision must be >= 0"
                parse(item.section, item.payload, "$path.payload", issues)?.let { ParsedMutation(item, it) }
            }
        if (issues.isNotEmpty()) fail(issues)
        return parsed
    }

    private fun parse(
        section: RunSection,
        node: JsonNode,
        path: String,
        issues: MutableList<String>,
    ): RunPayload? {
        if (!node.isObject) {
            issues += "$path must be an object"
            return null
        }
        val type =
            when (section) {
                RunSection.START -> RunStart::class
                RunSection.TRACKING -> Tracking::class
                RunSection.REPORT -> Report::class
                RunSection.JUDGEMENT -> Judgement::class
            }
        val value =
            try {
                mapper.treeToValue(node, type.java)
            } catch (e: JsonMappingException) {
                issues += "$path${jsonPath(e)}: ${e.originalMessage.lineSequence().first()}"
                return null
            }
        val before = issues.size
        checkPresence(node, type, path, issues)
        if (issues.size > before) return null
        val present = node.fieldNames().asSequence().toSet()
        return when (value) {
            is RunStart -> StartPayload(normalize(value).also { checkStart(path, it, issues) }, present)
            is Tracking -> TrackingPayload(normalize(value).also { checkTracking(path, it, issues) }, present)
            is Report -> ReportPayload(value.also { checkReport(path, it, issues) }, present)
            is Judgement -> JudgementPayload(value.also { checkJudgement(path, it, issues) }, present)
            else -> error("unexpected payload type")
        }
    }

    // 1.0.0 painArea는 한 항목짜리 painAreas로 읽는다(data-model 12절).
    private fun normalize(start: RunStart): RunStart {
        val checkIn = start.checkIn ?: return start
        if (checkIn.pain && checkIn.painArea != null && checkIn.painAreas.isEmpty()) {
            return start.copy(checkIn = checkIn.copy(painAreas = listOf(checkIn.painArea)))
        }
        return start
    }

    // 종료 기록의 열린 pause는 endedAt으로 닫는다(data-model 5절).
    private fun normalize(tracking: Tracking): Tracking {
        val endedAt = tracking.endedAt ?: return tracking
        if (tracking.pauses.none { it.endedAt == null }) return tracking
        return tracking.copy(pauses = tracking.pauses.map { if (it.endedAt == null) it.copy(endedAt = endedAt) else it })
    }

    /**
     * 기본값 없는 생성자 인자는 계약의 required다. Kotlin은 null 허용 인자가 빠져도 null로 채우므로 키가 있는지 따로 본다.
     */
    private fun checkPresence(
        node: JsonNode,
        type: KClass<*>,
        path: String,
        issues: MutableList<String>,
    ) {
        val ctor = type.primaryConstructor ?: return
        ctor.parameters.forEach { p ->
            val name = p.name ?: return@forEach
            val child = node.get(name)
            if (child == null) {
                if (!p.isOptional) issues += "$path.$name is required"
            } else {
                descend(child, p.type, "$path.$name", issues)
            }
        }
    }

    private fun descend(
        node: JsonNode,
        type: KType,
        path: String,
        issues: MutableList<String>,
    ) {
        if (node.isNull) return
        val cls = type.classifier as? KClass<*> ?: return
        when {
            cls == List::class -> {
                val element = type.arguments.firstOrNull()?.type ?: return
                node.forEachIndexed { i, e -> descend(e, element, "$path[$i]", issues) }
            }

            cls.isData && cls.java.packageName.startsWith("com.learnrun") && node.isObject -> {
                checkPresence(node, cls, path, issues)
            }
        }
    }

    private fun checkStart(
        path: String,
        s: RunStart,
        issues: MutableList<String>,
    ) {
        val zone = runCatching { ZoneId.of(s.zoneId) }.getOrNull()
        if (zone == null) {
            issues += "$path.zoneId must be an IANA zone id"
        } else {
            val local = s.startedAt.atZone(zone).toLocalDate()
            if (s.localDate != local) issues += "$path.localDate must be the startedAt date in zoneId"
            if (s.belongingWeek != s.localDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))) {
                issues += "$path.belongingWeek must be the Monday of localDate"
            }
        }
        if (!s.weightKg.isFinite() || s.weightKg <= 0) issues += "$path.weightKg must be > 0"
        positive("$path.targetDistanceMeters", s.targetDistanceMeters, issues)
        if (s.axis == Axis.RECORD && s.targetDistanceMeters == null) issues += "$path.targetDistanceMeters is required for RECORD"
        atLeast("$path.currentStageNumber", s.currentStageNumber, 1, issues)
        atLeast("$path.selectedStageNumber", s.selectedStageNumber, 1, issues)
        atLeast("$path.challengeStageNumber", s.challengeStageNumber, 1, issues)
        s.challengeGoal?.let {
            goal("$path.challengeGoal", it, issues)
            if (it.axis != s.axis) issues += "$path.challengeGoal.axis must equal axis"
        }
        s.targetPace?.let { pace("$path.targetPace", it, issues) }
        if (s.kind == RunKind.ASSESSMENT) {
            if (s.goalSnapshot.kind != GoalSnapshotKind.ASSESSMENT) issues += "$path.goalSnapshot.kind must be ASSESSMENT for ASSESSMENT"
            if (s.ladderId != null || s.currentStageNumber != null || s.selectedStageNumber != null) {
                issues += "$path ladderId·currentStageNumber·selectedStageNumber must be null for ASSESSMENT"
            }
        } else {
            if (s.goalSnapshot.kind != GoalSnapshotKind.STAGE) issues += "$path.goalSnapshot.kind must be STAGE for ${s.kind}"
            if (s.ladderId == null) issues += "$path.ladderId is required for stage runs"
            if (s.currentStageNumber == null) issues += "$path.currentStageNumber is required for stage runs"
            if (s.selectedStageNumber == null) issues += "$path.selectedStageNumber is required for stage runs"
        }
        if (s.kind == RunKind.CHALLENGE) {
            if (s.challengeStageNumber == null) issues += "$path.challengeStageNumber is required for CHALLENGE"
            if (s.challengeGoal == null) issues += "$path.challengeGoal is required for CHALLENGE"
        }
        if (s.mode == RunMode.PHONE && s.phonePosition == null) issues += "$path.phonePosition is required for PHONE"
        checkGoalSnapshot("$path.goalSnapshot", s.goalSnapshot, issues)
        s.checkIn?.let { checkCheckIn("$path.checkIn", it, issues) }
    }

    private fun checkGoalSnapshot(
        path: String,
        g: GoalSnapshot,
        issues: MutableList<String>,
    ) {
        g.goal?.let { goal("$path.goal", it, issues) }
        atLeast("$path.stageNumber", g.stageNumber, 1, issues)
        atLeast("$path.safetyLimitMs", g.safetyLimitMs, 1, issues)
        when (g.kind) {
            GoalSnapshotKind.STAGE -> {
                if (g.ladderId == null || g.stageNumber == null ||
                    g.goal == null
                ) {
                    issues += "$path ladderId·stageNumber·goal are required for STAGE"
                }
                if (g.assessmentConfiguration != null || g.safetyLimitMs != null) {
                    issues += "$path assessmentConfiguration·safetyLimitMs must be null for STAGE"
                }
            }

            GoalSnapshotKind.ASSESSMENT -> {
                if (g.assessmentConfiguration == null || g.safetyLimitMs == null) {
                    issues += "$path assessmentConfiguration·safetyLimitMs are required for ASSESSMENT"
                }
                if (g.ladderId != null || g.stageNumber != null) issues += "$path ladderId·stageNumber must be null for ASSESSMENT"
            }
        }
    }

    private fun checkCheckIn(
        path: String,
        c: CheckIn,
        issues: MutableList<String>,
    ) {
        if (c.fatigue !in 1..5) issues += "$path.fatigue must be 1..5"
        unique("$path.painAreas", c.painAreas, issues)
        if (!c.pain && (c.painAreas.isNotEmpty() || c.painArea != null)) issues += "$path.painAreas must be empty when pain=false"
    }

    private fun checkTracking(
        path: String,
        t: Tracking,
        issues: MutableList<String>,
    ) {
        if (t.elapsedMs < 0) issues += "$path.elapsedMs must be >= 0"
        if (t.movingMs < 0) issues += "$path.movingMs must be >= 0"
        if (t.movingMs > t.elapsedMs) issues += "$path.movingMs must be <= elapsedMs"
        atLeast("$path.maxContinuousMovingMs", t.maxContinuousMovingMs, 0, issues)
        nonNegative("$path.distanceMeters", t.distanceMeters, issues)
        positive("$path.averagePaceSecPerKm", t.averagePaceSecPerKm, issues)
        atLeast("$path.stepCount", t.stepCount, 0, issues)

        samples("$path.routePoints", t.routePoints, { it.seq }, { it.at }, issues)
        t.routePoints.forEachIndexed { i, p ->
            val at = "$path.routePoints[$i]"
            if (!p.latitude.isFinite() || p.latitude !in -90.0..90.0) issues += "$at.latitude must be -90..90"
            if (!p.longitude.isFinite() || p.longitude !in -180.0..180.0) issues += "$at.longitude must be -180..180"
            p.altitudeMeters?.let { if (!it.isFinite()) issues += "$at.altitudeMeters must be finite" }
            nonNegative("$at.accuracyMeters", p.accuracyMeters, issues)
        }
        checkSplits("$path.splits", t.splits, issues)
        checkSplits("$path.gapSplits", t.gapSplits, issues)
        samples("$path.cadenceSamples", t.cadenceSamples, { it.seq }, { it.at }, issues)
        t.cadenceSamples.forEachIndexed { i, c -> nonNegative("$path.cadenceSamples[$i].spm", c.spm, issues) }
        t.heartRateSamples?.let { hr ->
            samples("$path.heartRateSamples", hr, { it.seq }, { it.at }, issues)
            hr.forEachIndexed { i, s -> if (s.bpm < 1) issues += "$path.heartRateSamples[$i].bpm must be >= 1" }
        }
        t.pauses.forEachIndexed { i, p ->
            ordered("$path.pauses[$i]", p.startedAt, p.endedAt, issues)
            if (i > 0 && p.startedAt < t.pauses[i - 1].startedAt) issues += "$path.pauses[$i] must not start before the previous pause"
        }
        t.weather.forEachIndexed { i, w ->
            nonNegative("$path.weather[$i].windSpeedMps", w.windSpeedMps, issues)
            degrees("$path.weather[$i].windDirectionDegrees", w.windDirectionDegrees, issues)
        }
        unique("$path.fatigueSignals ids", t.fatigueSignals.map { it.id }, issues)
        t.fatigueSignals.forEachIndexed { i, s ->
            ordered("$path.fatigueSignals[$i]", s.startedAt, s.endedAt, issues)
            if (s.evidence.values.any { !it.isFinite() }) issues += "$path.fatigueSignals[$i].evidence values must be finite"
        }
        t.intervals?.let { checkIntervals("$path.intervals", it, issues) }
        checkSegments("$path.segments", t.segments, t.endedAt, issues)
        t.intervalSummary?.let { checkIntervalSummary("$path.intervalSummary", it, t.completed, issues) }
        t.fatigueEvaluation?.let { checkFatigueEvaluation("$path.fatigueEvaluation", it, issues) }
    }

    private fun checkSplits(
        path: String,
        splits: List<Split>,
        issues: MutableList<String>,
    ) {
        unique("$path index", splits.map { it.index }, issues)
        splits.forEachIndexed { i, s ->
            if (s.index < 0) issues += "$path[$i].index must be >= 0"
            nonNegative("$path[$i].distanceMeters", s.distanceMeters, issues)
            if (s.movingMs < 0) issues += "$path[$i].movingMs must be >= 0"
            positive("$path[$i].paceSecPerKm", s.paceSecPerKm, issues)
        }
    }

    private fun checkIntervals(
        path: String,
        intervals: List<Interval>,
        issues: MutableList<String>,
    ) {
        unique("$path index", intervals.map { it.index }, issues)
        intervals.forEachIndexed { i, v ->
            val at = "$path[$i]"
            if (v.index < 0) issues += "$at.index must be >= 0"
            if (v.plannedMs < 1) issues += "$at.plannedMs must be >= 1"
            v.targetPace?.let { pace("$at.targetPace", it, issues) }
            v.originalTargetPace?.let { pace("$at.originalTargetPace", it, issues) }
            atLeast("$at.targetHeartRateMin", v.targetHeartRateMin, 1, issues)
            atLeast("$at.targetHeartRateMax", v.targetHeartRateMax, 1, issues)
            if (v.targetHeartRateMin != null && v.targetHeartRateMax != null && v.targetHeartRateMin > v.targetHeartRateMax) {
                issues += "$at.targetHeartRateMin must be <= targetHeartRateMax"
            }
            if (v.startedAt != null) ordered(at, v.startedAt, v.endedAt, issues)
            atLeast("$at.movingMs", v.movingMs, 0, issues)
            positive("$at.averagePaceSecPerKm", v.averagePaceSecPerKm, issues)
            ratio("$at.inRangeTimeRatio", v.inRangeTimeRatio, issues)
            ratio("$at.inHeartRateRangeRatio", v.inHeartRateRangeRatio, issues)
            if (!v.excluded && v.excludedReason != null) issues += "$at.excludedReason must be null when excluded=false"
        }
    }

    // TrackSegment: seq unique, 시각 역전 금지, 같은 kind끼리 겹치지 않음, 열린 구간은 진행 중 run에서만(data-model 17절).
    private fun checkSegments(
        path: String,
        segments: List<TrackSegment>,
        trackingEndedAt: Instant?,
        issues: MutableList<String>,
    ) {
        unique("$path seq", segments.map { it.seq }, issues)
        segments.forEachIndexed { i, s ->
            val at = "$path[$i]"
            if (s.seq < 0) issues += "$at.seq must be >= 0"
            ordered(at, s.startedAt, s.endedAt, issues)
            if (s.endedAt == null && trackingEndedAt != null) issues += "$at.endedAt is required after the run ended"
            s.headingDegrees?.let { degrees("$at.headingDegrees", it, issues) }
            nonNegative("$at.headwindMps", s.headwindMps, issues)
            if (s.kind != TrackSegmentKind.HEADWIND && (s.headingDegrees != null || s.headwindMps != null)) {
                issues += "$at headingDegrees·headwindMps are only for HEADWIND"
            }
        }
        segments.groupBy { it.kind }.forEach { (kind, list) ->
            val sorted = list.sortedBy { it.startedAt }
            sorted.zipWithNext().forEach { (a, b) ->
                if (a.endedAt == null || a.endedAt > b.startedAt) issues += "$path $kind segments overlap (seq ${a.seq}, ${b.seq})"
            }
        }
    }

    private fun checkIntervalSummary(
        path: String,
        s: IntervalSummary,
        trackingCompleted: Boolean?,
        issues: MutableList<String>,
    ) {
        pace("$path.stageTargetPace", s.stageTargetPace, issues)
        atLeast("$path.maxHeartRate", s.maxHeartRate, 1, issues)
        if (s.plannedWorkSegments < 1) issues += "$path.plannedWorkSegments must be >= 1"
        if (s.finishedWorkSegments < 0) issues += "$path.finishedWorkSegments must be >= 0"
        ratio("$path.fastAverageRatio", s.fastAverageRatio, issues)
        ratio("$path.recoveryAverageRatio", s.recoveryAverageRatio, issues)
        if (s.adjustmentCount < 0) issues += "$path.adjustmentCount must be >= 0"
        if (s.completed != trackingCompleted) issues += "$path.completed must equal tracking.completed"
        s.adjustments.forEachIndexed { i, a ->
            val at = "$path.adjustments[$i]"
            if (a.segmentIndex < 0) issues += "$at.segmentIndex must be >= 0"
            a.fromPace?.let { pace("$at.fromPace", it, issues) }
            a.toPace?.let { pace("$at.toPace", it, issues) }
            if (i > 0 && a.at < s.adjustments[i - 1].at) issues += "$at must not be before the previous adjustment"
        }
    }

    private fun checkFatigueEvaluation(
        path: String,
        f: FatigueEvaluation,
        issues: MutableList<String>,
    ) {
        if (!f.evaluated && f.notEvaluatedReason == null) issues += "$path.notEvaluatedReason is required when evaluated=false"
        if (f.evaluated && f.notEvaluatedReason != null) issues += "$path.notEvaluatedReason must be null when evaluated=true"
        unique("$path.sensitiveReasons", f.sensitiveReasons, issues)
        atLeast("$path.hrLimitBpm", f.hrLimitBpm, 1, issues)
        f.decouplingPct?.let { if (!it.isFinite()) issues += "$path.decouplingPct must be finite" }
        atLeast("$path.overloadTotalMs", f.overloadTotalMs, 0, issues)
    }

    private fun checkReport(
        path: String,
        r: Report,
        issues: MutableList<String>,
    ) {
        r.perceivedExertion?.let { if (it !in 1..5) issues += "$path.perceivedExertion must be 1..5" }
        ratio("$path.inRangeTimeRatio", r.inRangeTimeRatio, issues)
        nonNegative("$path.splitPaceVariationSecPerKm", r.splitPaceVariationSecPerKm, issues)
        ratio("$path.splitPaceCv", r.splitPaceCv, issues)
        r.calories?.let { c ->
            if (!c.weightKg.isFinite() || c.weightKg <= 0) issues += "$path.calories.weightKg must be > 0"
            if (c.movingMs < 0) issues += "$path.calories.movingMs must be >= 0"
            positive("$path.calories.paceSecPerKm", c.paceSecPerKm, issues)
            nonNegative("$path.calories.caloriesKcal", c.caloriesKcal, issues)
        }
        r.targetDistanceMeasurement?.let { m ->
            positive("$path.targetDistanceMeasurement.targetDistanceMeters", m.targetDistanceMeters, issues)
            if (m.movingMs < 0) issues += "$path.targetDistanceMeasurement.movingMs must be >= 0"
        }
        r.improvement?.let { if (it.numbers.values.any { n -> !n.isFinite() }) issues += "$path.improvement.numbers values must be finite" }
        r.elevationProfile?.let { e ->
            if (e.points.size > MAX_ELEVATION_POINTS) issues += "$path.elevationProfile.points must have at most $MAX_ELEVATION_POINTS"
            e.points.forEachIndexed { i, p ->
                nonNegative("$path.elevationProfile.points[$i].distanceMeters", p.distanceMeters, issues)
                p.elevationMeters?.let { if (!it.isFinite()) issues += "$path.elevationProfile.points[$i].elevationMeters must be finite" }
            }
        }
    }

    private fun checkJudgement(
        path: String,
        j: Judgement,
        issues: MutableList<String>,
    ) {
        if ((j.status == JudgementStatus.PENDING) != (j.finalizedAt == null)) {
            issues += "$path.finalizedAt must be null only for PENDING"
        }
        if (j.promotionApplied && j.status != JudgementStatus.PASSED) issues += "$path.promotionApplied requires PASSED"
    }

    /** 시작 조건과 맞춰 보는 검사. 위반은 400이다. */
    fun checkAgainstStart(
        start: RunStart,
        payload: RunPayload,
    ) {
        val issues = mutableListOf<String>()
        when (payload) {
            is TrackingPayload -> {
                val t = payload.value
                if (t.endedAt != null && t.endedAt < start.startedAt) issues += "payload.endedAt must be >= start.startedAt"
                if (t.intervalSummary != null && start.kind != RunKind.INTERVAL) issues += "payload.intervalSummary is only for INTERVAL"
            }

            is ReportPayload -> {
                val r = payload.value
                // 칼로리 근거의 체중은 시작 조건과 같아야 한다(data-model 7절).
                r.calories?.let {
                    if (it.weightKg != start.weightKg || it.weightSource != start.weightSource) {
                        issues += "payload.calories weightKg·weightSource must equal start"
                    }
                }
                if (start.kind == RunKind.INTERVAL &&
                    r.inRangeTimeRatio != null
                ) {
                    issues += "payload.inRangeTimeRatio must be null for INTERVAL"
                }
                r.targetDistanceMeasurement?.let {
                    if (start.axis != Axis.RECORD) issues += "payload.targetDistanceMeasurement is only for RECORD"
                    if (it.targetDistanceMeters != start.targetDistanceMeters) {
                        issues += "payload.targetDistanceMeasurement.targetDistanceMeters must equal start.targetDistanceMeters"
                    }
                }
            }

            is StartPayload, is JudgementPayload -> {
                Unit
            }
        }
        if (issues.isNotEmpty()) fail(issues)
    }

    /**
     * tracking 전이. completed·goalCompletedAt은 한 번 정해지면 바뀌지 않는다.
     * 종료된 run은 바뀐 필드가 보충 묶음 하나 안에 있고 그 묶음을 아직 보충하지 않았을 때만 받는다(data-model 16절).
     */
    fun checkTrackingChange(
        before: Tracking?,
        after: Tracking,
        supplemented: Set<SupplementGroup>,
    ): TrackingChange {
        if (before == null) return TrackingChange.Replaced
        if (before == after) return TrackingChange.Unchanged
        if ((before.completed != null && after.completed != before.completed) ||
            (before.goalCompletedAt != null && after.goalCompletedAt != before.goalCompletedAt)
        ) {
            conflict("COMPLETED_IMMUTABLE", "완료 여부와 목표 달성 시각은 정해진 뒤 바꿀 수 없어요.")
        }
        if (before.endedAt == null) return TrackingChange.Replaced
        val changed = TRACKING_PROPERTIES.filter { it.get(before) != it.get(after) }.map { it.name }.toSet()
        val group =
            SupplementGroup.entries.firstOrNull { changed.isNotEmpty() && it.fields.containsAll(changed) }
                ?: conflict(
                    "TRACKING_FINALIZED",
                    "종료된 기록은 보충 묶음 하나만 바꿀 수 있어요.",
                    mapOf("fields" to changed.sorted()),
                )
        if (group in supplemented) {
            conflict("SUPPLEMENT_ALREADY_APPLIED", "이미 보충한 묶음이에요.", mapOf("group" to group.name))
        }
        return TrackingChange.Supplemented(group)
    }

    /** report는 비어 있던 값만 채운다. 확정된 값을 바꾸거나 null로 되돌리면 409다. */
    fun checkReportChange(
        before: Report?,
        after: Report,
    ) {
        if (before == null || before == after) return
        val changed = mutableListOf<String>()
        fillOnly(mapper.valueToTree(before), mapper.valueToTree(after), "", changed)
        if (changed.isNotEmpty()) {
            conflict("REPORT_FINALIZED", "이미 정해진 보고 값은 바꿀 수 없어요.", mapOf("fields" to changed))
        }
    }

    private fun fillOnly(
        before: JsonNode,
        after: JsonNode,
        path: String,
        changed: MutableList<String>,
    ) {
        before.properties().forEach { (name, old) ->
            val new = after.get(name)
            val at = if (path.isEmpty()) name else "$path.$name"
            when {
                old.isNull -> Unit
                old.isObject && new != null && new.isObject -> fillOnly(old, new, at, changed)
                old != new -> changed += at
            }
        }
    }

    /** 판정은 004가 쓴다. 최종 판정·승급·인정은 되돌리지 않는다(data-model 6절). */
    fun checkJudgementChange(
        kind: RunKind,
        before: Judgement?,
        after: Judgement,
    ) {
        if (kind == RunKind.ASSESSMENT && after.status !in setOf(JudgementStatus.PENDING, JudgementStatus.NOT_APPLICABLE)) {
            reject("JUDGEMENT_NOT_APPLICABLE", "측정 달리기는 판정 대상이 아니에요.")
        }
        if (after.promotionApplied && kind != RunKind.CHALLENGE) {
            reject("PROMOTION_NOT_ALLOWED", "승급은 통과한 도전 달리기에만 반영해요.")
        }
        if (before == null || before == after) return
        if (before.status != JudgementStatus.PENDING && (after.status != before.status || after.finalizedAt != before.finalizedAt)) {
            conflict("JUDGEMENT_FINALIZED", "확정된 판정은 바꿀 수 없어요.")
        }
        if (before.promotionApplied && !after.promotionApplied) conflict("PROMOTION_FINAL", "반영한 승급은 되돌릴 수 없어요.")
        if (before.stageRunRecognized != null && after.stageRunRecognized != before.stageRunRecognized) {
            conflict("RECOGNITION_FINAL", "정해진 스테이지 인정 여부는 바꿀 수 없어요.")
        }
    }

    private fun conflict(
        reason: String,
        message: String,
        extra: Map<String, Any?> = emptyMap(),
    ): Nothing = throw ConflictException(ErrorCodes.INVALID_TRANSITION, message, mapOf("reason" to reason) + extra)

    private fun reject(
        reason: String,
        message: String,
    ): Nothing = throw BusinessRuleException(ErrorCodes.INVALID_TRANSITION, message, mapOf("reason" to reason))

    private fun fail(issues: List<String>): Nothing = throw ValidationException("달리기 기록 값이 계약 규칙과 맞지 않아요.", mapOf("violations" to issues))

    private fun <T> samples(
        path: String,
        list: List<T>,
        seq: (T) -> Int,
        at: (T) -> Instant,
        issues: MutableList<String>,
    ) {
        unique("$path seq", list.map(seq), issues)
        if (list.any { seq(it) < 0 }) issues += "$path seq must be >= 0"
        val bySeq = list.sortedBy(seq)
        if (bySeq.zipWithNext().any { (a, b) -> at(b) < at(a) }) issues += "$path times must not go backwards in seq order"
    }

    private fun unique(
        path: String,
        values: List<Any>,
        issues: MutableList<String>,
    ) {
        if (values.size != values.toSet().size) issues += "$path must be unique"
    }

    private fun ordered(
        path: String,
        startedAt: Instant,
        endedAt: Instant?,
        issues: MutableList<String>,
    ) {
        if (endedAt != null && endedAt < startedAt) issues += "$path endedAt must be >= startedAt"
    }

    private fun goal(
        path: String,
        goal: Goal,
        issues: MutableList<String>,
    ) {
        goal.violations().forEach { issues += "$path: $it" }
    }

    private fun pace(
        path: String,
        pace: PaceRange,
        issues: MutableList<String>,
    ) {
        pace.violations().forEach { issues += "$path: $it" }
    }

    private fun positive(
        path: String,
        value: Double?,
        issues: MutableList<String>,
    ) {
        if (value != null && (!value.isFinite() || value <= 0)) issues += "$path must be > 0"
    }

    private fun nonNegative(
        path: String,
        value: Double?,
        issues: MutableList<String>,
    ) {
        if (value != null && (!value.isFinite() || value < 0)) issues += "$path must be >= 0"
    }

    private fun ratio(
        path: String,
        value: Double?,
        issues: MutableList<String>,
    ) {
        if (value != null && (!value.isFinite() || value !in 0.0..1.0)) issues += "$path must be 0..1"
    }

    private fun degrees(
        path: String,
        value: Double,
        issues: MutableList<String>,
    ) {
        if (!value.isFinite() || value < 0 || value >= 360) issues += "$path must be in [0, 360)"
    }

    private fun atLeast(
        path: String,
        value: Number?,
        min: Long,
        issues: MutableList<String>,
    ) {
        if (value != null && value.toLong() < min) issues += "$path must be >= $min"
    }

    private fun jsonPath(e: JsonMappingException): String =
        e.path.joinToString(separator = "") { ref ->
            when {
                ref.fieldName != null -> ".${ref.fieldName}"
                ref.index >= 0 -> "[${ref.index}]"
                else -> ""
            }
        }

    companion object {
        const val MAX_ITEMS = 100
        const val MAX_ELEVATION_POINTS = 4000

        /** 1.1.0에서 더한 영역별 최상위 필드. 1.0.0 payload에는 없다. */
        val START_1_1_0 = setOf("autoPause")
        val TRACKING_1_1_0 =
            setOf("segments", "completed", "goalCompletedAt", "cadenceValid", "trackingRuleVersion", "intervalSummary", "fatigueEvaluation")
        val REPORT_1_1_0 = setOf("splitPaceCv", "improvement", "gapSource", "elevationProfile")

        private val TRACKING_PROPERTIES = Tracking::class.memberProperties
    }
}
