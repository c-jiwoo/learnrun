@file:UseSerializers(InstantSerializer::class, UuidSerializer::class, LocalDateSerializer::class)

package com.learnrun.core.data.network.dto

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSample
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.CalorieEstimate
import com.learnrun.core.domain.model.run.CheckIn
import com.learnrun.core.domain.model.run.ElevationPoint
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueNotEvaluatedReason
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.HeartRateSample
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.HrLimitSource
import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalAdjustment
import com.learnrun.core.domain.model.run.IntervalAdjustmentReason
import com.learnrun.core.domain.model.run.IntervalExcludedReason
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Pause
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SensitiveReason
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.run.TrackSegment
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.VoiceLog
import com.learnrun.core.domain.model.run.WeatherHour
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.EncodeDefault.Mode.NEVER
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.json.JsonElement
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

// openapi.yaml 1.1.0 달리기 기록 DTO. 1.1.0에서 더한 필드는 기본값(null·[])을 둬 1.0.0 payload도 읽는다.

@Serializable
data class CheckInDto(
    val pain: Boolean,
    // 1.1.0부터 deprecated. 1.1.0을 쓰는 쪽은 null로 보낸다.
    val painArea: String? = null,
    // 1.1.0. 없으면(1.0.0) painArea를 한 항목 목록으로 읽으므로 null과 []를 구분한다.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(NEVER)
    val painAreas: List<String>? = null,
    val fatigue: Int,
    val recordedAt: Instant,
)

@Serializable
data class GoalSnapshotDto(
    val kind: String,
    val goal: GoalDto?,
    val ladderId: UUID?,
    val stageNumber: Int?,
    val assessmentConfiguration: String?,
    val safetyLimitMs: Long?,
)

@Serializable
data class RunStartDto(
    val kind: String,
    val goalSnapshot: GoalSnapshotDto,
    val mode: String,
    val startedAt: Instant,
    val axis: String,
    val targetDistanceMeters: Double?,
    val ladderId: UUID?,
    val currentStageNumber: Int?,
    val selectedStageNumber: Int?,
    val challengeStageNumber: Int?,
    val challengeGoal: GoalDto?,
    val targetPace: PaceRangeDto?,
    val zoneId: String,
    val localDate: LocalDate,
    val belongingWeek: LocalDate,
    val weightKg: Double,
    val weightSource: String,
    val phonePosition: String?,
    val checkIn: CheckInDto?,
    val aiConsentId: UUID?,
    val trainingConsentId: UUID?,
    // 1.1.0. openapi 타입이 boolean(null 불가)이라 값이 없으면 키째 뺀다.
    @OptIn(ExperimentalSerializationApi::class)
    @EncodeDefault(NEVER)
    val autoPause: Boolean? = null,
)

@Serializable
data class RoutePointDto(
    val seq: Int,
    val at: Instant,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Double,
)

@Serializable
data class SplitDto(
    val index: Int,
    val distanceMeters: Double,
    val movingMs: Long,
    val paceSecPerKm: Double?,
)

@Serializable
data class CadenceSampleDto(
    val seq: Int,
    val at: Instant,
    val spm: Double,
    val source: String,
)

@Serializable
data class HeartRateSampleDto(
    val seq: Int,
    val at: Instant,
    val bpm: Int,
    val trusted: Boolean,
    val source: String,
)

@Serializable
data class PauseDto(
    val startedAt: Instant,
    val endedAt: Instant?,
    val kind: String,
)

@Serializable
data class WeatherHourDto(
    val at: Instant,
    val windSpeedMps: Double,
    val windDirectionDegrees: Double,
)

@Serializable
data class FatigueSignalDto(
    val id: UUID,
    val kind: String,
    val startedAt: Instant,
    val endedAt: Instant?,
    val causes: List<String>,
    val evidence: Map<String, Double>,
    val sensitive: Boolean,
    val spoken: Boolean,
    val ruleVersion: String,
)

@Serializable
data class VoiceLogDto(
    val at: Instant,
    val phraseKey: String,
    val text: String,
    val triggerSignalId: UUID?,
    val metronomeRequested: Boolean,
    val ruleVersion: String,
)

@Serializable
data class IntervalDto(
    val index: Int,
    val kind: String,
    val plannedMs: Long,
    val targetPace: PaceRangeDto?,
    val targetHeartRateMin: Int?,
    val targetHeartRateMax: Int?,
    val adjusted: Boolean,
    val originalTargetPace: PaceRangeDto?,
    val startedAt: Instant?,
    val endedAt: Instant?,
    val movingMs: Long?,
    val averagePaceSecPerKm: Double?,
    val inRangeTimeRatio: Double?,
    val inHeartRateRangeRatio: Double?,
    val excluded: Boolean,
    val excludedReason: String?,
)

@Serializable
data class TrackSegmentDto(
    val seq: Int,
    val kind: String,
    val startedAt: Instant,
    val endedAt: Instant?,
    val headingDegrees: Double?,
    val headwindMps: Double?,
    val announced: Boolean,
)

@Serializable
data class IntervalAdjustmentDto(
    val at: Instant,
    val reason: String,
    val signalId: UUID,
    val segmentIndex: Int,
    val fromPace: PaceRangeDto?,
    val toPace: PaceRangeDto?,
)

@Serializable
data class IntervalSummaryDto(
    val variant: String,
    val source: String,
    val stageTargetPace: PaceRangeDto,
    val maxHeartRate: Int?,
    val maxHeartRateEstimated: Boolean?,
    val plannedWorkSegments: Int,
    val finishedWorkSegments: Int,
    val completed: Boolean?,
    val fastAverageRatio: Double?,
    val recoveryAverageRatio: Double?,
    val judgeable: Boolean?,
    val passed: Boolean?,
    val adjustmentCount: Int,
    val adjustments: List<IntervalAdjustmentDto>,
    val finishSuggestedAt: Instant?,
    val ruleVersion: String,
)

@Serializable
data class FatigueEvaluationDto(
    val ruleVersion: String,
    val evaluated: Boolean,
    val notEvaluatedReason: String?,
    val sensitive: Boolean,
    val sensitiveReasons: List<String>,
    val cadenceAvailable: Boolean,
    val gapAvailable: Boolean,
    val hrLimitBpm: Int?,
    val hrLimitSource: String?,
    val decouplingPct: Double?,
    val driftDetected: Boolean?,
    val overloadTotalMs: Long?,
    val liveEvaluated: Boolean,
    val evaluatedAt: Instant,
)

@Serializable
data class TrackingDto(
    val endedAt: Instant?,
    val elapsedMs: Long,
    val movingMs: Long,
    val maxContinuousMovingMs: Long?,
    val durationGoalAchieved: Boolean?,
    val distanceMeters: Double,
    val averagePaceSecPerKm: Double?,
    val routePoints: List<RoutePointDto>,
    val splits: List<SplitDto>,
    val gapSplits: List<SplitDto>,
    val cadenceSamples: List<CadenceSampleDto>,
    val stepCount: Long?,
    val pauses: List<PauseDto>,
    val weather: List<WeatherHourDto>,
    val heartRateSamples: List<HeartRateSampleDto>?,
    val fatigueSignals: List<FatigueSignalDto>,
    val voiceLogs: List<VoiceLogDto>,
    val intervals: List<IntervalDto>?,
    val trackingEndReason: String?,
    // 이하 1.1.0.
    val segments: List<TrackSegmentDto> = emptyList(),
    val completed: Boolean? = null,
    val goalCompletedAt: Instant? = null,
    val cadenceValid: Boolean? = null,
    val trackingRuleVersion: String? = null,
    val intervalSummary: IntervalSummaryDto? = null,
    val fatigueEvaluation: FatigueEvaluationDto? = null,
)

@Serializable
data class CalorieEstimateDto(
    val weightKg: Double,
    val weightSource: String,
    val movingMs: Long,
    val paceSecPerKm: Double?,
    val metVersion: String,
    val caloriesKcal: Double,
    val calculatedAt: Instant,
)

@Serializable
data class TargetDistanceMeasurementDto(
    val targetDistanceMeters: Double,
    val movingMs: Long,
    val reachedAt: Instant,
    val calculatedAt: Instant,
    val ruleVersion: String,
)

@Serializable
data class RecommendationDto(
    val kind: String,
    val reason: String?,
    val userChoice: String?,
    val chosenAt: Instant?,
)

@Serializable
data class ImprovementDto(
    val kind: String,
    val phraseKey: String,
    val numbers: Map<String, Double>,
)

@Serializable
data class ElevationPointDto(
    val distanceMeters: Double,
    val elevationMeters: Double?,
)

@Serializable
data class ElevationProfileDto(
    val dataset: String,
    val points: List<ElevationPointDto>,
    val fetchedAt: Instant,
)

@Serializable
data class ReportDto(
    val perceivedExertion: Int?,
    val inRangeTimeRatio: Double?,
    // 1.1.0부터 deprecated. 1.1.0을 쓰는 쪽은 null로 보낸다.
    val splitPaceVariationSecPerKm: Double?,
    val passed: Boolean?,
    val calories: CalorieEstimateDto?,
    val targetDistanceMeasurement: TargetDistanceMeasurementDto?,
    val recommendation: RecommendationDto?,
    val ruleVersion: String,
    // 이하 1.1.0.
    val splitPaceCv: Double? = null,
    val improvement: ImprovementDto? = null,
    val gapSource: String? = null,
    val elevationProfile: ElevationProfileDto? = null,
)

@Serializable
data class JudgementDto(
    val status: String,
    val finalizedAt: Instant?,
    val promotionApplied: Boolean,
    val stageRunRecognized: Boolean?,
)

@Serializable
data class SectionRevisionsDto(
    val start: Long,
    val tracking: Long,
    val report: Long,
    val judgement: Long,
)

@Serializable
data class RunDto(
    val id: UUID,
    val userId: UUID,
    val contractVersion: String,
    val start: RunStartDto,
    val tracking: TrackingDto?,
    val report: ReportDto?,
    val judgement: JudgementDto?,
    val sectionRevisions: SectionRevisionsDto,
    val revision: Long,
    val updatedAt: Instant,
    // 시작 뒤 24시간 넘게 종료되지 않아 서버가 만료로 표시한 시각(001 T179). 이 필드가 없던 서버 응답은 null로 읽는다.
    val expiredAt: Instant? = null,
)

@Serializable
enum class RunSection {
    @SerialName("start")
    START,

    @SerialName("tracking")
    TRACKING,

    @SerialName("report")
    REPORT,

    @SerialName("judgement")
    JUDGEMENT,
}

/** payload는 section에 맞는 RunStart·Tracking·Report·Judgement JSON이다. */
@Serializable
data class RunMutationDto(
    val mutationId: UUID,
    val runId: UUID,
    val section: RunSection,
    val baseRevision: Long,
    val payload: JsonElement,
)

@Serializable
data class RunBatchDto(
    val contractVersion: String,
    val items: List<RunMutationDto>,
) {
    companion object {
        /** 이 앱이 보내는 계약 버전은 1.1.0이다. */
        fun of(items: List<RunMutationDto>): RunBatchDto = RunBatchDto(NetworkJson.CONTRACT_VERSION, items)
    }
}

@Serializable
data class BatchItemResultDto(
    val mutationId: UUID,
    val entityId: UUID,
    // APPLIED, DUPLICATE, CONFLICT, REJECTED
    val status: String,
    val revision: Long?,
    val sectionRevision: Long?,
    val updatedAt: Instant?,
    val error: ErrorDto?,
)

@Serializable
data class BatchResultDto(
    val results: List<BatchItemResultDto>,
)

@Serializable
data class RunPageDto(
    val items: List<RunDto>,
    val nextCursor: String,
    val hasMore: Boolean,
)

// 도메인 → DTO

@Suppress("DEPRECATION")
fun RunRecord.toStartDto(): RunStartDto =
    RunStartDto(
        kind = kind.name,
        goalSnapshot =
            GoalSnapshotDto(
                kind = goalSnapshot.kind.name,
                goal = goalSnapshot.goal?.toDto(),
                ladderId = goalSnapshot.ladderId?.value,
                stageNumber = goalSnapshot.stageNumber,
                assessmentConfiguration = goalSnapshot.assessmentConfiguration?.name,
                safetyLimitMs = goalSnapshot.safetyLimitMs,
            ),
        mode = mode.name,
        startedAt = startedAt,
        axis = start.axis.name,
        targetDistanceMeters = start.targetDistanceMeters,
        ladderId = start.ladderId?.value,
        currentStageNumber = start.currentStageNumber,
        selectedStageNumber = start.selectedStageNumber,
        challengeStageNumber = start.challengeStageNumber,
        challengeGoal = start.challengeGoal?.toDto(),
        targetPace = start.targetPace?.toDto(),
        zoneId = start.zoneId.id,
        localDate = start.localDate,
        belongingWeek = start.belongingWeek,
        weightKg = start.weightKg,
        weightSource = start.weightSource.name,
        phonePosition = phonePosition?.name,
        checkIn = checkIn?.let { CheckInDto(it.pain, it.painArea, it.painAreas, it.fatigue, it.recordedAt) },
        aiConsentId = start.aiConsentId?.value,
        trainingConsentId = start.trainingConsentId?.value,
        autoPause = start.autoPause,
    )

fun Tracking.toDto(): TrackingDto =
    TrackingDto(
        endedAt = endedAt,
        elapsedMs = elapsedMs,
        movingMs = movingMs,
        maxContinuousMovingMs = maxContinuousMovingMs,
        durationGoalAchieved = durationGoalAchieved,
        distanceMeters = distanceMeters,
        averagePaceSecPerKm = averagePaceSecPerKm,
        routePoints = routePoints.map { RoutePointDto(it.seq, it.at, it.latitude, it.longitude, it.altitudeMeters, it.accuracyMeters) },
        splits = splits.map { it.toDto() },
        gapSplits = gapSplits.map { it.toDto() },
        cadenceSamples = cadenceSamples.map { CadenceSampleDto(it.seq, it.at, it.spm, it.source.name) },
        stepCount = stepCount,
        pauses = pauses.map { PauseDto(it.startedAt, it.endedAt, it.kind.name) },
        weather = weather.map { WeatherHourDto(it.at, it.windSpeedMps, it.windDirectionDegrees) },
        heartRateSamples = heartRateSamples?.map { HeartRateSampleDto(it.seq, it.at, it.bpm, it.trusted, it.source.name) },
        fatigueSignals =
            fatigueSignals.map {
                FatigueSignalDto(
                    it.id.value,
                    it.kind.name,
                    it.startedAt,
                    it.endedAt,
                    it.causes,
                    it.evidence,
                    it.sensitive,
                    it.spoken,
                    it.ruleVersion,
                )
            },
        voiceLogs =
            voiceLogs.map {
                VoiceLogDto(
                    it.at,
                    it.phraseKey,
                    it.text,
                    it.triggerSignalId?.value,
                    it.metronomeRequested,
                    it.ruleVersion,
                )
            },
        intervals = intervals?.map { it.toDto() },
        trackingEndReason = trackingEndReason?.name,
        segments =
            segments.map {
                TrackSegmentDto(it.seq, it.kind.name, it.startedAt, it.endedAt, it.headingDegrees, it.headwindMps, it.announced)
            },
        completed = completed,
        goalCompletedAt = goalCompletedAt,
        cadenceValid = cadenceValid,
        trackingRuleVersion = trackingRuleVersion,
        intervalSummary = intervalSummary?.toDto(),
        fatigueEvaluation =
            fatigueEvaluation?.let {
                FatigueEvaluationDto(
                    ruleVersion = it.ruleVersion,
                    evaluated = it.evaluated,
                    notEvaluatedReason = it.notEvaluatedReason?.name,
                    sensitive = it.sensitive,
                    sensitiveReasons = it.sensitiveReasons.map { reason -> reason.name }.sorted(),
                    cadenceAvailable = it.cadenceAvailable,
                    gapAvailable = it.gapAvailable,
                    hrLimitBpm = it.hrLimitBpm,
                    hrLimitSource = it.hrLimitSource?.name,
                    decouplingPct = it.decouplingPct,
                    driftDetected = it.driftDetected,
                    overloadTotalMs = it.overloadTotalMs,
                    liveEvaluated = it.liveEvaluated,
                    evaluatedAt = it.evaluatedAt,
                )
            },
    )

private fun Split.toDto() = SplitDto(index, distanceMeters, movingMs, paceSecPerKm)

private fun Interval.toDto() =
    IntervalDto(
        index = index,
        kind = kind.name,
        plannedMs = plannedMs,
        targetPace = targetPace?.toDto(),
        targetHeartRateMin = targetHeartRateMin,
        targetHeartRateMax = targetHeartRateMax,
        adjusted = adjusted,
        originalTargetPace = originalTargetPace?.toDto(),
        startedAt = startedAt,
        endedAt = endedAt,
        movingMs = movingMs,
        averagePaceSecPerKm = averagePaceSecPerKm,
        inRangeTimeRatio = inRangeTimeRatio,
        inHeartRateRangeRatio = inHeartRateRangeRatio,
        excluded = excluded,
        excludedReason = excludedReason?.name,
    )

private fun IntervalSummary.toDto() =
    IntervalSummaryDto(
        variant = variant.name,
        source = source.name,
        stageTargetPace = stageTargetPace.toDto(),
        maxHeartRate = maxHeartRate,
        maxHeartRateEstimated = maxHeartRateEstimated,
        plannedWorkSegments = plannedWorkSegments,
        finishedWorkSegments = finishedWorkSegments,
        completed = completed,
        fastAverageRatio = fastAverageRatio,
        recoveryAverageRatio = recoveryAverageRatio,
        judgeable = judgeable,
        passed = passed,
        adjustmentCount = adjustmentCount,
        adjustments =
            adjustments.map {
                IntervalAdjustmentDto(it.at, it.reason.name, it.signalId.value, it.segmentIndex, it.fromPace?.toDto(), it.toPace?.toDto())
            },
        finishSuggestedAt = finishSuggestedAt,
        ruleVersion = ruleVersion,
    )

@Suppress("DEPRECATION")
fun Report.toDto(): ReportDto =
    ReportDto(
        perceivedExertion = perceivedExertion,
        inRangeTimeRatio = inRangeTimeRatio,
        splitPaceVariationSecPerKm = splitPaceVariationSecPerKm,
        passed = passed,
        calories =
            calories?.let {
                CalorieEstimateDto(
                    it.weightKg,
                    it.weightSource.name,
                    it.movingMs,
                    it.paceSecPerKm,
                    it.metVersion,
                    it.caloriesKcal,
                    it.calculatedAt,
                )
            },
        targetDistanceMeasurement =
            targetDistanceMeasurement?.let {
                TargetDistanceMeasurementDto(it.targetDistanceMeters, it.movingMs, it.reachedAt, it.calculatedAt, it.ruleVersion)
            },
        recommendation = recommendation?.let { RecommendationDto(it.kind.name, it.reason, it.userChoice, it.chosenAt) },
        ruleVersion = ruleVersion,
        splitPaceCv = splitPaceCv,
        improvement = improvement?.let { ImprovementDto(it.kind.name, it.phraseKey, it.numbers) },
        gapSource = gapSource?.name,
        elevationProfile =
            elevationProfile?.let { profile ->
                ElevationProfileDto(
                    profile.dataset,
                    profile.points.map { ElevationPointDto(it.distanceMeters, it.elevationMeters) },
                    profile.fetchedAt,
                )
            },
    )

fun Judgement.toDto(): JudgementDto = JudgementDto(status.name, finalizedAt, promotionApplied, stageRunRecognized)

/** 영역 하나를 보내는 mutation. report가 없는 run의 report 영역은 만들 수 없다. */
fun RunRecord.toMutationDto(
    section: RunSection,
    mutationId: UUID,
    baseRevision: Long,
): RunMutationDto {
    val json = NetworkJson.json
    val payload =
        when (section) {
            RunSection.START -> json.encodeToJsonElement(RunStartDto.serializer(), toStartDto())
            RunSection.TRACKING -> json.encodeToJsonElement(TrackingDto.serializer(), tracking.toDto())
            RunSection.REPORT -> json.encodeToJsonElement(ReportDto.serializer(), requireNotNull(report) { "report가 없는 run" }.toDto())
            RunSection.JUDGEMENT -> json.encodeToJsonElement(JudgementDto.serializer(), judgement.toDto())
        }
    return RunMutationDto(mutationId, id.value, section, baseRevision, payload)
}

// DTO → 도메인

/** 서버 응답은 반영된 상태라 SYNCED로 읽는다. 보충 묶음 적용 여부는 openapi Run에 없어 빈 집합이다. */
fun RunDto.toDomain(): DomainResult<RunRecord> =
    decodeWire {
        val runId = id.toId()
        val start = start
        val record =
            RunRecord(
                id = runId,
                userId = userId.toId(),
                kind = nested("start") { code<RunKind>(start.kind, "kind") },
                goalSnapshot = nested("start.goalSnapshot") { goalSnapshot(start.goalSnapshot) },
                mode = nested("start") { code<RunMode>(start.mode, "mode") },
                startedAt = start.startedAt,
                start = nested("start") { startSnapshot(runId, start) },
                phonePosition = nested("start") { codeOrNull<PhonePosition>(start.phonePosition, "phonePosition") },
                checkIn = start.checkIn?.let { CheckIn.read(runId, it.pain, it.painArea, it.painAreas, it.fatigue, it.recordedAt) },
                tracking = tracking?.let { nested("tracking") { tracking(it) } } ?: Tracking.empty(),
                report = report?.let { nested("report") { report(runId, it) } },
                judgement = judgement?.let { nested("judgement") { judgement(it) } } ?: Judgement.initial(),
                syncState = SyncState.SYNCED,
            )
        valid(record.validate())
    }

private fun WireScope.goalSnapshot(dto: GoalSnapshotDto) =
    GoalSnapshot(
        kind = code<GoalSnapshotKind>(dto.kind, "kind"),
        goal = goalOrNull(dto.goal, "goal"),
        ladderId = dto.ladderId?.toId(),
        stageNumber = dto.stageNumber,
        assessmentConfiguration = codeOrNull<AssessmentConfiguration>(dto.assessmentConfiguration, "assessmentConfiguration"),
        safetyLimitMs = dto.safetyLimitMs,
    )

private fun WireScope.startSnapshot(
    runId: Id,
    dto: RunStartDto,
) = RunStartSnapshot(
    runId = runId,
    axis = code<Axis>(dto.axis, "axis"),
    targetDistanceMeters = dto.targetDistanceMeters,
    ladderId = dto.ladderId?.toId(),
    currentStageNumber = dto.currentStageNumber,
    selectedStageNumber = dto.selectedStageNumber,
    challengeStageNumber = dto.challengeStageNumber,
    challengeGoal = goalOrNull(dto.challengeGoal, "challengeGoal"),
    targetPace = paceOrNull(dto.targetPace, "targetPace"),
    zoneId = runCatching { ZoneId.of(dto.zoneId) }.getOrElse { fail(ValidationCodes.INVALID_FORMAT, "zoneId") },
    localDate = dto.localDate,
    belongingWeek = dto.belongingWeek,
    weightKg = dto.weightKg,
    weightSource = code<WeightSource>(dto.weightSource, "weightSource"),
    aiConsentId = dto.aiConsentId?.toId(),
    trainingConsentId = dto.trainingConsentId?.toId(),
    autoPause = dto.autoPause,
)

/** 013 워치 전송 기록의 tracking. 업로드 DTO와 같은 검증을 거친다. */
fun TrackingDto.toDomainTracking(): DomainResult<Tracking> =
    decodeWire { nested("tracking") { valid(tracking(this@toDomainTracking).validate()) } }

private fun WireScope.tracking(dto: TrackingDto) =
    Tracking(
        endedAt = dto.endedAt,
        elapsedMs = dto.elapsedMs,
        movingMs = dto.movingMs,
        maxContinuousMovingMs = dto.maxContinuousMovingMs,
        durationGoalAchieved = dto.durationGoalAchieved,
        distanceMeters = dto.distanceMeters,
        averagePaceSecPerKm = dto.averagePaceSecPerKm,
        routePoints = dto.routePoints.map { RoutePoint(it.seq, it.at, it.latitude, it.longitude, it.altitudeMeters, it.accuracyMeters) },
        splits = dto.splits.map { Split(it.index, it.distanceMeters, it.movingMs, it.paceSecPerKm) },
        gapSplits = dto.gapSplits.map { Split(it.index, it.distanceMeters, it.movingMs, it.paceSecPerKm) },
        cadenceSamples =
            each("cadenceSamples", dto.cadenceSamples) {
                CadenceSample(it.seq, it.at, it.spm, code<CadenceSource>(it.source, "source"))
            },
        stepCount = dto.stepCount,
        pauses = each("pauses", dto.pauses) { Pause(it.startedAt, it.endedAt, code<PauseKind>(it.kind, "kind")) },
        weather = dto.weather.map { WeatherHour(it.at, it.windSpeedMps, it.windDirectionDegrees) },
        heartRateSamples =
            dto.heartRateSamples?.let { samples ->
                each(
                    "heartRateSamples",
                    samples,
                ) { HeartRateSample(it.seq, it.at, it.bpm, it.trusted, code<HeartRateSource>(it.source, "source")) }
            },
        fatigueSignals =
            each("fatigueSignals", dto.fatigueSignals) {
                FatigueSignal(
                    it.id.toId(),
                    code<FatigueSignalKind>(it.kind, "kind"),
                    it.startedAt,
                    it.endedAt,
                    it.causes,
                    it.evidence,
                    it.sensitive,
                    it.spoken,
                    it.ruleVersion,
                )
            },
        voiceLogs =
            dto.voiceLogs.map {
                VoiceLog(
                    it.at,
                    it.phraseKey,
                    it.text,
                    it.triggerSignalId?.toId(),
                    it.metronomeRequested,
                    it.ruleVersion,
                )
            },
        intervals = dto.intervals?.let { list -> each("intervals", list) { interval(it) } },
        trackingEndReason = codeOrNull<TrackingEndReason>(dto.trackingEndReason, "trackingEndReason"),
        segments =
            each("segments", dto.segments) {
                TrackSegment(
                    it.seq,
                    code<TrackSegmentKind>(it.kind, "kind"),
                    it.startedAt,
                    it.endedAt,
                    it.headingDegrees,
                    it.headwindMps,
                    it.announced,
                )
            },
        completed = dto.completed,
        goalCompletedAt = dto.goalCompletedAt,
        cadenceValid = dto.cadenceValid,
        trackingRuleVersion = dto.trackingRuleVersion,
        intervalSummary = dto.intervalSummary?.let { nested("intervalSummary") { intervalSummary(it) } },
        fatigueEvaluation = dto.fatigueEvaluation?.let { nested("fatigueEvaluation") { fatigueEvaluation(it) } },
    )

private fun WireScope.interval(dto: IntervalDto) =
    Interval(
        index = dto.index,
        kind = code<IntervalKind>(dto.kind, "kind"),
        plannedMs = dto.plannedMs,
        targetPace = paceOrNull(dto.targetPace, "targetPace"),
        targetHeartRateMin = dto.targetHeartRateMin,
        targetHeartRateMax = dto.targetHeartRateMax,
        adjusted = dto.adjusted,
        originalTargetPace = paceOrNull(dto.originalTargetPace, "originalTargetPace"),
        startedAt = dto.startedAt,
        endedAt = dto.endedAt,
        movingMs = dto.movingMs,
        averagePaceSecPerKm = dto.averagePaceSecPerKm,
        inRangeTimeRatio = dto.inRangeTimeRatio,
        inHeartRateRangeRatio = dto.inHeartRateRangeRatio,
        excluded = dto.excluded,
        excludedReason = codeOrNull<IntervalExcludedReason>(dto.excludedReason, "excludedReason"),
    )

private fun WireScope.intervalSummary(dto: IntervalSummaryDto) =
    IntervalSummary(
        variant = code<IntervalVariant>(dto.variant, "variant"),
        source = code<IntervalSource>(dto.source, "source"),
        stageTargetPace = pace(dto.stageTargetPace, "stageTargetPace"),
        maxHeartRate = dto.maxHeartRate,
        maxHeartRateEstimated = dto.maxHeartRateEstimated,
        plannedWorkSegments = dto.plannedWorkSegments,
        finishedWorkSegments = dto.finishedWorkSegments,
        completed = dto.completed,
        fastAverageRatio = dto.fastAverageRatio,
        recoveryAverageRatio = dto.recoveryAverageRatio,
        judgeable = dto.judgeable,
        passed = dto.passed,
        adjustmentCount = dto.adjustmentCount,
        adjustments =
            each("adjustments", dto.adjustments) {
                IntervalAdjustment(
                    it.at,
                    code<IntervalAdjustmentReason>(it.reason, "reason"),
                    it.signalId.toId(),
                    it.segmentIndex,
                    paceOrNull(it.fromPace, "fromPace"),
                    paceOrNull(it.toPace, "toPace"),
                )
            },
        finishSuggestedAt = dto.finishSuggestedAt,
        ruleVersion = dto.ruleVersion,
    )

private fun WireScope.fatigueEvaluation(dto: FatigueEvaluationDto) =
    FatigueEvaluation(
        ruleVersion = dto.ruleVersion,
        evaluated = dto.evaluated,
        notEvaluatedReason = codeOrNull<FatigueNotEvaluatedReason>(dto.notEvaluatedReason, "notEvaluatedReason"),
        sensitive = dto.sensitive,
        sensitiveReasons = dto.sensitiveReasons.map { code<SensitiveReason>(it, "sensitiveReasons") }.toSet(),
        cadenceAvailable = dto.cadenceAvailable,
        gapAvailable = dto.gapAvailable,
        hrLimitBpm = dto.hrLimitBpm,
        hrLimitSource = codeOrNull<HrLimitSource>(dto.hrLimitSource, "hrLimitSource"),
        decouplingPct = dto.decouplingPct,
        driftDetected = dto.driftDetected,
        overloadTotalMs = dto.overloadTotalMs,
        liveEvaluated = dto.liveEvaluated,
        evaluatedAt = dto.evaluatedAt,
    )

@Suppress("DEPRECATION")
private fun WireScope.report(
    runId: Id,
    dto: ReportDto,
) = Report(
    perceivedExertion = dto.perceivedExertion,
    inRangeTimeRatio = dto.inRangeTimeRatio,
    splitPaceVariationSecPerKm = dto.splitPaceVariationSecPerKm,
    splitPaceCv = dto.splitPaceCv,
    passed = dto.passed,
    calories =
        dto.calories?.let {
            nested("calories") {
                CalorieEstimate(
                    runId,
                    it.weightKg,
                    code<WeightSource>(it.weightSource, "weightSource"),
                    it.movingMs,
                    it.paceSecPerKm,
                    it.metVersion,
                    it.caloriesKcal,
                    it.calculatedAt,
                )
            }
        },
    targetDistanceMeasurement =
        dto.targetDistanceMeasurement?.let {
            TargetDistanceMeasurement(runId, it.targetDistanceMeters, it.movingMs, it.reachedAt, it.calculatedAt, it.ruleVersion)
        },
    recommendation =
        dto.recommendation?.let {
            nested("recommendation") { Recommendation(code<RecommendationKind>(it.kind, "kind"), it.reason, it.userChoice, it.chosenAt) }
        },
    ruleVersion = dto.ruleVersion,
    improvement =
        dto.improvement?.let { nested("improvement") { Improvement(code<ImprovementKind>(it.kind, "kind"), it.phraseKey, it.numbers) } },
    gapSource = codeOrNull<GapSource>(dto.gapSource, "gapSource"),
    elevationProfile =
        dto.elevationProfile?.let { profile ->
            ElevationProfile(
                profile.dataset,
                profile.points.map { ElevationPoint(it.distanceMeters, it.elevationMeters) },
                profile.fetchedAt,
            )
        },
)

private fun WireScope.judgement(dto: JudgementDto) =
    Judgement(code<JudgementStatus>(dto.status, "status"), dto.finalizedAt, dto.promotionApplied, dto.stageRunRecognized)
