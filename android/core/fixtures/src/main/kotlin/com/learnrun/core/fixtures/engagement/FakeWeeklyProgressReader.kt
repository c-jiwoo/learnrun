package com.learnrun.core.fixtures.engagement

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.NextRunKindReader
import com.learnrun.core.domain.stage.RunKindOfDay
import com.learnrun.core.domain.stage.RunRef
import com.learnrun.core.domain.stage.WeeklyProgress
import com.learnrun.core.domain.stage.WeeklyProgressReader
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Instant
import java.time.LocalDate

/**
 * 012 테스트용 004 [WeeklyProgressReader]. 주별 인정 run·빈도 이력·첫 주를 고정값으로 넣는다.
 * 이번 주 진행은 [thisWeek]로 직접 바꾼다. 012는 이 값을 다시 계산하지 않는다(012 FR-006).
 */
class FakeWeeklyProgressReader(
    firstWeek: LocalDate? = null,
) : WeeklyProgressReader {
    val thisWeek = MutableStateFlow<WeeklyProgress?>(null)
    private val runs = mutableMapOf<LocalDate, MutableList<RunRef>>()
    private val frequencies = mutableMapOf<LocalDate, Int>()
    var firstWeek: LocalDate? = firstWeek

    /** [week]에 인정 run을 더한다. [startedAt]이 null이면 상세가 아직 없는 run이다. */
    fun addRun(
        week: LocalDate,
        runId: Id,
        startedAt: Instant? = null,
    ) {
        runs.getOrPut(week) { mutableListOf() }.add(RunRef(runId, startedAt))
        val current = thisWeek.value
        if (current != null && current.weekStart == week) thisWeek.value = current.copy(completedRuns = runs.getValue(week).size)
    }

    fun setFrequency(
        week: LocalDate,
        frequency: Int,
    ) {
        frequencies[week] = frequency
    }

    /** 이번 주를 [week]로 두고 지금까지 넣은 run 수와 빈도로 진행을 만든다. 빈도가 없으면 null이다. */
    fun openWeek(week: LocalDate) {
        thisWeek.value = frequencies[week]?.let { WeeklyProgress(week, runs[week]?.size ?: 0, it) }
    }

    override fun observeThisWeek(): Flow<WeeklyProgress?> = thisWeek

    override suspend fun completedRuns(week: LocalDate): List<RunRef> = runs[week].orEmpty().toList()

    override suspend fun frequencyAt(week: LocalDate): Int? = frequencies[week]

    override suspend fun firstCountingWeek(): LocalDate? = firstWeek
}

/** 012 테스트용 004 [NextRunKindReader]. 날짜별 기본 종류를 넣고, 없으면 [default]를 돌려준다. */
class FakeNextRunKindReader(
    var default: RunKindOfDay? = RunKindOfDay.MAINTENANCE,
) : NextRunKindReader {
    private val byDate = mutableMapOf<LocalDate, RunKindOfDay?>()

    fun set(
        date: LocalDate,
        kind: RunKindOfDay?,
    ) {
        byDate[date] = kind
    }

    override suspend fun nextDefaultKind(today: LocalDate): RunKindOfDay? = if (today in byDate) byDate[today] else default
}
