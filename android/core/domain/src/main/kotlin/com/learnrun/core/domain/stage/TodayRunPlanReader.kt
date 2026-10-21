package com.learnrun.core.domain.stage

import com.learnrun.core.domain.stage.model.TodayRunPlan
import kotlinx.coroutines.flow.Flow

/** 화면은 저장소 구현에 의존하지 않고 오늘의 달리기를 관찰한다. */
interface TodayRunPlanReader {
    fun observe(): Flow<TodayRunPlan>
}
