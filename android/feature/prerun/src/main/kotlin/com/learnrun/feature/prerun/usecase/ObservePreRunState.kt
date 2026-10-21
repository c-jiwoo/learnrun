package com.learnrun.feature.prerun.usecase

import com.learnrun.core.domain.prerun.model.PreRunScreenMode
import com.learnrun.core.domain.prerun.model.PreRunState
import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.feature.prerun.PreRunEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

/**
 * 시작 화면 상태를 만든다(data-model §2). 지금은 골격으로 진입 경로별 화면 모드와 004 계획·선택만 채운다.
 * readiness 분기(FR-004)·목표 해석·측정 계획은 US1(T020), 방식·GPS·날씨·시작 버튼 규칙은 US2~US4에서 붙인다.
 */
class ObservePreRunState(
    private val plans: TodayRunPlanReader,
) {
    operator fun invoke(
        entry: PreRunEntry,
        selection: Flow<RunSelection?>,
    ): Flow<PreRunState> =
        when (entry) {
            PreRunEntry.Stage -> {
                combine(plans.observe(), selection) { plan, chosen ->
                    val ready = plan.readiness == StageReadiness.READY
                    PreRunState(
                        screenMode = PreRunScreenMode.STAGE,
                        todayPlan = plan,
                        selection = if (ready) chosen ?: plan.defaultSelection else null,
                        weekOrdinal = plan.completedRuns?.plus(1),
                    )
                }
            }

            is PreRunEntry.Assessment -> {
                flowOf(PreRunState(screenMode = PreRunScreenMode.ASSESSMENT))
            }
        }
}
