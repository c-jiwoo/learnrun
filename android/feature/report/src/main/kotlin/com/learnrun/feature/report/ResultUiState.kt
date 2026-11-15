package com.learnrun.feature.report

import com.learnrun.core.designsystem.chart.PaceFlowChartModel
import com.learnrun.core.designsystem.route.RouteMapData
import com.learnrun.core.designsystem.route.RoutePaceTone
import com.learnrun.core.designsystem.route.RouteSample
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.TrackSegmentKind
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.report.ReportDetail
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.RunResultSummary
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

    /** 측정 기록. 003 결과 흐름(유효·무효, 체감 강도, 사다리 선택)으로 넘긴다(FR-008·FR-037). 무효 측정에는 체감 강도를 묻지 않는다. */
    data class Assessment(
        val runId: String,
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

    // "워치만" 기록의 013 수신이 끝나지 않아 report를 쓰지 않았다. "판정 중"·"계산 중"을 보인다.
    AWAITING_WATCH_DATA,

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

/** 구간 페이스 고르기 정도(report-rules.json `variationBands`). */
enum class SplitEvenness {
    EVEN,
    NORMAL,
    UNEVEN,
}

/** 구간 페이스 고르기 지표. [percent]는 변동계수 × 100 내림이다. 0~100 점수로 바꾸지 않는다(FR-002). */
data class SplitEvennessLine(
    val percent: Int,
    val evenness: SplitEvenness,
)

/** RECORD 축 목표 거리 실측 기록 자리(FR-034~036). */
sealed interface RecordLine {
    // [targetMs]는 그 러닝의 목표 기록. 있으면 실측 기록과 비교해 맞았는지 보인다(FR-035).
    data class Measured(
        val movingMs: Long,
        val targetMs: Long? = null,
    ) : RecordLine {
        val met: Boolean get() = targetMs == null || movingMs <= targetMs
    }

    data object Calculating : RecordLine

    data object NotReached : RecordLine
}

/** 늘리기 여정의 고정 시간 안 실측 거리(FR-042). */
sealed interface FixedTimeDistanceLine {
    data class Measured(
        val fixedDurationMs: Long,
        val distanceMeters: Double,
        val targetMeters: Double,
    ) : FixedTimeDistanceLine {
        val met: Boolean get() = distanceMeters + 1e-6 >= targetMeters
    }

    data object Calculating : FixedTimeDistanceLine

    data object NotReached : FixedTimeDistanceLine
}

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
    // "목표 페이스를 지킨 시간 N% · 기준 70%"의 N
    val ratioPercent: Int?,
    val thresholdPercent: Int,
    val splitEvenness: SplitEvennessLine?,
    val record: RecordLine?,
    // DURATION 축 목표 시간 달성(006 값 복사). 통과와 따로 보인다(FR-007).
    val durationGoalAchieved: Boolean?,
    val shortRun: ShortRunNotice?,
    // 비율은 기준 이상인데 깊이 가드(5분 평균이 느린 쪽 경계 + 30초 초과)로 실패했다(FR-003). "후반 페이스" 줄을 보인다.
    val paceCollapsed: Boolean = false,
    // DISTANCE 축 목표 거리 완료(006 completed). 통과는 목표 양 완료를 전제로 한다(FR-003, 2026-11-05).
    val distanceGoalAchieved: Boolean? = null,
    val fixedTimeDistance: FixedTimeDistanceLine? = null,
    val resultSummary: RunResultSummary? = null,
)

/** 요약 수치. null이면 "측정 안 됨"(FR-009). */
data class ResultSummary(
    val distanceMeters: Double,
    val movingMs: Long,
    val averagePaceSecPerKm: Double?,
    val cadenceSpm: Int?,
    val stepCount: Long?,
    val caloriesKcal: Int?,
    val elapsedMs: Long? = null,
    val restMs: Long? = null,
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
        detail: ReportDetail?,
        held: Boolean,
        answer: ShortRunAnswer?,
        fatigue: FatigueSectionModel?,
        aiFeedback: AiFeedbackSlot,
        xp: XpBadge?,
        rules: ReportRuleSet = ReportRuleSet.Default,
        finalize: FinalizeStatus = FinalizeStatus.DONE,
    ): ResultUiState {
        if (record == null) return ResultUiState.Missing
        val runId = record.id.toString()
        if (record.kind == RunKind.ASSESSMENT) return ResultUiState.Assessment(runId)
        val shortRun = shortRunNotice(record, held, answer, rules)
        // 페이스 흐름 그래프와 경로 색이 같은 판정 계산 하나를 나눠 쓴다.
        val chart = judgementChart(record, rules)
        return ResultUiState.Ready(
            runId = runId,
            header = header(record, detail, shortRun, rules),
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
        )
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

    // hold가 있을 때만 묻는다(data-model 5절). hold 여부는 매번 Room에서 읽은 값이다. "워치만" 짧은 기록은 hold가 없어 묻지 않는다.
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
        detail: ReportDetail?,
        shortRun: ShortRunNotice?,
        rules: ReportRuleSet,
    ): ResultHeader {
        val report = record.report
        // 종료 처리가 아직 report를 쓰지 않았으면(진행 중·"워치만" 수신 대기·실패) "판정 중"·"계산 중"이다(contracts/result-values.md).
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
        return ResultHeader(
            resultSummary = RunResultSummary.from(record),
            verdict = verdict,
            ratioPercent = if (shortRun != null) null else report?.inRangeTimeRatio?.let(::floorPercent),
            thresholdPercent = floorPercent(rules.passRatio),
            splitEvenness = if (shortRun != null) null else report?.splitPaceCv?.let { evenness(it, rules) },
            record = recordLine(record, pending),
            fixedTimeDistance = fixedTimeDistanceLine(record, pending),
            durationGoalAchieved =
                if (record.start.axis == Axis.DURATION && record.start.journeyKind != JourneyKind.REDUCE) {
                    detail?.durationGoalAchieved ?: record.tracking.durationGoalAchieved
                } else {
                    null
                },
            shortRun = shortRun,
            paceCollapsed = !pending && shortRun == null && paceCollapsed(record, rules),
            distanceGoalAchieved =
                if (record.start.axis == Axis.DISTANCE && shortRun == null && record.kind.isStageRun) {
                    record.tracking.completed
                } else {
                    null
                },
        )
    }

    /**
     * 깊이 가드 실패. report에 따로 저장하지 않고, 실패인데 목표 양을 채웠고 비율이 기준 이상이며 RECORD 축 실측 기록 조건도 채웠으면
     * 남는 실패 이유가 깊이 가드뿐이라 그렇게 본다(ReportJudgementEngine 판정 순서). 기록 유지·기록 도전 모두 같은 기준이다(report-1.2.0).
     */
    private fun paceCollapsed(
        record: RunRecord,
        rules: ReportRuleSet,
    ): Boolean {
        val report = record.report ?: return false
        val ratio = report.inRangeTimeRatio ?: return false
        if (report.passed != false || ratio < rules.passRatio) return false
        // 목표 양을 못 채운 실패는 목표 시간·거리 줄이 이유를 보인다.
        if (record.tracking.completed != true) return false
        if (record.start.journeyKind == JourneyKind.EXTEND) {
            val fixed = report.fixedTimeDistanceMeasurement ?: return false
            val target = record.goalSnapshot.goal?.distanceMeters ?: return false
            if (fixed.distanceMeters + 1e-6 < target) return false
        }
        val recordRun = record.kind.isStageRun && isReduce(record) && rules.recordChallengeRequiresTargetTime
        if (!recordRun) return true
        val measured = report.targetDistanceMeasurement ?: return false
        val target = targetTimeMs(record) ?: return true
        return measured.movingMs <= target
    }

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

    private fun recordLine(
        record: RunRecord,
        pending: Boolean,
    ): RecordLine? {
        if (!isReduce(record)) return null
        val measurement = record.report?.targetDistanceMeasurement
        return when {
            measurement != null -> RecordLine.Measured(measurement.movingMs, targetTimeMs(record))
            pending -> RecordLine.Calculating
            else -> RecordLine.NotReached
        }
    }

    private fun isReduce(record: RunRecord): Boolean =
        record.start.journeyKind == JourneyKind.REDUCE || (record.start.journeyKind == null && record.start.axis == Axis.RECORD)

    private fun fixedTimeDistanceLine(
        record: RunRecord,
        pending: Boolean,
    ): FixedTimeDistanceLine? {
        if (record.start.journeyKind != JourneyKind.EXTEND) return null
        if (pending) return FixedTimeDistanceLine.Calculating
        val measured = record.report?.fixedTimeDistanceMeasurement ?: return FixedTimeDistanceLine.NotReached
        val target = record.goalSnapshot.goal?.distanceMeters ?: return null
        return FixedTimeDistanceLine.Measured(measured.fixedDurationMs, measured.distanceMeters, target)
    }

    fun evenness(
        cv: Double,
        rules: ReportRuleSet = ReportRuleSet.Default,
    ): SplitEvennessLine {
        val band =
            when {
                cv < rules.variationBands.evenBelowCv -> SplitEvenness.EVEN
                cv >= rules.variationBands.unevenFromCv -> SplitEvenness.UNEVEN
                else -> SplitEvenness.NORMAL
            }
        return SplitEvennessLine(percent = floorPercent(cv), evenness = band)
    }

    private fun summary(record: RunRecord): ResultSummary {
        val tracking = record.tracking
        val cadence =
            tracking.cadenceSamples
                .takeIf { it.isNotEmpty() && tracking.cadenceValid != false }
                ?.map { it.spm }
                ?.average()
                ?.roundToInt()
        return ResultSummary(
            elapsedMs = tracking.elapsedMs,
            restMs = RunResultSummary.from(record).restMs,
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

    // 0.70 × 100 = 69.999…처럼 부동소수 오차로 한 칸 내려가지 않게 한다.
    private const val EPSILON = 1e-9
}
