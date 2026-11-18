package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.flow.Flow
import java.time.Instant
import java.time.LocalDate

/** 현재 계정의 저장된 주간 안내를 읽는다. 안내가 없는 주의 기준을 만들지 않는다. */
interface WeeklyProgressReader {
    /** 스테이지·이번 주 안내가 없거나 로그아웃하면 null을 내보낸다. */
    fun observeThisWeek(): Flow<WeeklyProgress?>

    /** 안내의 인정 ID를 모두 보존한다. 상세가 아직 없으면 출발 시각은 null이다. */
    suspend fun completedRuns(week: LocalDate): List<RunRef>

    /** 해당 주에 고정된 N. 안내가 없거나 로그아웃하면 null이다. */
    suspend fun frequencyAt(week: LocalDate): Int?

    /** 스테이지가 있는 현재 계정의 첫 안내 주. 스테이지·안내가 없으면 null이다. */
    suspend fun firstCountingWeek(): LocalDate?
}

data class WeeklyProgress(
    val weekStart: LocalDate,
    val completedRuns: Int,
    val weeklyFrequency: Int,
)

data class RunRef(
    val runId: Id,
    val startedAt: Instant?,
)
