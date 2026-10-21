package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/** 현재 계정의 주간 안내. 조회 날짜는 해당 주 월요일로 맞추며 없는 주는 만들지 않는다. */
interface WeeklyRunGuideRepository {
    /** 안내가 없거나 계정이 잠겨 있으면 null이다. */
    fun observe(weekStart: LocalDate): Flow<WeeklyRunGuide?>

    /** 주 안의 아무 날짜로 해당 주 안내를 관찰한다. 없는 주·잠긴 계정은 null이다. */
    fun observeWeeklyGuide(week: LocalDate): Flow<WeeklyRunGuide?>

    /** 양 끝 날짜가 속한 주를 포함하며, 주 시작일 오름차순이다. 잠긴 계정은 빈 목록이다. */
    fun observeRange(
        from: LocalDate,
        to: LocalDate,
    ): Flow<List<WeeklyRunGuide>>

    /** 첫 주간 설정을 보존하고 인정 run ID를 합친다. 다른 계정의 안내는 거절한다. */
    suspend fun merge(guide: WeeklyRunGuide): DomainResult<WeeklyRunGuide>

    /** 이미 있는 안내에 같은 소속 주의 인정 run만 추가한다. 빈 안내를 임의로 만들지 않는다. */
    suspend fun addRecognizedRuns(
        weekStart: LocalDate,
        runIds: Set<Id>,
    ): DomainResult<WeeklyRunGuide>
}
