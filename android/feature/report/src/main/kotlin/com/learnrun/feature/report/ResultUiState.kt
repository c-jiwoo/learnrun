package com.learnrun.feature.report

import com.learnrun.core.designsystem.chart.ChartPoint
import com.learnrun.core.designsystem.chart.PaceFlowChartModel
import com.learnrun.core.designsystem.route.RouteMapData
import com.learnrun.core.designsystem.route.RoutePaceTone
import com.learnrun.core.designsystem.route.RouteSample
import com.learnrun.core.domain.assessment.AssessmentRules
import com.learnrun.core.domain.assessment.model.InvalidReason
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.report.AssessmentRecord
import com.learnrun.core.domain.report.ReportDetail
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.ShortRunPolicy
import com.learnrun.core.domain.report.ShortRunRules
import com.learnrun.core.domain.report.card.CardContent
import com.learnrun.core.domain.report.card.CardContentBuilder
import com.learnrun.core.domain.report.coaching.RecommendationReasonMatcher
import com.learnrun.core.domain.report.coaching.ReportPhrases
import com.learnrun.core.domain.report.judge.PaceJudgementChart
import com.learnrun.core.domain.report.judge.PaceJudgementChartBuilder
import com.learnrun.core.domain.report.judge.PaceTone
import com.learnrun.core.domain.report.slot.AiFeedbackSlot
import com.learnrun.core.domain.report.slot.AiFeedbackState
import com.learnrun.core.domain.report.slot.FatigueSectionModel
import com.learnrun.core.domain.report.slot.ResultSlot
import com.learnrun.core.domain.report.slot.SlotModel
import com.learnrun.core.domain.report.slot.XpBadge
import com.learnrun.core.domain.watch.HeartRatePolicy
import com.learnrun.feature.report.charts.toFlowModel
import com.learnrun.feature.report.usecase.MilestoneForRun
import java.time.Instant
import java.time.ZoneId
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * 결과 화면 상태(contracts/screen-slots.md `ResultUiState`). 기록이 Room에서 바뀌면 다시 만들고, 바뀌지 않은 블록은 Compose가 건너뛴다.
 * 비교 대상 축하(011)는 [Ready.celebration]으로 받는다.
 * 체감 강도(US2)는 [Ready.perceivedExertion]·[Ready.asksPerceivedExertion]으로 그린다. 측정 기록은 [Assessment]라 묻지 않는다.
 * 오늘의 한 장(US5)은 [Ready.card] 값으로 자동 카드를 그리고, 사진 카드는 `RecordCardViewModel`이 맡는다.
 */
sealed interface ResultUiState {
    /** 첫 Room 방출 전. */
    data object Loading : ResultUiState

    /** run이 없다. "버리기"로 지웠거나 다른 계정 기록이다. */
    data object Missing : ResultUiState

    /**
     * 실력 측정 기록. 러닝 결과에서는 003 결과 흐름(유효·무효, 체감 강도, 사다리 선택)으로 넘긴다(FR-008·FR-037).
     * 기록 상세에서는 [detail]을 다른 기록 상세와 같은 카드로 그린다(009 US7). 판정 카드 자리에 [Ready.assessment]가 있다.
     */
    data class Assessment(
        val runId: String,
        val detail: Ready? = null,
    ) : ResultUiState

    data class Ready(
        val runId: String,
        val header: ResultHeader,
        val route: RouteMapData,
        val summary: ResultSummary,
        val slots: Map<ResultSlot, SlotModel?>,
        val improvement: ImprovementLine,
        // 측정(NONE)·추천이 없는 report면 null이고 추천 블록을 그리지 않는다.
        val recommendation: RecommendationLine?,
        // 저장된 체감 강도 1~5. 고르지 않았으면 null.
        val perceivedExertion: Int?,
        // 체감 강도를 묻는지. 종료 처리가 report를 쓴 뒤에만 묻는다(체감 강도는 report 영역에 저장한다).
        val asksPerceivedExertion: Boolean = false,
        // 종료 처리(FinalizeRunResultUseCase) 진행 상태. 재열람은 처음부터 DONE이다.
        val finalize: FinalizeStatus = FinalizeStatus.DONE,
        // 이번에 보일 비교 대상 축하(011 이정표). 없으면 축하 블록을 그리지 않는다.
        val celebration: MilestoneForRun? = null,
        // 오늘의 한 장 자동 카드에 얹을 값(US5). 비교 문구는 넣지 않는다.
        val card: CardContent? = null,
        // 머리 디오라마에 쓸 달리기 종류·단계·목표. 없으면 섬 없이 하늘만 그린다.
        val hero: ResultHero? = null,
        val heartRateSparse: Boolean = false,
        // 판정 그래프(FR-041). 판정 값이 있는 기록 도전·기록 유지만 그린다.
        val paceFlow: PaceFlowChartModel? = null,
        // 페이스 흐름 카드 맨 위 한 줄(2026-11-16).
        val paceFlowLine: PaceFlowLine? = null,
        // 기록 종류 카드의 날짜·시각. 러닝을 시작한 당시 시간대로 보인다.
        val startedAt: Instant? = null,
        val zoneId: ZoneId? = null,
        // 피로도 카드의 심박수·케이던스 그래프. 워치 없이 달려 심박수가 없으면 null이다(2026-11-16).
        val vitals: ResultVitals? = null,
        // 실력 측정 기록이면 판정 카드 대신 그리는 측정 결과(009 US7). 측정 결과가 아직 저장되지 않았으면 null이다.
        val assessment: AssessmentResult? = null,
        // 서버에 아직 반영되지 않은 기록이다. 기록 종류 카드에 "업로드 전" 배지를 보인다. 011 기록 상세와 같은 기준(syncState가 SYNCED가 아님)이다.
        val notUploaded: Boolean = false,
    ) : ResultUiState {
        val fatigue: FatigueSectionModel? get() = slots[ResultSlot.FATIGUE] as? FatigueSectionModel
        val aiFeedback: AiFeedbackSlot? get() = slots[ResultSlot.AI_FEEDBACK] as? AiFeedbackSlot
        val xp: XpBadge? get() = slots[ResultSlot.XP] as? XpBadge
    }
}

/**
 * 결과 화면 머리(디오라마)에 보일 시작 조건. 저장된 시작 조건을 그대로 옮기며 판정에는 쓰지 않는다.
 * [stage]는 기록 도전이면 도전 단계, 아니면 고른 단계다. [goalMinutes]·[goalMeters]는 둘 중 하나만 있다.
 */
data class ResultHero(
    val kind: RunKind,
    val stage: Int?,
    val goalMinutes: Int? = null,
    val goalMeters: Double? = null,
    val targetPace: PaceRange? = null,
)

/** 종료 처리 진행 상태(contracts/result-values.md 계산 진입점). */
enum class FinalizeStatus {
    // 종료 직후·결과 알림 진입에서 아직 끝나지 않았다. report가 없으면 "판정 중"이다.
    RUNNING,

    // 끝났거나(이미 끝난 기록 포함) 부를 필요가 없다(기록 목록 재열람).
    DONE,

    // 종료 처리가 실패했다. report가 없으니 "판정 중"·"계산 중"을 보인다.
    FAILED,
}

/** 판정 줄의 통과 자리. */
enum class Verdict {
    PASSED,
    FAILED,

    // 004 판정 중(FR-036). 통과·미통과를 보이지 않는다.
    PENDING,

    // 측정·짧은 기록처럼 통과를 매기지 않는다.
    NONE,
}

/**
 * 판정 카드 아래 줄(2026-11-16). 목표는 늘 거리와 시간이 함께 있어 두 여정 모두 [GOAL_DISTANCE]·[GOAL_TIME] 순서로 보이고,
 * 하나는 고정값을 채웠는지(완주), 다른 하나는 기준(이내·이상) 안인지다. [LATE_PACE]는 깊이 가드(FR-003)다.
 */
enum class JudgeCheckKind {
    GOAL_DISTANCE,
    GOAL_TIME,
    LATE_PACE,
}

/** 판정 줄 하나. [failReason]이면 이 줄이 실패 이유다(완주 → 목표 페이스 유지 → 후반 페이스 → 목표 기준 순서로 처음 걸린 것). */
data class JudgeCheck(
    val kind: JudgeCheckKind,
    val value: JudgeCheckValue,
    val failReason: Boolean = false,
) {
    val good: Boolean? get() = value.good
}

sealed interface JudgeCheckValue {
    // 판정·통과를 모를 때 null
    val good: Boolean?

    /** 종료 처리가 끝나지 않아 아직 모른다. */
    data object Calculating : JudgeCheckValue {
        override val good: Boolean? = null
    }

    /** 고정값을 다 채웠다. "3.00km 완주" 또는 "30:00 완주". */
    data class Completed(
        val distanceMeters: Double? = null,
        val durationMs: Long? = null,
    ) : JudgeCheckValue {
        override val good: Boolean = true
    }

    /** 고정 거리를 못 채웠다. "2.40km · 3km를 못 채웠어요". */
    data class DistanceShort(
        val actualMeters: Double,
        val targetMeters: Double?,
    ) : JudgeCheckValue {
        override val good: Boolean = false
    }

    /** 고정 시간을 못 채웠다. "24:10 · 30분을 못 채웠어요". */
    data class DurationShort(
        val actualMs: Long,
        val targetMs: Long?,
    ) : JudgeCheckValue {
        override val good: Boolean = false
    }

    /** 고정값을 못 채워 기준을 잴 수 없다. "3km를 못 채워 잴 수 없어요" / "30분을 못 채워 잴 수 없어요". */
    data class Unmeasured(
        val fixedMeters: Double? = null,
        val fixedDurationMs: Long? = null,
    ) : JudgeCheckValue {
        override val good: Boolean = false
    }

    /** 줄이기 기준. 목표 거리에 닿은 이동 시간이 목표 기록 이내여야 한다. 목표 기록이 없으면 기록만 보인다. */
    data class TimeWithin(
        val movingMs: Long,
        val targetMs: Long?,
    ) : JudgeCheckValue {
        override val good: Boolean get() = targetMs == null || movingMs <= targetMs

        /** 목표보다 늦은 초. 이내면 0. */
        val overSeconds: Long get() = if (targetMs == null) 0 else ((movingMs - targetMs) / MS_PER_SECOND).coerceAtLeast(0)
    }

    /** 늘리기 기준. 고정 시간 안에 달린 거리가 목표 거리 이상이어야 한다. 여유·경사 보정 없이 실제 거리다(FR-043 2026-11-16 변경). */
    data class DistanceAtLeast(
        val meters: Double,
        val targetMeters: Double,
    ) : JudgeCheckValue {
        override val good: Boolean get() = meters + DISTANCE_EPSILON >= targetMeters

        /** 목표까지 모자란 거리(10m 단위 반올림). 채웠으면 0. */
        val lackMeters: Int get() = if (good) 0 else (((targetMeters - meters) / LACK_STEP_METERS).roundToInt() * LACK_STEP_METERS.toInt())
    }

    /** 후반 페이스(깊이 가드). [slowedAtMinute]가 있으면 그 분쯤 5분 평균이 [limitSecPerKm]보다 느려졌다. */
    data class LatePace(
        val limitSecPerKm: Double,
        val slowedAtMinute: Int?,
    ) : JudgeCheckValue {
        override val good: Boolean get() = slowedAtMinute == null
    }

    private companion object {
        const val MS_PER_SECOND = 1_000L
        const val DISTANCE_EPSILON = 1e-6
        const val LACK_STEP_METERS = 10.0
    }
}

/** 페이스 흐름 카드 맨 위 한 줄. [KEPT]면 [percent]를 함께 쓴다. */
data class PaceFlowLine(
    val kind: Kind,
    val percent: Int? = null,
    val paceSecPerKm: Double? = null,
) {
    enum class Kind {
        // 실력 측정. "평균 7'13\" /km로 달렸어요"
        AVERAGE,

        // "목표 페이스를 84% 유지했어요"
        KEPT,

        // "후반 페이스가 기준보다 느려졌어요"
        LATE_SLOWED,

        // 늘리기 거리만 모자랐다. "페이스는 지켰지만 목표 거리가 모자라요"
        DISTANCE_SHORT,

        // 줄이기 기록만 늦었다. "페이스는 지켰지만 목표 기록보다 느려요"
        TIME_OVER,
    }
}

/**
 * 실력 측정 결과 카드(009 US7). 쉬지 않고 달린 시간을 크게 보이고, 유효 기준 두 줄과 이 측정으로 정해진 것을 보인다.
 * 저장된 측정 결과·추천 기록만 옮긴다. 재측정 수준은 저장하지 않아 다시 계산하지 않는다.
 */
data class AssessmentResult(
    val valid: Boolean,
    val sustainedMs: Long,
    val checks: List<AssessmentCheck>,
    // 값이 없으면(추천 기록 없음·답하기 전) 상자를 그리지 않는다.
    val outcome: AssessmentOutcomeLine?,
)

/** 유효 기준 한 줄. [value]·[threshold]는 이동 시간이면 ms, 거리면 m다. */
data class AssessmentCheck(
    val kind: Kind,
    val met: Boolean,
    val value: Double,
    val threshold: Double,
) {
    enum class Kind { MOVING_TIME, DISTANCE }
}

/** 측정 결과 카드 아래 상자. */
sealed interface AssessmentOutcomeLine {
    /** 첫 실력 측정으로 시작한 첫 여정. */
    data class FirstJourney(
        val journey: JourneyKind?,
        val goal: Goal,
        val pace: PaceRange?,
    ) : AssessmentOutcomeLine

    /** 다시 잰 실력 측정으로 새 여정을 시작했다. */
    data class NewJourney(
        val journey: JourneyKind?,
        val goal: Goal,
        val pace: PaceRange?,
    ) : AssessmentOutcomeLine

    /** 다시 잰 뒤 "지금 여정 계속"을 골랐다. */
    data object KeptJourney : AssessmentOutcomeLine

    /** 무효. [reason]이 모르는 코드면 null이다. */
    data class Invalid(
        val reason: InvalidReason?,
    ) : AssessmentOutcomeLine
}

/** 피로도 카드 그래프 한 줄. x는 이동 시간(분), y는 값. [average]·[max]는 제목 옆 숫자다. */
data class VitalSeries(
    val points: List<Pair<Double, Double>>,
    val average: Int,
    val max: Int,
)

/** 워치를 찬 러닝의 심박수·케이던스. */
data class ResultVitals(
    val heartRate: VitalSeries,
    val cadence: VitalSeries?,
)

/** 짧은 기록(FR-006) 판정 줄 대신 보이는 내용. */
enum class ShortRunNotice {
    // "저장할까요?"(보관 / 버리기)
    ASK,

    // 보관했거나, 이미 서버에 반영돼 버리기를 해도 지우지 않았다. "판정 없이 보관" 문구.
    KEPT_WITHOUT_JUDGEMENT,

    // 묻지 않는 짧은 기록(다시 열기·hold 해제 뒤). 판정하지 않았다는 안내만.
    NOT_JUDGED,
}

data class ResultHeader(
    val verdict: Verdict,
    // "목표 페이스 유지 N% · 70% 이상"의 N
    val ratioPercent: Int?,
    val thresholdPercent: Int,
    val shortRun: ShortRunNotice?,
    // 목표 거리·목표 시간·후반 페이스 순서(2026-11-16).
    val checks: List<JudgeCheck> = emptyList(),
    // 목표 페이스 유지가 실패 이유인지.
    val ratioFailReason: Boolean = false,
    // 막대 아래 "목표 7'25\"~7'55\" /km".
    val paceRange: PaceRange? = null,
)

/** 기록 카드 수치. null이면 "-"(FR-009). 총 시간·멈춤·체중 출처는 보이지 않는다(2026-11-16). */
data class ResultSummary(
    val distanceMeters: Double,
    val movingMs: Long,
    val averagePaceSecPerKm: Double?,
    val cadenceSpm: Int?,
    val stepCount: Long?,
    val caloriesKcal: Int?,
)

/**
 * 다음에 고칠 점 하나. [text]는 화면에 보일 문구로, `FATIGUE`는 008 `ImprovementHint.text`, 나머지는 [ReportPhrases]의 [phraseKey] 문구다.
 * 008 자리 모델이 없어 피로 문구를 못 얻으면 `report.fix.none` 문구를 보인다.
 */
data class ImprovementLine(
    val kind: ImprovementKind,
    val phraseKey: String,
    val text: String,
)

/**
 * 다음 달리기 추천(FR-019~021). 문구는 [ReportPhrases]의 [phraseKey]. 응답 버튼은 없다(009 FR-021, 2026-11-09). [aiReason]은 018 US7
 * AI 이유로, AI 카드가 15초 안에 READY가 됐고 이유를 만들 때 본 추천(또는 결과 수준 안내)이 지금과 같을 때만 있다(018 FR-040, T120).
 * [levelGuidance]가 있으면 추천 문구 대신 결과 수준 안내 문구를 보인다(009 FR-044).
 */
data class RecommendationLine(
    val kind: RecommendationKind,
    val phraseKey: String,
    val levelGuidance: com.learnrun.core.domain.model.run.LevelGuidance? = null,
    val aiReason: String? = null,
)

/** 짧은 기록 질문에 답한 결과. 프로세스가 다시 만들어져도 묻지 않게 저장한다. */
enum class ShortRunAnswer {
    KEPT,
    DISCARD_KEPT,
}

/** 저장된 기록을 화면 상태로 바꾼다. 다시 판정하지 않고 저장된 값만 읽는다. */
object ResultUiStateFactory {
    fun create(
        record: RunRecord?,
        @Suppress("UNUSED_PARAMETER") detail: ReportDetail?,
        held: Boolean,
        answer: ShortRunAnswer?,
        fatigue: FatigueSectionModel?,
        aiFeedback: AiFeedbackSlot,
        xp: XpBadge?,
        rules: ReportRuleSet = ReportRuleSet.Default,
        finalize: FinalizeStatus = FinalizeStatus.DONE,
        assessment: AssessmentRecord? = null,
    ): ResultUiState {
        if (record == null) return ResultUiState.Missing
        val runId = record.id.toString()
        if (record.kind == RunKind.ASSESSMENT) {
            return ResultUiState.Assessment(runId, assessmentDetail(record, assessment, fatigue, aiFeedback, xp, rules))
        }
        val shortRun = shortRunNotice(record, held, answer, rules)
        // 페이스 흐름 그래프와 경로 색이 같은 판정 계산 하나를 나눠 쓴다.
        val chart = judgementChart(record, rules)
        val header = header(record, shortRun, rules, chart)
        return ResultUiState.Ready(
            runId = runId,
            header = header,
            route = route(record, chart),
            summary = summary(record),
            slots =
                mapOf(
                    ResultSlot.FATIGUE to fatigue,
                    ResultSlot.AI_FEEDBACK to aiFeedback,
                    ResultSlot.XP to xp?.takeIf { it.amount > 0 },
                ),
            improvement = improvement(record, fatigue),
            recommendation = recommendation(record, aiFeedback),
            perceivedExertion = record.report?.perceivedExertion,
            asksPerceivedExertion = record.report != null,
            finalize = finalize,
            card = CardContentBuilder.build(record, comparisonText = null),
            hero = hero(record),
            heartRateSparse = HeartRatePolicy.hasSparseSamples(record.tracking.heartRateSamples.orEmpty()),
            paceFlow = chart?.toFlowModel(),
            paceFlowLine = if (shortRun == null) paceFlowLine(header, chart, isExtend(record)) else null,
            startedAt = record.startedAt,
            zoneId = record.start.zoneId,
            vitals = vitals(record),
            notUploaded = notUploaded(record),
        )
    }

    /** 서버에 아직 반영되지 않은 기록인지. 업로드가 끝나 Room의 syncState가 SYNCED로 바뀌면 배지가 사라진다. */
    fun notUploaded(record: RunRecord): Boolean = record.syncState != SyncState.SYNCED

    /**
     * 실력 측정 기록 상세(009 US7). 다른 기록 상세와 같은 카드를 쓰되 판정·목표 범위·고칠 점·추천·오늘의 한 장은 없다.
     * 체감 강도는 측정 결과에 저장된 값을 읽기만 한다(무효는 없음).
     */
    private fun assessmentDetail(
        record: RunRecord,
        stored: AssessmentRecord?,
        fatigue: FatigueSectionModel?,
        aiFeedback: AiFeedbackSlot,
        xp: XpBadge?,
        rules: ReportRuleSet,
    ): ResultUiState.Ready {
        val summary = summary(record)
        val reportRules = ReportRules.from(rules)
        val line = PaceJudgementChartBuilder.averageLine(record.tracking, reportRules)
        val measurement = stored?.measurement
        return ResultUiState.Ready(
            runId = record.id.toString(),
            header =
                ResultHeader(
                    verdict = Verdict.NONE,
                    ratioPercent = null,
                    thresholdPercent = floorPercent(rules.passRatio),
                    shortRun = null,
                ),
            route = route(record, null),
            summary = summary,
            slots =
                mapOf(
                    ResultSlot.FATIGUE to fatigue,
                    ResultSlot.AI_FEEDBACK to aiFeedback,
                    ResultSlot.XP to xp?.takeIf { it.amount > 0 },
                ),
            improvement = improvement(record, fatigue),
            recommendation = null,
            perceivedExertion = measurement?.takeIf { it.valid }?.perceivedExertion,
            asksPerceivedExertion = false,
            hero = ResultHero(kind = RunKind.ASSESSMENT, stage = null),
            heartRateSparse = HeartRatePolicy.hasSparseSamples(record.tracking.heartRateSamples.orEmpty()),
            paceFlow =
                line?.let { points ->
                    PaceFlowChartModel(
                        points = points.map { ChartPoint(it.minute, it.paceSecPerKm) },
                        fastSecPerKm = null,
                        slowSecPerKm = null,
                        smoothingMinutes = reportRules.judgementWindow.smoothingWindows,
                    )
                },
            paceFlowLine = summary.averagePaceSecPerKm?.let { PaceFlowLine(PaceFlowLine.Kind.AVERAGE, paceSecPerKm = it) },
            startedAt = record.startedAt,
            zoneId = record.start.zoneId,
            vitals = vitals(record),
            assessment = stored?.let { assessmentResult(it, summary) },
            notUploaded = notUploaded(record),
        )
    }

    /** 측정 결과 카드. 측정 결과가 없으면 null이다. 이동 시간은 기록 카드와 같은 값, 거리는 003이 판정에 쓴 거리다. */
    fun assessmentResult(
        stored: AssessmentRecord,
        summary: ResultSummary,
    ): AssessmentResult? {
        val measurement = stored.measurement ?: return null
        val minMoving = AssessmentRules.MIN_MOVING_MS.toDouble()
        val minDistance = AssessmentRules.MIN_DISTANCE_METERS
        val checks =
            listOf(
                AssessmentCheck(AssessmentCheck.Kind.MOVING_TIME, summary.movingMs >= minMoving, summary.movingMs.toDouble(), minMoving),
                AssessmentCheck(
                    AssessmentCheck.Kind.DISTANCE,
                    measurement.distanceMeters >= minDistance,
                    measurement.distanceMeters,
                    minDistance,
                ),
            )
        val reservation = stored.reservation
        val first = measurement.type == MeasurementType.FIRST
        val outcome =
            when {
                !measurement.valid -> {
                    AssessmentOutcomeLine.Invalid(InvalidReason.parse(measurement.invalidReason))
                }

                reservation == null -> {
                    null
                }

                reservation.status == LadderReservationStatus.APPLIED -> {
                    val goal = reservation.selectedFirstGoal ?: reservation.recommendedFirstGoal
                    if (first) {
                        AssessmentOutcomeLine.FirstJourney(reservation.journeyKind, goal, reservation.recommendedPace)
                    } else {
                        AssessmentOutcomeLine.NewJourney(reservation.journeyKind, goal, reservation.recommendedPace)
                    }
                }

                !first && reservation.status == LadderReservationStatus.CANCELLED -> {
                    AssessmentOutcomeLine.KeptJourney
                }

                // 답하기 전(AWAITING_SELECTION)이나 이전 규칙의 예약은 정해진 것이 없어 상자를 두지 않는다.
                else -> {
                    null
                }
            }
        return AssessmentResult(measurement.valid, measurement.sustainedMs, checks, outcome)
    }

    // 상태가 다시 나올 때마다(체감 강도·AI 피드백 등) 경로를 다시 훑지 않게 같은 기록이면 앞의 결과를 쓴다.
    @Volatile
    private var lastChart: Pair<Any, PaceJudgementChart?>? = null

    /** 판정 값이 있는 기록의 판정 그래프. 페이스 흐름 그래프와 경로 색의 원본이다. */
    private fun judgementChart(
        record: RunRecord,
        rules: ReportRuleSet,
    ): PaceJudgementChart? {
        val report = record.report ?: return null
        if (report.inRangeTimeRatio == null) return null
        val key = listOf(record.id, record.start, record.tracking, report.elevationProfile, report.ruleVersion, rules)
        lastChart?.let { (lastKey, chart) -> if (lastKey == key) return chart }
        val chart =
            PaceJudgementChartBuilder
                .build(record.start, record.tracking, report.elevationProfile, ReportRules.from(rules), record.kind, report.ruleVersion)
        lastChart = key to chart
        return chart
    }

    private fun hero(record: RunRecord): ResultHero {
        val start = record.start
        val challenge = record.kind == RunKind.CHALLENGE
        val goal = (if (challenge) start.challengeGoal else null) ?: record.goalSnapshot.goal
        return ResultHero(
            kind = record.kind,
            stage = if (challenge) start.challengeStageNumber else start.selectedStageNumber ?: start.currentStageNumber,
            goalMinutes = goal?.durationMs?.let { (it / MS_PER_MINUTE).toInt() },
            goalMeters = if (goal?.durationMs == null) goal?.distanceMeters ?: start.targetDistanceMeters else null,
            targetPace = start.targetPace,
        )
    }

    /** 짧은 기록인지. 004 목표를 채웠거나 시작 실패면 짧아도 정상 판정 대상이다(FR-006). */
    fun isShortRun(
        record: RunRecord,
        rules: ReportRuleSet = ReportRuleSet.Default,
    ): Boolean =
        record.kind != RunKind.ASSESSMENT &&
            !record.inProgress &&
            record.tracking.completed != true &&
            record.tracking.trackingEndReason != TrackingEndReason.START_FAILED &&
            ShortRunPolicy.isShort(record.tracking, ShortRunRules(rules.minDistanceMeters.toDouble(), rules.minMovingMs))

    // hold가 있을 때만 묻는다(data-model 5절). hold 여부는 매번 Room에서 읽은 값이다. hold가 없는 짧은 기록은 묻지 않는다.
    private fun shortRunNotice(
        record: RunRecord,
        held: Boolean,
        answer: ShortRunAnswer?,
        rules: ReportRuleSet,
    ): ShortRunNotice? {
        val short = isShortRun(record, rules)
        return when {
            answer != null -> ShortRunNotice.KEPT_WITHOUT_JUDGEMENT
            held -> ShortRunNotice.ASK
            short && record.report?.passed == null -> ShortRunNotice.NOT_JUDGED
            else -> null
        }
    }

    private fun header(
        record: RunRecord,
        shortRun: ShortRunNotice?,
        rules: ReportRuleSet,
        chart: PaceJudgementChart?,
    ): ResultHeader {
        val report = record.report
        // 종료 처리가 아직 report를 쓰지 않았으면(진행 중·실패) "판정 중"·"계산 중"이다(contracts/result-values.md).
        // 상태 대신 Room의 report로 정해, 늦게라도 report가 쓰이면 바로 결과를 보인다.
        val pending = report == null || (record.kind == RunKind.CHALLENGE && record.judgement.status == JudgementStatus.PENDING)
        val verdict =
            when {
                shortRun != null -> Verdict.NONE

                pending -> Verdict.PENDING

                // 기록 도전은 004 판정, 그 외는 report passed(contracts/result-values.md).
                record.kind == RunKind.CHALLENGE -> challengeVerdict(record.judgement.status)

                else -> passedVerdict(report?.passed)
            }
        val ratioPercent = if (shortRun != null) null else report?.inRangeTimeRatio?.let(::floorPercent)
        val threshold = floorPercent(rules.passRatio)
        val goalRows = if (shortRun != null) emptyList() else goalRows(record, pending)
        val late =
            chart
                ?.takeIf { !pending && shortRun == null && it.smoothingMinutes > 1 }
                ?.let {
                    JudgeCheck(
                        JudgeCheckKind.LATE_PACE,
                        JudgeCheckValue.LatePace(it.collapseLimitSecPerKm, it.collapseStartMinute?.let(::floor)?.toInt()),
                    )
                }
        val rows = goalRows.map { it.first } + listOfNotNull(late)
        // 실패 이유: 완주 → 목표 페이스 유지 → 후반 페이스 → 목표 기준 순서로 처음 걸린 것 하나.
        var ratioFail = false
        var reason: JudgeCheck? = null
        if (verdict == Verdict.FAILED) {
            val completion = goalRows.firstOrNull { (_, role) -> role == Role.COMPLETION }?.first
            val criterion = goalRows.firstOrNull { (_, role) -> role == Role.CRITERION }?.first
            when {
                completion?.good == false -> reason = completion
                ratioPercent != null && ratioPercent < threshold -> ratioFail = true
                late?.good == false -> reason = late
                criterion?.good == false -> reason = criterion
            }
        }
        return ResultHeader(
            verdict = verdict,
            ratioPercent = ratioPercent,
            thresholdPercent = threshold,
            shortRun = shortRun,
            checks = rows.map { if (it === reason) it.copy(failReason = true) else it },
            ratioFailReason = ratioFail,
            paceRange = record.start.targetPace,
        )
    }

    private enum class Role { COMPLETION, CRITERION }

    /**
     * 목표 거리·목표 시간 줄. 줄이기는 거리가 고정값(완주), 시간이 기준(이내)이고 늘리기는 시간이 고정값, 거리가 기준(이상)이다.
     * 버티기·옛 축 기록처럼 기준이 없으면 고정값 줄만 둔다. 화면 순서는 늘 거리 → 시간이다.
     */
    private fun goalRows(
        record: RunRecord,
        pending: Boolean,
    ): List<Pair<JudgeCheck, Role>> {
        if (!record.kind.isStageRun) return emptyList()
        val goal: Goal? = record.goalSnapshot.goal
        val tracking = record.tracking
        val completed = tracking.completed == true
        val report = record.report
        return when {
            isReduce(record) -> {
                val target = goal?.distanceMeters ?: record.start.targetDistanceMeters
                val measured = report?.targetDistanceMeasurement
                val distance =
                    if (completed) {
                        JudgeCheckValue.Completed(
                            distanceMeters = target,
                        )
                    } else {
                        JudgeCheckValue.DistanceShort(tracking.distanceMeters, target)
                    }
                val time =
                    when {
                        measured != null -> JudgeCheckValue.TimeWithin(measured.movingMs, targetTimeMs(record))
                        pending -> JudgeCheckValue.Calculating
                        else -> JudgeCheckValue.Unmeasured(fixedMeters = target)
                    }
                listOf(
                    JudgeCheck(JudgeCheckKind.GOAL_DISTANCE, distance) to Role.COMPLETION,
                    JudgeCheck(JudgeCheckKind.GOAL_TIME, time) to Role.CRITERION,
                )
            }

            isExtend(record) -> {
                val fixed = goal?.durationMs
                val measured = report?.fixedTimeDistanceMeasurement
                val target = goal?.distanceMeters
                val distance =
                    when {
                        measured != null && target != null -> JudgeCheckValue.DistanceAtLeast(measured.distanceMeters, target)
                        pending -> JudgeCheckValue.Calculating
                        else -> JudgeCheckValue.Unmeasured(fixedDurationMs = fixed)
                    }
                val time =
                    if (completed) {
                        JudgeCheckValue.Completed(
                            durationMs = fixed,
                        )
                    } else {
                        JudgeCheckValue.DurationShort(tracking.movingMs, fixed)
                    }
                listOf(
                    JudgeCheck(JudgeCheckKind.GOAL_DISTANCE, distance) to Role.CRITERION,
                    JudgeCheck(JudgeCheckKind.GOAL_TIME, time) to Role.COMPLETION,
                )
            }

            goal?.durationMs != null -> {
                val time =
                    if (completed) {
                        JudgeCheckValue.Completed(
                            durationMs = goal.durationMs,
                        )
                    } else {
                        JudgeCheckValue.DurationShort(tracking.movingMs, goal.durationMs)
                    }
                listOf(JudgeCheck(JudgeCheckKind.GOAL_TIME, time) to Role.COMPLETION)
            }

            goal?.distanceMeters != null -> {
                val distance =
                    if (completed) {
                        JudgeCheckValue.Completed(
                            distanceMeters = goal.distanceMeters,
                        )
                    } else {
                        JudgeCheckValue.DistanceShort(tracking.distanceMeters, goal.distanceMeters)
                    }
                listOf(JudgeCheck(JudgeCheckKind.GOAL_DISTANCE, distance) to Role.COMPLETION)
            }

            else -> {
                emptyList()
            }
        }
    }

    /** 페이스 흐름 맨 위 한 줄. 후반 페이스 실패가 먼저고, 목표 기준만 걸린 실패는 페이스는 지켰다고 말한다. */
    private fun paceFlowLine(
        header: ResultHeader,
        chart: PaceJudgementChart?,
        extend: Boolean,
    ): PaceFlowLine? {
        if (chart == null) return null
        val late = header.checks.firstOrNull { it.kind == JudgeCheckKind.LATE_PACE }
        val reason = header.checks.firstOrNull { it.failReason }
        return when {
            late?.good == false -> {
                PaceFlowLine(PaceFlowLine.Kind.LATE_SLOWED)
            }

            reason != null && reason.kind != JudgeCheckKind.LATE_PACE && reason.value !is JudgeCheckValue.Completed &&
                (reason.value is JudgeCheckValue.TimeWithin || reason.value is JudgeCheckValue.DistanceAtLeast) -> {
                PaceFlowLine(if (extend) PaceFlowLine.Kind.DISTANCE_SHORT else PaceFlowLine.Kind.TIME_OVER)
            }

            else -> {
                PaceFlowLine(PaceFlowLine.Kind.KEPT, header.ratioPercent)
            }
        }
    }

    private fun isExtend(record: RunRecord): Boolean = record.start.journeyKind == JourneyKind.EXTEND

    // RECORD 축 목표 기록. 기록 도전은 도전 목표, 기록 유지는 그 러닝의 목표다(ReportJudgementEngine.recordTimeMet과 같다).
    private fun targetTimeMs(record: RunRecord): Long? = record.goalSnapshot.goal?.targetTimeMs

    private fun challengeVerdict(status: JudgementStatus): Verdict =
        when (status) {
            JudgementStatus.PASSED -> Verdict.PASSED
            JudgementStatus.FAILED -> Verdict.FAILED
            JudgementStatus.PENDING -> Verdict.PENDING
            JudgementStatus.NOT_APPLICABLE -> Verdict.NONE
        }

    private fun passedVerdict(passed: Boolean?): Verdict =
        when (passed) {
            true -> Verdict.PASSED
            false -> Verdict.FAILED
            null -> Verdict.NONE
        }

    private fun isReduce(record: RunRecord): Boolean =
        record.start.journeyKind == JourneyKind.REDUCE || (record.start.journeyKind == null && record.start.axis == Axis.RECORD)

    private fun summary(record: RunRecord): ResultSummary {
        val tracking = record.tracking
        val cadence =
            tracking.cadenceSamples
                .takeIf { it.isNotEmpty() && tracking.cadenceValid != false }
                ?.map { it.spm }
                ?.average()
                ?.roundToInt()
        return ResultSummary(
            distanceMeters = tracking.distanceMeters,
            movingMs = tracking.movingMs,
            averagePaceSecPerKm = tracking.averagePaceSecPerKm,
            cadenceSpm = cadence,
            // 동작 권한이 없어 케이던스가 없으면 걸음 수도 측정 안 됨이다(US1-7).
            stepCount = if (cadence == null) null else tracking.stepCount,
            caloriesKcal =
                record.report
                    ?.calories
                    ?.caloriesKcal
                    ?.roundToInt(),
        )
    }

    /**
     * 기록 경로를 판정 기준 페이스 색까지 얹어 만든다. 색은 [chart]의 판정 창(3분 이동 평균, 범위 안 시간 비율과 같은 경계)을
     * 경로 점 시각으로 찾아 칠하므로 지도·"목표 페이스를 지킨 시간"·페이스 흐름 그래프가 같은 내용을 말한다.
     * [chart]가 없거나(측정·목표 범위 없음·판정 전) 판정에서 뺀 출발 구간은 기본 경로 색이다. 페이스를 저장하지 않고 매번 다시 계산한다.
     */
    fun route(
        record: RunRecord,
        chart: PaceJudgementChart?,
    ): RouteMapData {
        val toneAt = chart?.takeIf { it.spans.isNotEmpty() }?.let { c -> { at: Long -> routeTone(c.toneAt(Instant.ofEpochMilli(at))) } }
        return route(record.tracking, toneAt)
    }

    private fun routeTone(tone: PaceTone?): RoutePaceTone =
        when (tone) {
            PaceTone.SLOW -> RoutePaceTone.SLOW
            PaceTone.IN_RANGE -> RoutePaceTone.IN_RANGE
            PaceTone.FAST -> RoutePaceTone.FAST
            null -> RoutePaceTone.NONE
        }

    /** 경로 점과 `SIGNAL_LOST` 구간으로 그릴 경로를 만든다. 열린 구간은 마지막 점까지로 본다. */
    fun route(
        tracking: Tracking,
        toneAt: ((atEpochMs: Long) -> RoutePaceTone)? = null,
    ): RouteMapData {
        val points = tracking.routePoints
        val lastAt = points.maxOfOrNull { it.at.toEpochMilli() } ?: 0L
        val signalLost =
            tracking.segments
                .filter { it.kind == TrackSegmentKind.SIGNAL_LOST }
                .map { it.startedAt.toEpochMilli()..(it.endedAt?.toEpochMilli() ?: lastAt) }
        return RouteMapData.from(points.map { RouteSample(it.latitude, it.longitude, it.at.toEpochMilli()) }, signalLost, toneAt = toneAt)
    }

    /**
     * 피로도 카드 그래프. 믿을 만한 심박이 없으면(워치 없이 달림) null이고 카드는 워치 안내만 보인다.
     * x는 일시정지를 뺀 이동 시간(분)이라 페이스 흐름 그래프와 같은 축이다. 30초씩 묶어 평균을 낸다.
     */
    private fun vitals(record: RunRecord): ResultVitals? {
        val tracking = record.tracking
        val heart = tracking.heartRateSamples.orEmpty().filter { it.trusted }
        if (heart.isEmpty()) return null
        val minute = movingMinute(record)
        val heartRate = vitalSeries(heart.map { minute(it.at) to it.bpm.toDouble() }) ?: return null
        val cadence =
            tracking.cadenceSamples
                .takeIf { it.isNotEmpty() && tracking.cadenceValid != false }
                ?.let { samples -> vitalSeries(samples.map { minute(it.at) to it.spm }) }
        return ResultVitals(heartRate, cadence)
    }

    private fun movingMinute(record: RunRecord): (Instant) -> Double {
        val start = record.startedAt.toEpochMilli()
        val pauses = record.tracking.pauses.map { it.startedAt.toEpochMilli() to it.endedAt?.toEpochMilli() }
        return { at ->
            val t = at.toEpochMilli()
            val paused = pauses.sumOf { (from, to) -> if (from >= t) 0L else minOf(to ?: t, t) - from }
            (t - start - paused).coerceAtLeast(0L) / MS_PER_MINUTE.toDouble()
        }
    }

    private fun vitalSeries(values: List<Pair<Double, Double>>): VitalSeries? {
        if (values.isEmpty()) return null
        val buckets =
            values
                .groupBy { (x, _) -> floor(x / VITAL_BUCKET_MINUTES).toInt() }
                .toSortedMap()
                .map { (bucket, items) -> (bucket + HALF) * VITAL_BUCKET_MINUTES to items.map { it.second }.average() }
        return VitalSeries(
            points = buckets,
            average = values.map { it.second }.average().roundToInt(),
            max = values.maxOf { it.second }.roundToInt(),
        )
    }

    private fun improvement(
        record: RunRecord,
        fatigue: FatigueSectionModel?,
    ): ImprovementLine {
        val saved = record.report?.improvement
        val kind = saved?.kind ?: ImprovementKind.NONE
        val phraseKey = saved?.phraseKey ?: ReportPhrases.FIX_NONE
        val fatigueText = if (kind == ImprovementKind.FATIGUE) fatigue?.improvementHint?.text else null
        return ImprovementLine(
            kind = kind,
            phraseKey = phraseKey,
            text = fatigueText ?: ReportPhrases.SCREEN[phraseKey] ?: ReportPhrases.text(ReportPhrases.FIX_NONE),
        )
    }

    private fun recommendation(
        record: RunRecord,
        aiFeedback: AiFeedbackSlot,
    ): RecommendationLine? {
        val saved = record.report?.recommendation ?: return null
        val phraseKey = ReportPhrases.recommendationKey(saved.kind) ?: return null
        val aiReason =
            aiFeedback.recommendationReason
                ?.takeIf { aiFeedback.state == AiFeedbackState.READY && RecommendationReasonMatcher.matches(it, saved) }
                ?.text
        return RecommendationLine(
            kind = saved.kind,
            phraseKey = phraseKey,
            levelGuidance = saved.levelGuidance,
            aiReason = aiReason,
        )
    }

    private fun floorPercent(ratio: Double): Int = floor(ratio * PERCENT + EPSILON).toInt()

    private const val PERCENT = 100

    private const val MS_PER_MINUTE = 60_000L

    private const val VITAL_BUCKET_MINUTES = 0.5

    private const val HALF = 0.5

    // 0.70 × 100 = 69.999…처럼 부동소수 오차로 한 칸 내려가지 않게 한다.
    private const val EPSILON = 1e-9
}
