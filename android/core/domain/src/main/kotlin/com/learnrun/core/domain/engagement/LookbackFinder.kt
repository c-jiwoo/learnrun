package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.model.Id
import java.time.Instant
import java.time.LocalDate

/** 돌아보기에 쓰는 run 값. 이동 시간은 001 `Tracking.movingMs`다. */
data class LookbackRun(
    val runId: Id,
    val distanceMeters: Double,
    val movingMs: Long,
    val startedAt: Instant,
)

/**
 * 한 달 전 같은 날짜의 돌아보기(FR-016, research R11). 같은 요일이 아니라 날짜 기준이고, 그 날짜가 없으면(3/31 → 2/31) 붙이지 않는다.
 * 같은 날 여러 번 달렸으면 거리와 시간을 더한다. 기록 상세로 가는 경로는 없다(FR-018).
 */
object LookbackFinder {
    fun find(
        date: LocalDate,
        runsOn: (LocalDate) -> List<LookbackRun>,
    ): LookbackItem? {
        val base = date.minusMonths(1)
        // minusMonths는 없는 날짜를 그 달 말일로 맞춘다. 일이 달라졌으면 같은 날짜가 없는 것이다.
        if (base.dayOfMonth != date.dayOfMonth) return null
        val runs = runsOn(base).sortedBy { it.startedAt }
        if (runs.isEmpty()) return null
        val distance = runs.sumOf { it.distanceMeters }
        val moving = runs.sumOf { it.movingMs }
        return LookbackItem(base, runs.map { it.runId }, distance, moving, ReminderPhrases.lookback(distance, moving))
    }
}
