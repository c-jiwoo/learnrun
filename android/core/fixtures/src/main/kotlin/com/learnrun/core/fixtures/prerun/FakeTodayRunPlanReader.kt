package com.learnrun.core.fixtures.prerun

import com.learnrun.core.domain.stage.TodayRunPlanReader
import com.learnrun.core.domain.stage.model.TodayRunPlan
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 005 테스트용 [TodayRunPlanReader]. [emit]으로 계획을 바꾼다. 초기값은 [PreRunPlans]로 만든다. */
class FakeTodayRunPlanReader(
    initial: TodayRunPlan,
) : TodayRunPlanReader {
    private val plan = MutableStateFlow(initial)

    val current: TodayRunPlan get() = plan.value

    fun emit(next: TodayRunPlan) {
        plan.value = next
    }

    override fun observe(): Flow<TodayRunPlan> = plan.asStateFlow()
}
