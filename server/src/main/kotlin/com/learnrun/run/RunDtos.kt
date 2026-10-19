package com.learnrun.run

import com.fasterxml.jackson.annotation.JsonInclude
import com.fasterxml.jackson.databind.JsonNode
import com.learnrun.shared.error.ErrorResponse
import com.learnrun.shared.event.RunSection
import com.learnrun.shared.model.Axis
import com.learnrun.shared.model.Goal
import com.learnrun.shared.model.PaceRange
import com.learnrun.stage.MeasurementConfiguration
import com.learnrun.stage.RunKind
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

/*
 * openapi.yaml 1.1.0 run schema. 필드 이름은 계약과 같다.
 * 기본값이 없는 생성자 인자는 계약의 required 필드다(null 허용이어도 키는 있어야 한다).
 * 기본값이 있는 인자는 1.1.0에서 더한 선택 필드이고, 1.0.0 payload에 없으면 null·빈 목록으로 읽는다.
 */

enum class RunMode {
    PHONE,
    PHONE_WATCH,
    WATCH,
}

enum class WeightSource {
    PROFILE,
    DEFAULT,
}

enum class PhonePosition {
    POCKET,
    ARMBAND,
    HAND,
}

enum class GoalSnapshotKind {
    STAGE,
    ASSESSMENT,
}

data class GoalSnapshot(
    val kind: GoalSnapshotKind,
    val goal: Goal?,
    val ladderId: UUID?,
    val stageNumber: Int?,
    val assessmentConfiguration: MeasurementConfiguration?,
    val safetyLimitMs: Long?,
)

data class CheckIn(
    val pain: Boolean,
    // 1.0.0 단일 부위(deprecated). 1.1.0을 쓰는 쪽은 null로 보낸다.
    val painArea: String?,
    val fatigue: Int,
    val recordedAt: Instant,
    val painAreas: List<String> = emptyList(),
)

data class RunStart(
    val kind: RunKind,
    val goalSnapshot: GoalSnapshot,
    val mode: RunMode,
    val startedAt: Instant,
    val axis: Axis,
    val targetDistanceMeters: Double?,
    val ladderId: UUID?,
    val currentStageNumber: Int?,
    val selectedStageNumber: Int?,
    val challengeStageNumber: Int?,
    val challengeGoal: Goal?,
    val targetPace: PaceRange?,
    val zoneId: String,
    val localDate: LocalDate,
    val belongingWeek: LocalDate,
    val weightKg: Double,
    val weightSource: WeightSource,
    val phonePosition: PhonePosition?,
    val checkIn: CheckIn?,
    val aiConsentId: UUID?,
    val trainingConsentId: UUID?,
    // schema가 null을 허용하지 않아 값이 없으면 키를 뺀다.
    @field:JsonInclude(JsonInclude.Include.NON_NULL)
    @get:JsonInclude(JsonInclude.Include.NON_NULL)
    val autoPause: Boolean? = null,
)

data class RoutePoint(
    val seq: Int,
    val at: Instant,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double?,
    val accuracyMeters: Double,
)

data class Split(
    val index: Int,
    val distanceMeters: Double,
    val movingMs: Long,
    val paceSecPerKm: Double?,
)

enum class CadenceSource {
    PHONE,
    WATCH,
}

data class CadenceSample(
    val seq: Int,
    val at: Instant,
    val spm: Double,
    val source: CadenceSource,
)

enum class HeartRateSource {
    WATCH_LIVE,
    WATCH_RETRY,
    HEALTH_CONNECT,
}

data class HeartRateSample(
    val seq: Int,
    val at: Instant,
    val bpm: Int,
    val trusted: Boolean,
    val source: HeartRateSource,
)

enum class PauseKind {
    AUTO,
    MANUAL,
}

data class Pause(
    val startedAt: Instant,
    val endedAt: Instant?,
    val kind: PauseKind,
)

data class WeatherHour(
    val at: Instant,
    val windSpeedMps: Double,
    val windDirectionDegrees: Double,
)

enum class FatigueSignalKind {
    FATIGUE,
    OVERLOAD,
    DRIFT,
}

data class FatigueSignal(
    val id: UUID,
    val kind: FatigueSignalKind,
    val startedAt: Instant,
    val endedAt: Instant?,
    val causes: List<String>,
    val evidence: Map<String, Double>,
    val sensitive: Boolean,
    val spoken: Boolean,
    val ruleVersion: String,
)

data class VoiceLog(
    val at: Instant,
    val phraseKey: String,
    val text: String,
    val triggerSignalId: UUID?,
    val metronomeRequested: Boolean,
    val ruleVersion: String,
)

enum class IntervalKind {
    WARMUP,
    FAST,
    RECOVERY,
    COOLDOWN,
}

// 1.1.0에서 코드 목록을 고정했다(007).
enum class IntervalExcludedReason {
    PAUSED,
    SIGNAL_LOST,
    STOPPED_EXCLUDED,
    APP_GAP,
    UNFINISHED,
}

data class Interval(
    val index: Int,
    val kind: IntervalKind,
    val plannedMs: Long,
    val targetPace: PaceRange?,
    val targetHeartRateMin: Int?,
    val targetHeartRateMax: Int?,
    val adjusted: Boolean,
    val originalTargetPace: PaceRange?,
    val startedAt: Instant?,
    val endedAt: Instant?,
    val movingMs: Long?,
    val averagePaceSecPerKm: Double?,
    val inRangeTimeRatio: Double?,
    val inHeartRateRangeRatio: Double?,
    val excluded: Boolean,
    val excludedReason: IntervalExcludedReason?,
)

// 1.1.0에서 코드 목록을 고정했다(006).
enum class TrackingEndReason {
    USER,
    GOAL,
    SAFETY_LIMIT,
    STOP,
    APP_EXIT,
    PERMISSION_REVOKED,
    LOCATION_OFF,
    START_FAILED,
}

enum class TrackSegmentKind {
    SIGNAL_LOST,
    STOPPED_EXCLUDED,
    HEADWIND,
    APP_GAP,
}

data class TrackSegment(
    val seq: Int,
    val kind: TrackSegmentKind,
    val startedAt: Instant,
    val endedAt: Instant?,
    val headingDegrees: Double?,
    val headwindMps: Double?,
    val announced: Boolean,
)

enum class IntervalVariant {
    DEFAULT,
    WALK_RUN,
}

enum class IntervalSource {
    PLACEMENT,
    USER_SELECTED,
}

enum class IntervalAdjustmentReason {
    FATIGUE,
    OVERLOAD,
}

data class IntervalAdjustment(
    val at: Instant,
    val reason: IntervalAdjustmentReason,
    val signalId: UUID,
    val segmentIndex: Int,
    val fromPace: PaceRange?,
    val toPace: PaceRange?,
)

data class IntervalSummary(
    val variant: IntervalVariant,
    val source: IntervalSource,
    val stageTargetPace: PaceRange,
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
    val adjustments: List<IntervalAdjustment>,
    val finishSuggestedAt: Instant?,
    val ruleVersion: String,
)

enum class NotEvaluatedReason {
    TOO_SHORT,
    NO_PACE_DATA,
}

enum class SensitiveReason {
    CHECKIN_PAIN,
    CHECKIN_FATIGUE,
    PREV_RPE_HIGH,
    PREV_STAGE_FAILED,
}

enum class HrLimitSource {
    BIRTH_YEAR,
    DEFAULT,
}

data class FatigueEvaluation(
    val ruleVersion: String,
    val evaluated: Boolean,
    val notEvaluatedReason: NotEvaluatedReason?,
    val sensitive: Boolean,
    // 계약이 uniqueItems라 중복을 조용히 합치지 않도록 List로 받아 검사한다.
    val sensitiveReasons: List<SensitiveReason>,
    val cadenceAvailable: Boolean,
    val gapAvailable: Boolean,
    val hrLimitBpm: Int?,
    val hrLimitSource: HrLimitSource?,
    val decouplingPct: Double?,
    val driftDetected: Boolean?,
    val overloadTotalMs: Long?,
    val liveEvaluated: Boolean,
    val evaluatedAt: Instant,
)

data class Tracking(
    val endedAt: Instant?,
    val elapsedMs: Long,
    val movingMs: Long,
    val maxContinuousMovingMs: Long?,
    val durationGoalAchieved: Boolean?,
    val distanceMeters: Double,
    val averagePaceSecPerKm: Double?,
    val routePoints: List<RoutePoint>,
    val splits: List<Split>,
    val gapSplits: List<Split>,
    val cadenceSamples: List<CadenceSample>,
    val stepCount: Long?,
    val pauses: List<Pause>,
    val weather: List<WeatherHour>,
    val heartRateSamples: List<HeartRateSample>?,
    val fatigueSignals: List<FatigueSignal>,
    val voiceLogs: List<VoiceLog>,
    val intervals: List<Interval>?,
    val trackingEndReason: TrackingEndReason?,
    val segments: List<TrackSegment> = emptyList(),
    val completed: Boolean? = null,
    val goalCompletedAt: Instant? = null,
    val cadenceValid: Boolean? = null,
    val trackingRuleVersion: String? = null,
    val intervalSummary: IntervalSummary? = null,
    val fatigueEvaluation: FatigueEvaluation? = null,
)

data class CalorieEstimate(
    val weightKg: Double,
    val weightSource: WeightSource,
    val movingMs: Long,
    val paceSecPerKm: Double?,
    val metVersion: String,
    val caloriesKcal: Double,
    val calculatedAt: Instant,
)

data class TargetDistanceMeasurement(
    val targetDistanceMeters: Double,
    val movingMs: Long,
    val reachedAt: Instant,
    val calculatedAt: Instant,
    val ruleVersion: String,
)

enum class RecommendationKind {
    MAINTENANCE,
    CHALLENGE,
    NONE,
}

data class Recommendation(
    val kind: RecommendationKind,
    val reason: String?,
    val userChoice: String?,
    val chosenAt: Instant?,
)

enum class ImprovementKind {
    FATIGUE,
    VARIATION,
    FAST,
    SLOW,
    NONE,
}

data class Improvement(
    val kind: ImprovementKind,
    val phraseKey: String,
    val numbers: Map<String, Double>,
)

enum class GapSource {
    DEM,
    DEVICE,
    NONE,
}

data class ElevationPoint(
    val distanceMeters: Double,
    val elevationMeters: Double?,
)

data class ElevationProfile(
    val dataset: String,
    val points: List<ElevationPoint>,
    val fetchedAt: Instant,
)

data class Report(
    val perceivedExertion: Int?,
    val inRangeTimeRatio: Double?,
    // 1.0.0 필드(deprecated). 1.1.0은 splitPaceCv를 쓰고 이 값은 null로 보낸다.
    val splitPaceVariationSecPerKm: Double?,
    val passed: Boolean?,
    val calories: CalorieEstimate?,
    val targetDistanceMeasurement: TargetDistanceMeasurement?,
    val recommendation: Recommendation?,
    val ruleVersion: String,
    val splitPaceCv: Double? = null,
    val improvement: Improvement? = null,
    val gapSource: GapSource? = null,
    val elevationProfile: ElevationProfile? = null,
)

enum class JudgementStatus {
    PENDING,
    PASSED,
    FAILED,
    NOT_APPLICABLE,
}

data class Judgement(
    val status: JudgementStatus,
    val finalizedAt: Instant?,
    val promotionApplied: Boolean,
    val stageRunRecognized: Boolean?,
)

/** payload는 section에 따라 schema가 달라 JsonNode로 받고 [RunPayloadValidator]가 타입으로 바꾼다. */
data class RunMutation(
    val mutationId: UUID,
    val runId: UUID,
    val section: RunSection,
    val baseRevision: Long,
    val payload: JsonNode,
)

data class RunBatch(
    val contractVersion: String,
    val items: List<RunMutation>,
)

enum class BatchItemStatus {
    APPLIED,
    DUPLICATE,
    CONFLICT,
    REJECTED,
}

data class BatchItemResult(
    val mutationId: UUID,
    val entityId: UUID,
    val status: BatchItemStatus,
    val revision: Long?,
    val sectionRevision: Long?,
    val updatedAt: Instant?,
    val error: ErrorResponse?,
)

data class BatchResult(
    val results: List<BatchItemResult>,
)

data class SectionRevisions(
    val start: Long,
    val tracking: Long,
    val report: Long,
    val judgement: Long,
)

/** openapi `Run`. */
data class RunView(
    val id: UUID,
    val userId: UUID,
    val contractVersion: String,
    val start: RunStart,
    val tracking: Tracking?,
    val report: Report?,
    val judgement: Judgement?,
    val sectionRevisions: SectionRevisions,
    val revision: Long,
    val updatedAt: Instant,
)

data class RunPage(
    val items: List<RunView>,
    val nextCursor: String,
    val hasMore: Boolean,
)
