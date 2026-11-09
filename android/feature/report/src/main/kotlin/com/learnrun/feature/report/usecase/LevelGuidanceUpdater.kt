package com.learnrun.feature.report.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.LevelGuidance
import com.learnrun.core.domain.model.run.LevelGuidanceKind
import com.learnrun.core.domain.report.ReportDetailRepository
import com.learnrun.core.domain.report.ReportRuleSet
import com.learnrun.core.domain.report.ReportRules
import com.learnrun.core.domain.report.ReportUpdateWriter
import com.learnrun.core.domain.report.ResultLevelGuideSource
import com.learnrun.core.domain.report.levelBasisOf
import com.learnrun.core.domain.report.paceCriteriaMet
import com.learnrun.core.domain.stage.ResultLevelGuide
import com.learnrun.core.domain.stage.ResultLevelKind
import javax.inject.Inject

/**
 * 004 수준 안내를 추천에 반영하고 그 근거(`levelBasis`)를 기기 보조값에 맞춘다(T128, FR-044).
 * 종료 처리의 보충 단계와 결과 화면의 재계산(체감 강도 변경, 판정 확정 뒤 보충)이 같이 쓴다.
 */
fun interface LevelGuidanceUpdater {
    suspend fun update(runId: RunId): DomainResult<Unit>

    companion object {
        /** 수준 안내를 쓰지 않는 조립(테스트 등). */
        val None = LevelGuidanceUpdater { DomainResult.Success(Unit) }
    }
}

/**
 * [ReportUpdateWriter]의 한 트랜잭션 안에서 최신 run과 보조값을 읽어 바꾼다. 보조값 저장이나 report 저장 중 하나라도 실패하면 둘 다 쓰지 않는다.
 *
 * - 추천이 바뀔 때만 쓴다([RecommendationUpdates.recalculated]가 null이면 report도 보조값도 그대로 둔다).
 * - 억제(피로·체감 강도 등)를 거쳐 `levelGuidance`가 없으면 `levelBasis`도 비운다.
 * - 안내는 있는데 근거를 만들 수 없으면(`levelBasisOf`가 null) 저장된 근거를 덮어쓰지 않는다.
 * - 보조값 행이 없거나(다른 기기) 추천을 확정했으면(`recommendationClosedAt`) 바꾸지 않는다.
 * - 004 안내를 계산하지 못하면 저장된 안내를 그대로 쓴다. 일시 실패로 안내·근거가 지워지지 않는다.
 */
class ReportLevelGuidanceUpdater(
    private val reportUpdates: ReportUpdateWriter,
    private val details: ReportDetailRepository,
    private val rules: ReportRules,
    private val levelGuides: ResultLevelGuideSource,
) : LevelGuidanceUpdater {
    @Inject
    constructor(
        reportUpdates: ReportUpdateWriter,
        details: ReportDetailRepository,
        ruleSet: ReportRuleSet,
        levelGuides: ResultLevelGuideSource,
    ) : this(reportUpdates, details, ReportRules.from(ruleSet), levelGuides)

    override suspend fun update(runId: RunId): DomainResult<Unit> = write(runId, onlyMissingGuidance = false)

    /**
     * 판정이 늦게 확정돼 종료 처리가 안내를 채우지 못한 기록에만 쓴다. 저장된 안내가 없고 004가 안내를 줄 때만 [update]와 같이 바꾼다.
     * 안내와 상관없는 추천은 다시 계산하지 않는다.
     */
    suspend fun fillMissing(runId: RunId): DomainResult<Unit> = write(runId, onlyMissingGuidance = true)

    private suspend fun write(
        runId: RunId,
        onlyMissingGuidance: Boolean,
    ): DomainResult<Unit> {
        var detailFailure: DomainResult.Failure? = null
        val written =
            reportUpdates.update(runId) { record ->
                val detail = details.get(runId).getOrNull()
                if (detail == null || detail.recommendationClosedAt != null) return@update null
                if (onlyMissingGuidance && record.report?.recommendation?.levelGuidance != null) return@update null
                val stored = record.report?.recommendation?.levelGuidance
                val guide =
                    when (val evaluated = levelGuides.evaluate(record, record.paceCriteriaMet(rules))) {
                        is DomainResult.Success -> evaluated.value

                        // 지금 계산할 수 없다(DB 실패, 판정 PENDING 등). "안내 없음"으로 보지 않고 저장된 안내를 그대로 쓴다.
                        // 억제 조건(체감 강도·피로)은 그대로 반영되고, 근거는 만들 수 없으니 저장된 값을 둔다.
                        is DomainResult.Failure -> stored?.asGuide()
                    }
                if (onlyMissingGuidance && guide?.toLevelGuidance() == null) return@update null
                val updated = RecommendationUpdates.recalculated(record, rules, guide) ?: return@update null
                val basis =
                    if (updated.recommendation?.levelGuidance == null) {
                        null
                    } else {
                        guide?.let(record::levelBasisOf) ?: detail.levelBasis
                    }
                if (basis != detail.levelBasis) {
                    val saved = details.save(detail.copy(levelBasis = basis))
                    if (saved is DomainResult.Failure) {
                        detailFailure = saved
                        return@update null
                    }
                }
                updated
            }
        return detailFailure ?: written
    }
}

/** 저장된 안내를 004 안내 모양으로 되돌린다. 근거는 report에 없어 비워 둔다. */
private fun LevelGuidance.asGuide(): ResultLevelGuide =
    ResultLevelGuide(
        kind =
            when (kind) {
                LevelGuidanceKind.CAN_CLEAR_HIGHER -> ResultLevelKind.CAN_CLEAR_HIGHER
                LevelGuidanceKind.TRY_AGAIN -> ResultLevelKind.TRY_AGAIN
            },
        levelStageNumber = stageNumber,
        basis = null,
    )
