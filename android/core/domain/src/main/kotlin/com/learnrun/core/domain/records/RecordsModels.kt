package com.learnrun.core.domain.records

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.port.FeedbackView
import com.learnrun.core.domain.report.RunResultSummary
import com.learnrun.core.domain.report.judge.PaceJudgementChart
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset

/** 양 끝 날짜를 포함한다. 기록의 저장된 localDate로 조회한다. */
data class LocalDateRange(
    val from: LocalDate,
    val to: LocalDate,
)

/** 달리기 시작 체중의 PROFILE/DEFAULT 출처와 구분한다. */
enum class WeightRecordSource {
    MANUAL,
    HEALTH_CONNECT,
}

enum class WeightEntryPoint {
    RECORDS,
    ONBOARDING,
    GOAL_CHANGE,

    // 019 FR-018: 설정 > 프로필 체중 줄. 011 계약 1.1.0, 서버 V53.
    PROFILE,
    HEALTH_CONNECT,
}

/** Append-only 원본. 서버 메타데이터는 아직 반영되지 않았으면 null이다. */
data class WeightRecord(
    val id: Id,
    val userId: Id,
    val measuredAt: Instant,
    val zoneId: ZoneId,
    val localDate: LocalDate,
    val weightKg: Double,
    val source: WeightRecordSource,
    val entryPoint: WeightEntryPoint?,
    val externalRecordId: String?,
    val createdAt: Instant,
    val revision: Long?,
    val updatedAt: Instant?,
    val changeSeq: Long?,
    val syncState: SyncState,
)

data class ManualWeightInput(
    val measuredAt: Instant,
    val zoneId: ZoneId,
    val weightKg: Double,
)

data class HealthConnectWeight(
    val externalRecordId: String,
    val measuredAt: Instant,
    val zoneOffset: ZoneOffset?,
    val weightKg: Double,
)

data class HcImportResult(
    val imported: Int,
    val skippedDuplicate: Int,
    val skippedOutOfRange: Int,
)

data class DailyWeight(
    val localDate: LocalDate,
    val weightKg: Double,
    val source: WeightRecordSource,
    val recordId: Id,
)

data class DistanceMilestone(
    val id: Id,
    val userId: Id,
    val targetKey: String,
    val catalogVersion: String,
    val runId: Id,
    val cumulativeBeforeMeters: Double,
    val cumulativeAfterMeters: Double,
    val reachedAt: Instant,
    val celebratedAt: Instant?,
    val revision: Long?,
    val updatedAt: Instant?,
    val changeSeq: Long?,
    val syncState: SyncState,
)

data class MilestoneForRun(
    val targetKey: String,
    val targetName: String,
    val distanceMeters: Double,
    val celebratedAt: Instant?,
)

enum class ComparisonUnit {
    COUNT,
    TIMES,
    LAPS,
}

enum class ComparisonCategory {
    HEIGHT,
    ROUTE,
    COURSE,
}

data class ComparisonTarget(
    val key: String,
    val name: String,
    val distanceMeters: Double,
    val unit: ComparisonUnit,
    val category: ComparisonCategory,
)

enum class ComparisonForm {
    MULTIPLE_INT,
    MULTIPLE_ONE_DECIMAL,
    HALF,
    ONE_THIRD,
    PERCENT,
}

data class ComparisonPhrase(
    val targetKey: String,
    val ratio: Double,
    val form: ComparisonForm,
    val displayValue: String,
)

enum class ViewOrigin {
    RESULT_SCREEN,
    RECORD_DETAIL,
    RESTORE,
}

data class RecordAssessment(
    val type: MeasurementType,
    val valid: Boolean,
    val invalidReason: String?,
    val ladderChoice: LadderChoice?,
    val perceivedExertion: Int? = null,
)

/** 거리·시간의 null은 결측이다. 표시나 집계 단계에서 0으로 채우지 않는다. */
data class RecordListItem(
    val runId: Id,
    val startedAt: Instant,
    val localDate: LocalDate,
    val kind: RunKind,
    val distanceMeters: Double?,
    val movingMs: Long?,
    val isNewResult: Boolean,
    val notUploaded: Boolean,
    val assessment: RecordAssessment?,
    /** 결과 화면과 같은 기준의 판정([RecordVerdictRule]). 측정이거나 값이 없으면 null이다. */
    val verdict: RecordVerdict?,
    /** 004 승급 반영 여부(`judgement.promotionApplied`). 기록 도전이 승급으로 이어졌을 때만 true다(DEC-011-14). */
    val promoted: Boolean,
    /** 시작 당시 여정 종류(001 계약 1.6.0). 1.6.0 전 run과 측정은 null이다. */
    val journeyKind: JourneyKind? = null,
    /** 시작 당시 선택 스테이지(없으면 현재 스테이지). 여정마다 1부터라 화면에서 [journeyKind]와 함께 보인다. */
    val stageNumber: Int? = null,
    /** 시작 당시 시간대. 현재 기기 시간대로 과거 기록의 시각을 바꾸지 않는다. */
    val zoneId: ZoneId,
)

data class RunCadenceSummary(
    val runId: Id,
    val avgSpm: Double,
    val validMs: Long,
    val trackingRevision: Long,
)

data class RecordCalories(
    val kcal: Double?,
    val weightSource: WeightSource,
)

data class DurationAxisDetail(
    val movingMs: Long?,
    val maxContinuousMovingMs: Long?,
    val durationGoalAchieved: Boolean?,
)

/**
 * 늘리기 여정의 고정 시간 안 거리(001 `FixedTimeDistanceMeasurement`). 009가 저장한 값만 읽고 다시 계산하지 않는다.
 * report가 없으면 계산 중, report가 있는데 행이 없으면 이동 시간이 고정 시간에 못 닿은 것이다.
 */
sealed interface FixedTimeDistanceState {
    data object Calculating : FixedTimeDistanceState

    data class Measured(
        val fixedDurationMs: Long,
        val distanceMeters: Double,
        /** 그 run의 목표 거리(`goalSnapshot.goal.distanceMeters`). 비어 있으면 목표 없이 거리만 보인다. */
        val targetDistanceMeters: Double?,
    ) : FixedTimeDistanceState

    data object Incomplete : FixedTimeDistanceState
}

/** 버티기 여정 거리 고정 기록의 가장 긴 연속 구간 거리. 값이 없으면 null이고 총 거리로 채우지 않는다. */
data class HoldDistanceDetail(
    val maxContinuousDistanceMeters: Double?,
)

/** 실측값 계산 대기와 004의 판정 대기는 서로 다른 상태다. */
sealed interface TargetDistanceState {
    data object Calculating : TargetDistanceState

    data class Measured(
        val movingMs: Long,
    ) : TargetDistanceState

    data object Incomplete : TargetDistanceState
}

/** 012 XpLine의 조회용 타입. 적립 계산이나 지급은 011이 하지 않는다. */
enum class RecordXpReason {
    MAINTENANCE_COMPLETE,
    CHALLENGE_COMPLETE,
    CHALLENGE_PASS_BONUS,
    ASSESSMENT_COMPLETE,
}

data class RecordXpEntry(
    val reason: RecordXpReason,
    val amount: Int,
)

/** snapshot·report·judgement는 저장 당시 값이다. 현재 프로필이나 단계로 대체하지 않는다. */
data class RecordDetail(
    val runId: Id,
    val startedAt: Instant,
    val kind: RunKind,
    val startConditions: RunStartSnapshot,
    val goalSnapshot: GoalSnapshot,
    val distanceMeters: Double?,
    val elapsedMs: Long?,
    val movingMs: Long?,
    val averagePaceSecPerKm: Double?,
    val splits: List<Split>,
    val stepCount: Long?,
    val cadence: RunCadenceSummary?,
    val calories: RecordCalories,
    val durationAxis: DurationAxisDetail?,
    val report: Report?,
    val judgement: Judgement,
    /** 결과 화면과 같은 기준의 판정([RecordVerdictRule]). 머리 배지와 판정 줄에 쓴다. */
    val verdict: RecordVerdict?,
    val targetDistance: TargetDistanceState?,
    val feedback: FeedbackView,
    /** 늘리기 여정이면 고정 시간 안 거리 상태, 그 밖에는 null(1.6.0). */
    val fixedTimeDistance: FixedTimeDistanceState? = null,
    /** 버티기 여정 거리 고정이면 가장 긴 연속 구간 거리, 그 밖에는 null(1.6.0). */
    val holdDistance: HoldDistanceDetail? = null,
    val xpEntries: List<RecordXpEntry>,
    val assessment: RecordAssessment?,
    val notUploaded: Boolean,
    val xpAvailable: Boolean = false,
    val heartRateSparse: Boolean = false,
    /** 판정 그래프(009 FR-041). 판정 값이 없거나 첫 측정이면 null. */
    val paceChart: PaceJudgementChart? = null,
    /** 결과 화면과 같은 저장값 기반의 시간·목표·종료 근거(543). */
    val resultSummary: RunResultSummary? = null,
)

data class SplitPaceAverage(
    val index: Int,
    val paceSecPerKm: Double,
    val sampleCount: Int,
)

data class DailyDistance(
    val date: LocalDate,
    val meters: Double,
)

data class WeeklySummary(
    val window: LocalDateRange,
    val runCount: Int,
    val avgDistanceMeters: Double?,
    val avgMovingMs: Double?,
    val aggregatePaceSecPerKm: Double?,
    val weightedCadenceSpm: Double?,
    val cadenceValidMs: Long,
    val splitPaces: List<SplitPaceAverage>,
    val weekStart: LocalDate,
    val dailyDistances: List<DailyDistance>,
    val weeklyCompleted: Int?,
    val weeklyTarget: Int?,
    val weeklyCaloriesKcal: Double,
    val caloriesMissingCount: Int,
    val defaultWeightUsed: Boolean,
)

/**
 * 성장 지표. `RECORD_*`는 이름만 남기고 거리 고정 축(1.6.0 전 `RECORD`와 새 규칙 `DISTANCE`)을 뜻한다.
 * `DISTANCE`는 새 스테이지 규칙 전 버전의 달리는 거리 축 기록에만 쓴다(1.6.0).
 */
enum class GrowthMetric {
    ASSESSMENT_SUSTAINED,
    CHALLENGE_MOVING,

    /** 늘리기 여정의 고정 시간 안 거리(m). 001 `FixedTimeDistanceMeasurement`를 그대로 쓴다(1.6.0). */
    FIXED_TIME_DISTANCE,
    DISTANCE,
    RECORD_ACTUAL,
    RECORD_ESTIMATE,

    /** 시간 고정 버티기 여정 기록 도전의 쉬지 않고 이어 달린 시간(ms). 006 `maxContinuousMovingMs`를 그대로 쓴다. */
    CONTINUOUS_TIME,

    /** 거리 고정 버티기 여정 기록 도전의 쉬지 않고 이어 달린 거리(m). 006 `maxContinuousDistanceMeters`를 그대로 쓴다. */
    CONTINUOUS_DISTANCE,
    ;

    /** 값이 작을수록 좋아진 것인가. 목표 거리 완주 시간만 그렇다. */
    val lowerIsBetter: Boolean get() = this == RECORD_ACTUAL || this == RECORD_ESTIMATE

    /** 값이 시간(ms)인가. 아니면 거리(m)다. */
    val isTime: Boolean
        get() = this in TIME_METRICS

    private companion object {
        val TIME_METRICS = setOf(RECORD_ACTUAL, RECORD_ESTIMATE, CONTINUOUS_TIME, ASSESSMENT_SUSTAINED, CHALLENGE_MOVING)
    }
}

/**
 * 같은 key끼리만 선을 잇는다. [axis]는 성장세 축이라 거리 고정은 `RECORD`, 이전 달리는 거리는 `DISTANCE`다.
 * [fixedDurationMs]는 `FIXED_TIME_DISTANCE`·`CONTINUOUS_TIME`의 고정 시간이다(1.6.0). `CONTINUOUS_DISTANCE`의 [targetDistanceMeters]는 버티기 여정의 고정 거리다.
 */
data class SeriesKey(
    val axis: Axis,
    val metric: GrowthMetric,
    val targetDistanceMeters: Double?,
    val configuration: AssessmentConfiguration?,
    val fixedDurationMs: Long? = null,
)

enum class GrowthValueState {
    VALUE,
    CALCULATING,
    INCOMPLETE,
    MISSING_MEASUREMENT_INFO,
}

data class StageNumbers(
    val current: Int?,
    val selected: Int?,
    val challenge: Int?,
)

data class GrowthPoint(
    val seriesKey: SeriesKey,
    val sourceRunId: Id,
    val measurementId: Id?,
    val at: Instant,
    val value: Double?,
    val valueState: GrowthValueState,
    val judgementState: JudgementStatus,
    val isFirstValid: Boolean,
    val isLatestValid: Boolean,
    val ladderId: Id?,
    val stageNumbers: StageNumbers?,
    val goal: Goal?,
    val challengeGoal: Goal?,
    val promotionApplied: Boolean,
    val estimateSourceDistanceMeters: Double?,
    val localDate: LocalDate? = null,
    val zoneId: ZoneId? = null,
    /** 원본 run 종류. 승급 줄은 판정 상태가 아니라 이 값으로 기록 도전 여부를 정한다(DEC-011-10). */
    val runKind: RunKind,
    /** 시작 당시 여정. 1.6.0 전 run과 측정은 null이다. */
    val journeyId: Id? = null,
    val journeyKind: JourneyKind? = null,
    /** run 시작 조건·측정 결과에 저장된 스테이지 규칙 버전. 거리 축 기록을 가르는 데만 쓴다. */
    val ruleVersion: String? = null,
    /**
     * 고정 시간을 못 채운(`INCOMPLETE`) 늘리기 도전이 멈출 때까지 달린 저장 거리(m). 성장 곡선에서 실패 점의 높이로만 쓰고,
     * 고정 시간 안 거리([value])나 최고 기록·비교에는 쓰지 않는다.
     */
    val partialDistanceMeters: Double? = null,
) {
    val metric: GrowthMetric get() = seriesKey.metric
}

/** connectPoints=false면 예상값처럼 점만 표시한다. VALUE 이외의 점은 선에 연결하지 않는다. */
data class GrowthSeries(
    val key: SeriesKey,
    val points: List<GrowthPoint>,
    val connectPoints: Boolean,
)

/**
 * [axis]는 성장세 축이다. `DURATION` 시간 고정, `RECORD` 거리 고정, `DISTANCE` 새 규칙 전 달리는 거리(이전 축).
 * [ladderHistory]는 여정 전환 이력이고, [journeyKinds]는 이력의 이전 여정 종류를 찾는 데 쓴다.
 */
data class GrowthView(
    val axis: Axis?,
    val targetDistanceMeters: Double?,
    val availableAxes: List<Axis>,
    val availableTargetDistancesMeters: List<Double>,
    val series: List<GrowthSeries>,
    val ladderHistory: List<LadderReplacementHistory>,
    val fixedDurationMs: Long? = null,
    val availableFixedDurationsMs: List<Long> = emptyList(),
    val journeyKinds: Map<Id, JourneyKind> = emptyMap(),
    /** 저장된 여정. 목표를 바꾼 기록의 이전·새 목표와 이전 목표 화면 머리에 쓴다. */
    val journeys: Map<Id, GrowthJourney> = emptyMap(),
    /** 지금 사다리의 첫 스테이지 목표(004 `StageState.firstStageGoal`). 아직 도전 기록이 없을 때 출발점으로 보인다. */
    val startGoal: GrowthStartGoal? = null,
    /** 처음 달과 이번 달의 평균 페이스·케이던스. 저장된 run 값을 묶기만 한다. */
    val bodySignals: GrowthBodySignals? = null,
    /** 지금까지 달린 횟수·거리·승급 횟수. */
    val totals: GrowthTotals? = null,
    /**
     * 여정별 최고 기록. 시간 고정(늘리기)은 고정 시간 안 거리의 최댓값(m), 거리 고정은 목표 거리 완주 시간의 최솟값(ms)이다.
     * 저장된 기록 도전 값만 읽고, 값이 없는 여정은 키가 없다.
     */
    val journeyBests: Map<Id, GrowthJourneyBest> = emptyMap(),
)

data class GrowthJourneyBest(
    val metric: GrowthMetric,
    val value: Double,
)

data class GrowthJourney(
    val id: Id,
    val kind: JourneyKind,
    val axis: Axis,
    val fixedGoal: Goal,
    val startedAt: Instant,
    val endedAt: Instant?,
)

/**
 * 첫 스테이지 목표. [holdPace]는 버티기 여정의 목표 페이스 범위다. 버티기는 모든 단계가 1단계 범위를 그대로 쓰므로(004 FR-007)
 * 지금 스테이지의 범위가 곧 1단계 범위다. 다른 여정은 null이다.
 */
data class GrowthStartGoal(
    val stageNumber: Int,
    val goal: Goal,
    val holdPace: PaceRange? = null,
)

/** 한 달의 평균. 페이스는 이동 시간 합 ÷ 거리 합, 케이던스는 유효 시간 가중 평균이다([SevenDaySummaryCalculator]). */
data class GrowthMonthlyBody(
    val month: YearMonth,
    val paceSecPerKm: Double?,
    val cadenceSpm: Double?,
)

/** [months]는 값이 있는 달을 오래된 순으로 최근 [GrowthBodySignalsCalculator.MAX_MONTHS]개까지 담는다. 선 그래프에 쓴다. */
data class GrowthBodySignals(
    val first: GrowthMonthlyBody,
    val latest: GrowthMonthlyBody,
    val months: List<GrowthMonthlyBody> = listOf(first, latest),
)

data class GrowthTotals(
    val runCount: Int,
    val totalMeters: Double,
    val promotedCount: Int,
)

data class CumulativeDistanceCard(
    val totalMeters: Double,
    val phrases: List<ComparisonPhrase>,
    val emptyGuide: Boolean,
)

/** 009 CardKind와 달리 카드가 아직 없는 날(NONE)도 표현한다. */
enum class AlbumCardKind {
    PHOTO,
    AUTO,
    NONE,
}

/**
 * 앨범 칸 하나(하루). 칸에는 그림과 날짜만 그린다(DEC-011-16).
 * [photoPath]는 PHOTO 칸의 대표 사진 카드의 사진만 담은 이미지 경로(009 `CardPhotoFiles`)이고, 파일이 없으면 화면이 [stageNumber] 섬을 그린다.
 */
data class AlbumDayCell(
    val month: YearMonth,
    val localDate: LocalDate,
    val runIds: List<Id>,
    val cardKind: AlbumCardKind,
    val isToday: Boolean,
    val photoPath: String? = null,
    // 그날 첫 run의 선택 스테이지. 측정만 있으면 1.
    val stageNumber: Int = 1,
    val distanceMeters: Double = 0.0,
)

/** 한 달의 앨범. [cells]는 그 달 전체(최신순)이고 월 통계도 그 달 전체 기준이다(DEC-011-16, 페이지 없음). */
data class AlbumMonth(
    val month: YearMonth,
    val cells: List<AlbumDayCell>,
    // 그 달 사진 카드 수(카드 기준, 하루 두 장이면 2).
    val photoCards: Int = 0,
) {
    val runDays: Int get() = cells.size
    val totalDistanceMeters: Double get() = cells.sumOf { it.distanceMeters }
}

enum class WeightComparisonState {
    OK,
    INSUFFICIENT,
}

data class WeeklyWeightComparison(
    val thisWeekKg: Double?,
    val lastWeekKg: Double?,
    val state: WeightComparisonState,
)

/** 접힘·펼침은 화면 상태이며 조회 모델에 넣지 않는다. */
data class WeightTrend(
    val points: List<DailyWeight>,
    val weeklyComparison: WeeklyWeightComparison,
    val emptyGuide: Boolean,
)
