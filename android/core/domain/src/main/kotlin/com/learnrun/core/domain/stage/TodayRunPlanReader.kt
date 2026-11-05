package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.stage.model.TodayRunPlan
import kotlinx.coroutines.flow.Flow

/** 화면은 저장소 구현에 의존하지 않고 오늘의 달리기를 관찰한다. */
interface TodayRunPlanReader {
    fun observe(): Flow<TodayRunPlan>
}

/** 계획 생성 실패를 화면까지 전달한다. 메시지 문자열을 파싱해 충돌 여부를 판단하지 않는다. */
class TodayRunPlanReadException(
    val error: DomainError,
) : IllegalStateException("Stage preparation failed: $error")
