package com.learnrun.feature.stage.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.stage.LowerStageSuggestionMarker
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import javax.inject.Inject

class MarkLowerStageSuggested
    @Inject
    constructor(
        private val marker: LowerStageSuggestionMarker,
    ) {
        suspend operator fun invoke(plan: TodayRunPlan): DomainResult<Unit> {
            if (plan.readiness != StageReadiness.READY || !plan.lowerStageSuggestion) return DomainResult.Success(Unit)
            val ladderId = plan.ladderId ?: return DomainResult.Success(Unit)
            val stage = plan.currentStageNumber ?: return DomainResult.Success(Unit)
            val week = plan.weekStart ?: return DomainResult.Success(Unit)
            return marker.markShown(ladderId, stage, week)
        }
    }
