package com.learnrun.core.domain.report

import com.learnrun.core.domain.model.run.Report
import java.time.Instant
import com.learnrun.core.domain.port.ReportResult as PortReportResult

/**
 * [ReportResult]를 001 1.1.0 report 영역([Report])과 기기 보조값([ReportDetail])으로 나눈다(data-model 1절).
 * - report 영역: 비율·변동계수·통과·칼로리·실측 기록·추천·고칠 점·`gapSource`·`elevationProfile`·규칙 버전.
 *   deprecated `splitPaceVariationSecPerKm`는 항상 null이다(초/km 필드에 0~1 값을 넣지 않는다).
 * - [ReportDetail]: 비율이 null인 이유, 분자·분모, 빠름·느림 시간, DURATION 목표 달성 복사값, 확정 시각. 서버로 보내지 않는다.
 */
object ReportRecordMapper {
    /** [perceivedExertion]은 판정이 정하지 않는다. 이미 고른 값이 있으면 넘겨 지우지 않게 한다. */
    @Suppress("DEPRECATION")
    fun toReport(
        result: ReportResult,
        perceivedExertion: Int? = null,
    ): Report =
        Report(
            perceivedExertion = perceivedExertion,
            inRangeTimeRatio = result.inRangeTimeRatio,
            splitPaceVariationSecPerKm = null,
            splitPaceCv = result.splitPaceCv,
            passed = result.passed,
            calories = result.calories,
            targetDistanceMeasurement = result.targetDistanceMeasurement,
            fixedTimeDistanceMeasurement = result.fixedTimeDistanceMeasurement,
            recommendation = result.recommendation,
            ruleVersion = result.ruleVersion,
            improvement = result.improvement,
            gapSource = result.gapSource,
            elevationProfile = result.elevationProfile,
        )

    /** 001 `RunRepository.supplementReport`에 넘기는 값. */
    fun toPortResult(
        result: ReportResult,
        perceivedExertion: Int? = null,
    ): PortReportResult = PortReportResult(toReport(result, perceivedExertion))

    fun toDetail(
        result: ReportResult,
        recommendationClosedAt: Instant? = null,
    ): ReportDetail =
        ReportDetail(
            runId = result.runId,
            judgementSkippedReason = result.judgementSkippedReason,
            inRangeMs = result.inRangeMs,
            judgedMs = result.judgedMs,
            fastOutMs = result.fastOutMs,
            slowOutMs = result.slowOutMs,
            durationGoalAchieved = result.durationGoalAchieved,
            finalizedAt = result.finalizedAt,
            recommendationClosedAt = recommendationClosedAt,
        )
}
