package com.learnrun.core.domain.report.judge

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.RoutePoint
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.port.CalorieEstimator
import com.learnrun.core.domain.port.JudgementEngine
import com.learnrun.core.domain.port.TrackingResult
import com.learnrun.core.domain.report.FinalGap
import com.learnrun.core.domain.report.JudgementSkippedReason
import com.learnrun.core.domain.report.MinutePaceSeries
import com.learnrun.core.domain.report.ReportRecordMapper
import com.learnrun.core.domain.report.ReportResult
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.calorie.MetCalorieEstimator
import com.learnrun.core.domain.report.coaching.ImprovementHintProvider
import com.learnrun.core.domain.report.coaching.ImprovementInput
import com.learnrun.core.domain.report.coaching.ImprovementSelector
import com.learnrun.core.domain.report.coaching.RecommendationInput
import com.learnrun.core.domain.report.coaching.RecommendationPolicy
import com.learnrun.core.domain.report.gap.FinalGapResolver
import com.learnrun.core.domain.tracking.TrackingRuleConfig
import java.time.Instant
import com.learnrun.core.domain.port.ReportResult as PortReportResult

/**
 * 001 [JudgementEngine] 구현(research 1절, contracts/result-values.md). 종료 처리에서 한 번 부르는 순수 계산이고 같은 입력이면 같은 결과다.
 *
 * 판정 순서(앞에서 걸리면 비율·통과를 비우고 [JudgementSkippedReason]을 남긴다):
 * 1. 측정이거나 목표 페이스가 없음 → `NO_TARGET_PACE`(FR-005)
 * 2. 거리 < `minDistanceMeters` 또는 이동 < `minMovingMs`이고 004 목표(`tracking.completed`)를 채우지 않음 → `TOO_SHORT`(FR-006)
 * 3. 판정 창 시간 0 → `NO_VALID_TIME`. 판정 창은 목표를 채운 시각(`goalCompletedAt`)까지의 경로로 만든다(006 FR-025).
 * 4. 통과 = 목표 양을 채웠고(`tracking.completed`, 006 FR-039) 비율 ≥ `passRatio`이며 깊이 가드에 걸리지 않음([InRangeRatio.collapsed], FR-003).
 *    비율 계산은 [InRangeRatioCalculator]가 출발 구간을 빼고 이동 평균 페이스의 느린 쪽 경계로 한다(FR-001). 줄이기 여정(이전 RECORD 축 포함)이면 기록 유지·기록 도전 모두
 *    실측 기록이 있고 그 이동 시간이 목표 기록 이하여야 한다(FR-035). 기록 유지와 기록 도전은 같은 기준이다(2026-11-05, report-1.2.0).
 *
 * 목표 거리 실측 기록(FR-034)은 RECORD 축이면 측정·짧은 기록을 가리지 않고 계산한다.
 * 006이 저장한 `tracking.distanceMeters`가 목표 거리에 못 미치면 경로 재생([TargetDistanceMeasurer])이 목표에 닿았다고 봐도 만들지 않는다.
 * 저장 거리는 화면·004 완료 판정(`tracking.completed`)이 쓰는 값이라, 이것보다 실측 기록이 앞서면 "목표 거리 미완주인데 실측 기록으로 통과"가 생긴다.
 *
 * 고칠 점은 [ImprovementSelector]로 고르고(008 힌트는 [ImprovementHintProvider]), 다음 달리기 첫 추천은 [RecommendationPolicy]로 넣는다.
 * 종료 처리 때는 체감 강도를 아직 고르지 않았으므로 저장된 피로 신호·체크인 피로·비율로만 계산하고, 결과 화면이 체감 강도를 고를 때 다시 계산한다.
 */
class ReportJudgementEngine(
    private val clock: Clock,
    private val rules: ReportRules = ReportRules(),
    private val improvementSelector: ImprovementSelector = ImprovementSelector.Default,
    private val improvementHintProvider: ImprovementHintProvider = ImprovementHintProvider.None,
    private val calorieEstimator: CalorieEstimator = MetCalorieEstimator(clock, rules.metCalorieRules()),
    private val targetDistanceMeasurer: TargetDistanceMeasurer = TargetDistanceMeasurer(),
    private val trackingConfig: TrackingRuleConfig = TrackingRuleConfig.DEFAULT,
    private val fixedTimeDistanceMeasurer: FixedTimeDistanceMeasurer = FixedTimeDistanceMeasurer(trackingConfig),
) : JudgementEngine {
    /**
     * 001 port 진입점. DEM 고도와 종료 처리의 [FinalGap]을 받을 자리가 없어 기기 고도(`DEVICE`)·원 페이스(`NONE`) 경로로만 계산하고,
     * 피로 요약은 `tracking.fatigueEvaluation`을 쓴다. 체크인을 받을 자리도 없어 추천은 체크인 피로 없이 계산한다. 종료 처리(`FinalizeRunResultUseCase`)는 아래 [evaluate]를 부른다.
     * [ruleVersion]이 이 엔진의 규칙 버전과 다르면 계산하지 않는다.
     */
    override fun evaluate(
        start: RunStartSnapshot,
        tracking: TrackingResult,
        ruleVersion: String,
    ): PortReportResult {
        require(ruleVersion == rules.version) { "규칙 버전이 다르다: $ruleVersion != ${rules.version}" }
        val result = evaluate(start, tracking, tracking.tracking.fatigueEvaluation, elevation = null)
        return ReportRecordMapper.toPortResult(result)
    }

    /** 종료 처리용. [run]의 종류·시작 시각을 그대로 쓴다. */
    fun evaluate(
        run: RunRecord,
        fatigue: FatigueEvaluation?,
        elevation: ElevationProfile?,
        finalGap: FinalGap? = null,
        rules: ReportRules = this.rules,
    ): ReportResult =
        evaluate(
            run.start,
            TrackingResult(run.tracking),
            fatigue,
            elevation,
            rules,
            run.kind,
            run.startedAt,
            finalGap,
            checkInFatigue = run.checkIn?.fatigue,
            goal = run.goalSnapshot.goal,
        )

    /**
     * contracts/result-values.md `evaluate(start, tracking, fatigue, elevation, rules)`.
     * 001 [RunStartSnapshot]에는 달리기 종류가 없어서 [kind]를 주지 않으면 시작 조건으로 정한다([kindOf]).
     * [startedAt]을 주지 않으면 `endedAt - elapsedMs`다. [finalGap]을 주지 않으면 [FinalGapResolver]로 다시 만든다.
     * [checkInFatigue]는 출발 전 체크인 피로(1~5)로 추천 억제에만 쓴다.
     */
    fun evaluate(
        start: RunStartSnapshot,
        tracking: TrackingResult,
        fatigue: FatigueEvaluation?,
        elevation: ElevationProfile?,
        rules: ReportRules = this.rules,
        kind: RunKind = kindOf(start, tracking.tracking),
        startedAt: Instant = startedAtOf(tracking.tracking),
        finalGap: FinalGap? = null,
        checkInFatigue: Int? = null,
        // 이 러닝의 목표(001 goalSnapshot). 새 종료 처리는 기록 유지·도전 모두 이 값을 넘긴다.
        goal: Goal? = null,
    ): ReportResult {
        val t = tracking.tracking
        val now = clock.now()
        val gap = finalGap ?: FinalGapResolver.resolve(t, elevation, trackingConfig)
        // 자동 종료를 끄고 목표 뒤에 더 달린 기록은 코칭 값을 목표 시점까지로 자른다(FR-003, 2026-11-17). 아니면 null이라 그대로다.
        val cut = GoalCut.of(t)
        val coached = cut?.tracking(t) ?: t
        val variation =
            SplitPaceVariation(rules.splitPaceVariationRules()).evaluate(cut?.splits(gap.gapSplits) ?: gap.gapSplits, coached.splits)
        val measurement = measureTargetDistance(kind, start, t, startedAt, now, rules)
        val fixedMeasurement =
            if (kind != RunKind.ASSESSMENT && start.journeyKind == JourneyKind.EXTEND) {
                goal?.durationMs?.let { duration ->
                    // 006이 고정 시간을 채웠다고 본 기록만 마지막 GPS 점 뒤 종료 시각까지 이동 시간을 센다(S15P31E104-547).
                    // 못 채운 기록에 값이 생기면 001 검증(고정 시간 ≤ 이동 시간)에 걸린다.
                    val endedAt = t.endedAt?.takeIf { t.movingMs >= duration }
                    fixedTimeDistanceMeasurer
                        .measure(startedAt, t.routePoints, t.pauses, t.segments, duration, endedAt)
                        // 구간을 나눠 보간하며 더한 값이라 부동소수 오차로 총 거리를 넘을 수 있다. 001 RunRecord 검증이 총 거리 이하를 요구한다.
                        ?.let { it.copy(distanceMeters = minOf(it.distanceMeters, t.distanceMeters)) }
                        ?.toMeasurement(start.runId, now, rules.version)
                }
            } else {
                null
            }

        val skipped: JudgementSkippedReason?
        var inRange: InRangeRatio? = null
        when {
            kind == RunKind.ASSESSMENT -> {
                skipped = JudgementSkippedReason.NO_TARGET_PACE
            }

            isTooShort(t, rules) -> {
                skipped = JudgementSkippedReason.TOO_SHORT
            }

            start.targetPace == null -> {
                skipped = JudgementSkippedReason.NO_TARGET_PACE
            }

            else -> {
                val (route, gapDistances) = judgedRoute(t, gap.pointGapDistances)
                val windows = MinutePaceSeries.build(route, t.pauses, t.segments, gapDistances)
                val ratio = InRangeRatioCalculator.calculate(windows, start.targetPace, rules.judgementWindow)
                inRange = ratio
                skipped = if (ratio.ratio == null) JudgementSkippedReason.NO_VALID_TIME else null
            }
        }
        val ratio = inRange?.ratio
        val passed =
            when {
                ratio == null -> {
                    null
                }

                else -> {
                    t.completed == true &&
                        ratio >= rules.passRatio &&
                        inRange?.collapsed != true &&
                        recordTimeMet(kind, start, goal, measurement, rules) &&
                        (
                            start.journeyKind != JourneyKind.EXTEND ||
                                (
                                    fixedMeasurement != null && goal?.distanceMeters != null &&
                                        fixedMeasurement.distanceMeters + DISTANCE_TOLERANCE_METERS >= goal.distanceMeters
                                )
                        )
                }
            }

        return ReportResult(
            runId = start.runId,
            inRangeTimeRatio = ratio,
            splitPaceCv = variation?.cv,
            passed = passed,
            calories = calorieEstimator.estimate(start.startWeight, t.movingMs, averagePace(t), rules.metVersion),
            targetDistanceMeasurement = measurement,
            fixedTimeDistanceMeasurement = fixedMeasurement,
            improvement =
                improvementSelector.select(
                    ImprovementInput(
                        kind,
                        coached.fatigueSignals,
                        fatigue,
                        variation,
                        inRange,
                        rules,
                        improvementHintProvider.hintFor(coached, fatigue, startedAt),
                    ),
                ),
            gapSource = gap.gapSource,
            elevationProfile = elevation,
            recommendation =
                RecommendationPolicy.recommend(
                    RecommendationInput(
                        kind = kind,
                        inRangeTimeRatio = ratio,
                        hasFatigueOrOverload = RecommendationPolicy.hasFatigueOrOverload(coached.fatigueSignals),
                        perceivedExertion = null,
                        checkInFatigue = checkInFatigue,
                    ),
                    rules,
                ),
            ruleVersion = rules.version,
            judgementSkippedReason = skipped,
            inRangeMs = inRange?.inRangeMs,
            judgedMs = inRange?.judgedMs,
            fastOutMs = inRange?.fastOutMs,
            slowOutMs = inRange?.slowOutMs,
            durationGoalAchieved = t.durationGoalAchieved,
            finalizedAt = now,
        )
    }

    private fun measureTargetDistance(
        kind: RunKind,
        start: RunStartSnapshot,
        tracking: Tracking,
        startedAt: Instant,
        now: Instant,
        rules: ReportRules,
    ): TargetDistanceMeasurement? {
        // FR-034: 거리 고정 축만 계산한다. 줄이기 여정, 거리 고정 측정, 1.6.0 전 기록 줄이기(RECORD)다.
        // 같은 DISTANCE 축이라도 버티기 여정이나 1.6.0 전 거리 축 기록에는 만들지 않는다.
        val distanceFixed =
            when {
                kind == RunKind.ASSESSMENT -> start.axis == Axis.DISTANCE || start.axis == Axis.RECORD
                start.journeyKind != null -> start.journeyKind == JourneyKind.REDUCE
                else -> start.axis == Axis.RECORD
            }
        if (!distanceFixed) return null
        val target = start.targetDistanceMeters ?: return null
        // 006이 저장한 거리를 기준으로 목표를 채웠는지 본다(클래스 주석).
        if (tracking.distanceMeters + DISTANCE_TOLERANCE_METERS < target) return null
        return targetDistanceMeasurer
            .measure(startedAt, tracking.routePoints, tracking.pauses, tracking.segments, target)
            ?.toMeasurement(start.runId, now, rules.version)
    }

    // 줄이기 기록 유지·도전 모두 해당 러닝의 goalSnapshot 목표 기록을 쓴다(FR-035).
    private fun recordTimeMet(
        kind: RunKind,
        start: RunStartSnapshot,
        goal: Goal?,
        measurement: TargetDistanceMeasurement?,
        rules: ReportRules,
    ): Boolean {
        val stageRun = kind == RunKind.CHALLENGE || kind == RunKind.MAINTENANCE
        val reduce = start.journeyKind == JourneyKind.REDUCE || (start.journeyKind == null && start.axis == Axis.RECORD)
        if (!stageRun || !reduce || !rules.recordChallengeRequiresTargetTime) return true
        if (measurement == null) return false
        // 서버 ReportConsistencyValidator와 같이 목표 기록이 없으면 실측 기록만 있으면 된다.
        val targetTime =
            (if (goal != null) goal.targetTimeMs else start.challengeGoal?.takeIf { start.journeyKind == null }?.targetTimeMs)
                ?: return true
        return measurement.movingMs <= targetTime
    }

    private fun isTooShort(
        tracking: Tracking,
        rules: ReportRules,
    ): Boolean {
        if (tracking.completed == true) return false
        return tracking.distanceMeters < rules.minDistanceMeters || tracking.movingMs < rules.minMovingMs
    }

    private fun averagePace(tracking: Tracking): Double? =
        tracking.averagePaceSecPerKm
            ?: if (tracking.distanceMeters > 0 && tracking.movingMs > 0) tracking.movingMs / tracking.distanceMeters else null

    companion object {
        // 거리 합의 부동소수 오차만 받아 준다.
        private const val DISTANCE_TOLERANCE_METERS = 1e-6

        /**
         * 시작 조건으로 정한 달리기 종류. 004는 측정에 사다리를 두지 않고, 기록 도전에만 `challengeGoal`을 넣는다.
         */
        fun kindOf(
            start: RunStartSnapshot,
            tracking: Tracking,
        ): RunKind =
            when {
                start.ladderId == null -> RunKind.ASSESSMENT
                start.challengeGoal != null -> RunKind.CHALLENGE
                else -> RunKind.MAINTENANCE
            }

        private fun startedAtOf(tracking: Tracking): Instant {
            val endedAt = tracking.endedAt ?: return tracking.routePoints.minOfOrNull { it.at } ?: Instant.EPOCH
            return endedAt.minusMillis(tracking.elapsedMs)
        }
    }
}

/**
 * 목표를 채운 뒤 계속 달렸으면 `goalCompletedAt`까지의 경로만 판정한다(006 FR-025, spec FR-003).
 * 1초 간격 점이라 그 시각 이전 마지막 점에서 자른다. [gapDistances]는 점 사이 값이라 남은 점 수 - 1만큼 앞에서 자른다.
 */
internal fun judgedRoute(
    tracking: Tracking,
    gapDistances: List<Double?>?,
): Pair<List<RoutePoint>, List<Double?>?> {
    val until = tracking.goalCompletedAt ?: return tracking.routePoints to gapDistances
    val route = tracking.routePoints.takeWhile { !it.at.isAfter(until) }
    return route to gapDistances?.take((route.size - 1).coerceAtLeast(0))
}
