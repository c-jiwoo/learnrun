package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.model.Id
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 주 결과 상태(012 data-model 2절, research R4).
 * OPEN 주도 완료 수가 빈도에 닿으면 바로 성공이 된다(FR-007). 주가 끝나면 EVALUATED, closesAt이 지나면 FINAL이다.
 */
enum class StreakWeekState {
    OPEN,
    EVALUATED,
    FINAL,
}

/** Room 전용 동기화 상태. PENDING_SERVER는 서버가 그 주 run이 아직 부족하다고 돌려보낸 행이다(research R3). */
enum class StreakWeekSyncState {
    PENDING,
    SYNCED,
    PENDING_SERVER,
}

/** 주 하나의 판정 결과. success는 null(목표 전 OPEN)·false에서 true로만 바뀐다. */
data class StreakWeek(
    val weekStart: LocalDate,
    val weeklyFrequency: Int,
    val completedCount: Int,
    val success: Boolean?,
    val state: StreakWeekState,
    val zoneId: ZoneId,
    val closesAt: Instant,
    val evaluatedAt: Instant?,
    val syncState: StreakWeekSyncState,
)

/** 연속 기록 상태(012 data-model 3절). currentStreak는 주 결과로 다시 계산하는 값이다. */
data class StreakState(
    val userId: Id,
    val currentStreak: Int,
    val bestStreak: Int,
    val lastEvaluatedWeek: LocalDate?,
    val lastSuccessWeek: LocalDate?,
    val thisWeekStart: LocalDate,
    val thisWeekCompleted: Int,
    val thisWeekFrequency: Int?,
    // 홈 목표 달성 카드를 마지막으로 보여 준 주(FR-025, research R17). Room 전용.
    val goalCardShownWeek: LocalDate?,
    val computedAt: Instant,
)

/** 011 상단·홈이 읽는 값(contracts/android-interfaces.md). 이번 주 완료 수·빈도는 004 값 그대로다. */
data class StreakSummary(
    val currentStreak: Int,
    val bestStreak: Int,
    val thisWeekCompleted: Int,
    val thisWeekFrequency: Int?,
    val thisWeekStart: LocalDate,
    val thisWeekSuccess: Boolean,
    val goalCardPending: Boolean,
)

enum class EvaluateReason {
    APP_START,
    RUN_FINALIZED,
    RUN_ARRIVED,
    DATE_CHANGED,
    RESTORED,
}
