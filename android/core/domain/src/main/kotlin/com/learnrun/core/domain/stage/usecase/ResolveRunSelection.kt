package com.learnrun.core.domain.stage.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.stage.SelectionPolicy
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan

/** 005·013에서 오늘의 계획과 선택 의도를 해석하는 순수 use case. */
class ResolveRunSelection(
    private val policy: SelectionPolicy = SelectionPolicy(),
) {
    operator fun invoke(
        plan: TodayRunPlan,
        selection: RunSelection,
    ): DomainResult<ResolvedRunTarget> = policy.resolve(plan, selection)
}
