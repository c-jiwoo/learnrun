package com.learnrun.core.domain.report

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.CalorieEstimate
import com.learnrun.core.domain.model.run.ElevationProfile
import com.learnrun.core.domain.model.run.FixedTimeDistanceMeasurement
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.Recommendation
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import java.time.Instant

// 009 결과 타입(data-model 1·2절, contracts/result-values.md).
// GapSource·Improvement·ImprovementKind·ElevationProfile·ElevationPoint는 001 계약 1.1.0이 model.run에 이미 정의해 그대로 쓴다.

/** 범위 안 시간 비율이 null인 이유. */
enum class JudgementSkippedReason {
    // 측정처럼 목표 페이스가 없다.
    NO_TARGET_PACE,

    // 500m·3분 미만이고 004 목표를 채우지 않았다(FR-006).
    TOO_SHORT,

    // 판정 창 시간 합이 0이다.
    NO_VALID_TIME,
}

/**
 * 009 기기 보조값(Room `run_report_details`). 서버로 보내지 않는다.
 * 화면이 쓰는 확정 값은 001 report 영역에 있어서 다른 기기에서는 이 행이 없어도 결과 화면을 그린다.
 */
data class ReportDetail(
    val runId: RunId,
    val judgementSkippedReason: JudgementSkippedReason?,
    // 비율의 분자·분모. 손계산 검증용.
    val inRangeMs: Long?,
    val judgedMs: Long?,
    // 범위보다 빠른·느린 시간. 고칠 점 선택에 쓴다.
    val fastOutMs: Long?,
    val slowOutMs: Long?,
    // DURATION 축에서 006 값을 복사한다. 통과와 섞지 않는다(FR-007).
    val durationGoalAchieved: Boolean?,
    // 비율·통과·실측 기록을 쓴 시각.
    val finalizedAt: Instant,
    // 결과 화면을 떠나 추천을 확정한 시각. 그 뒤로는 추천을 다시 계산하지 않는다.
    val recommendationClosedAt: Instant?,
    val levelBasis: LevelBasis? = null,
)

/** 004가 수준 안내에 쓴 실측 근거. 값의 단위는 시간 ms 또는 거리 m다. */
enum class LevelBasisKind { CONTINUOUS_TIME, CONTINUOUS_DISTANCE, FIXED_TIME_DISTANCE, TARGET_DISTANCE_TIME }

data class LevelBasis(
    val kind: LevelBasisKind,
    val value: Double,
)

/**
 * `ReportJudgementEngine.evaluate` 결과. `ReportRecordMapper`가 001 report 영역(port `ReportResult`)과 [ReportDetail]로 나눈다.
 * 004는 [passed]·[targetDistanceMeasurement]·[durationGoalAchieved]·[judgementSkippedReason]·[ruleVersion]을 읽는다.
 */
data class ReportResult(
    val runId: RunId,
    // 0~1 원값. 화면은 백분율을 내림해서 보인다.
    val inRangeTimeRatio: Double?,
    // 1km GAP 구간 변동계수 0~1. 완주 구간 2개 미만이면 null. 통과에 쓰지 않는다.
    val splitPaceCv: Double?,
    val passed: Boolean?,
    val calories: CalorieEstimate?,
    val targetDistanceMeasurement: TargetDistanceMeasurement?,
    // 항상 하나. 해당 없으면 NONE + report.fix.none.
    val improvement: Improvement,
    val gapSource: GapSource,
    val elevationProfile: ElevationProfile?,
    val recommendation: Recommendation?,
    val ruleVersion: String,
    val judgementSkippedReason: JudgementSkippedReason?,
    val inRangeMs: Long?,
    val judgedMs: Long?,
    val fastOutMs: Long?,
    val slowOutMs: Long?,
    val durationGoalAchieved: Boolean?,
    val finalizedAt: Instant,
    val fixedTimeDistanceMeasurement: FixedTimeDistanceMeasurement? = null,
)

/**
 * 종료 처리에서 확정한 GAP(contracts/gap-elevation.md). [gapSplits]는 tracking 영역에 한 번만 쓴다.
 * [pointGapDistances]는 경로 점 i와 i+1 사이 GAP 등가 거리(m)로 길이가 `routePoints.size - 1`이다.
 * 고도가 없어 만들 수 없는 점 사이는 null이고, 전부 만들 수 없으면 목록 자체가 null이다.
 */
data class FinalGap(
    val gapSplits: List<Split>,
    val gapSource: GapSource,
    val pointGapDistances: List<Double?>?,
)
