package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.domain.stage.usecase.ResolveRunSelection
import com.learnrun.feature.prerun.PreRunEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

/**
 * 시작 화면 상태를 만든다(data-model §2). 지금은 골격으로 진입 경로별 화면 모드와 004 계획·선택·목표만 채운다.
 * readiness 분기(FR-004)·측정 계획은 US1(T020), 방식·GPS·날씨·시작 버튼 규칙은 US2~US4에서 붙인다.
 */
class ObservePreRunState(
    private val plans: TodayRunPlanReader,
    private val resolve: ResolveRunSelection = ResolveRunSelection(),
) {
    /**
     * [selection]은 사용자가 고른 값이다. null이면 004 기본 선택을 쓴다.
     * 고른 값이 새 계획에서 해석되지 않아 기본 선택으로 되돌리면 [onInvalidSelection]으로 그 값을 알린다.
     * 보관하는 쪽이 이 값을 비워야 나중 계획에서 다시 유효해져도 사용자 조작 없이 되살아나지 않는다.
     */
    operator fun invoke(
        entry: PreRunEntry,
        selection: Flow<RunSelection?>,
        onInvalidSelection: (RunSelection) -> Unit = {},
    ): Flow<PreRunState> =
        when (entry) {
            PreRunEntry.Stage -> {
                combine(plans.observe(), selection) { plan, chosen ->
                    val selected = if (plan.readiness == StageReadiness.READY) select(plan, chosen, onInvalidSelection) else null
                    PreRunState(
                        screenMode = PreRunScreenMode.STAGE,
                        todayPlan = plan,
                        selection = selected,
                        resolvedTarget = selected?.let { resolve(plan, it).getOrNull() },
                        weekOrdinal = plan.completedRuns?.plus(1),
                    )
                }
            }

            is PreRunEntry.Assessment -> {
                flowOf(PreRunState(screenMode = PreRunScreenMode.ASSESSMENT))
            }
        }

    // 기본 선택은 현재 단계다. 고른 선택이 바뀐 계획(새 사다리 등)에서 해석되지 않으면 기본 선택으로 되돌린다.
    private fun select(
        plan: TodayRunPlan,
        chosen: RunSelection?,
        onInvalidSelection: (RunSelection) -> Unit,
    ): RunSelection {
        if (chosen != null && resolves(plan, chosen)) return chosen
        chosen?.let(onInvalidSelection)
        val default = plan.defaultSelection?.copy(stage = StageSelection.Current) ?: RunSelection(RunSlotKind.MAINTENANCE)
        return if (resolves(plan, default)) default else RunSelection(RunSlotKind.MAINTENANCE)
    }

    private fun resolves(
        plan: TodayRunPlan,
        selection: RunSelection,
    ): Boolean = resolve(plan, selection) is DomainResult.Success
}
