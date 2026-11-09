package com.learnrun.core.domain.report

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.report.judge.PaceJudgementChartBuilder
import com.learnrun.core.domain.stage.ResultLevelGuide

/**
 * 004가 최신 여정·승급 상태로 계산한 안내. 009는 스테이지 목표를 다시 비교하지 않는다.
 *
 * `Success(null)`은 안내할 것이 없다는 계산 결과다. 지금 계산할 수 없으면(DB 실패, 판정이 아직 PENDING, 스테이지 상태·사다리 없음)
 * `Failure`다. 호출자는 실패를 "안내 없음"으로 보지 않고 저장된 안내를 그대로 둔다.
 */
fun interface ResultLevelGuideSource {
    suspend fun evaluate(
        run: RunRecord,
        paceCriteriaMet: Boolean,
    ): DomainResult<ResultLevelGuide?>

    companion object {
        val None = ResultLevelGuideSource { _, _ -> DomainResult.Success(null) }
    }
}

/** 저장된 비율과 같은 판정 창의 깊이 가드만 확인한다. 확정 report를 다시 판정하거나 쓰지 않는다. */
fun RunRecord.paceCriteriaMet(rules: ReportRules): Boolean {
    val report = report ?: return false
    if ((report.inRangeTimeRatio ?: return false) < rules.passRatio) return false
    return PaceJudgementChartBuilder.build(start, tracking, report.elevationProfile, rules, kind, report.ruleVersion)?.collapsed == false
}

/** 004 근거 값을 단위 변환 없이 기기 보조값으로 옮긴다. */
fun RunRecord.levelBasisOf(guide: ResultLevelGuide): LevelBasis? {
    val basis = guide.basis ?: return null
    val basisKind =
        when {
            start.journeyKind == com.learnrun.core.domain.model.stage.JourneyKind.EXTEND -> LevelBasisKind.FIXED_TIME_DISTANCE

            start.journeyKind == com.learnrun.core.domain.model.stage.JourneyKind.REDUCE ||
                start.axis == com.learnrun.core.domain.model.Axis.RECORD -> LevelBasisKind.TARGET_DISTANCE_TIME

            start.axis == com.learnrun.core.domain.model.Axis.DURATION -> LevelBasisKind.CONTINUOUS_TIME

            else -> LevelBasisKind.CONTINUOUS_DISTANCE
        }
    return (basis.distanceMeters ?: basis.durationMs?.toDouble())?.let { LevelBasis(basisKind, it) }
}
