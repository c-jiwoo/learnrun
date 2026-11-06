package com.learnrun.core.domain.weeklyreport

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunKind
import java.time.Instant
import java.time.LocalDate

/**
 * 목록 한 줄(FR-028). 주 기간은 [weekStart]부터 7일이다.
 *
 * @property isNew 아직 열지 않은 리포트(`readAt == null`). "새 리포트" 표시를 붙인다
 */
data class WeeklyReportListItem(
    val weekStart: LocalDate,
    val runCount: Int,
    val distanceMeters: Double,
    val isNew: Boolean,
)

/**
 * 주간 리포트 상세(FR-015~FR-020·FR-025). 수치·카드는 모두 서버 값이고 AI 글이 없어도 보인다.
 *
 * @property aggregatedAt 집계 기준 시각
 * @property hasLaterRuns 집계 뒤 들어와 이 리포트에 없는 run이 있는지(FR-013)
 */
data class WeeklyReport(
    val weekStart: LocalDate,
    val summary: WeeklySummaryValues,
    val picks: List<WeeklyPick>,
    val ai: WeeklyAi,
    val aggregatedAt: Instant,
    val hasLaterRuns: Boolean,
)

/**
 * 서버가 계산한 한 주 요약(018 openapi `WeeklySummary`). 지지난주 대비 차이는 화면이 `현재 - previous`로 계산한다.
 *
 * @property previous 지지난주 값. 지지난주 대상 run이 없으면 null이고 화면은 "비교할 지난 기록이 없어요"를 보인다
 */
data class WeeklySummaryValues(
    val runCount: Int,
    val distanceMeters: Double,
    val movingMs: Long,
    val goal: WeeklyGoal,
    val previous: WeeklyPrevious?,
)

/** 주간 빈도 목표. [WeeklyGoalStatus.NOT_APPLICABLE]이면 완료 수·목표가 없다. */
data class WeeklyGoal(
    val status: WeeklyGoalStatus,
    val completed: Int?,
    val target: Int?,
)

enum class WeeklyGoalStatus { ACHIEVED, NOT_ACHIEVED, NOT_APPLICABLE }

data class WeeklyPrevious(
    val runCount: Int,
    val distanceMeters: Double,
    val movingMs: Long,
)

/**
 * 짚어보기 카드(FR-018). 누르면 [runId]의 011 기록 상세를 연다.
 *
 * @property role [WeeklyPickRole.ONLY]면 후보가 하나라 "지난주 러닝"으로 보인다
 */
data class WeeklyPick(
    val role: WeeklyPickRole,
    val runId: RunId,
    val localDate: LocalDate,
    val kind: RunKind,
    val distanceMeters: Double,
    val verdict: WeeklyVerdict,
)

enum class WeeklyPickRole { BEST, WORST, ONLY }

enum class WeeklyVerdict { PASSED, FAILED }

/** AI 글. 실패·시간 초과·검사 탈락·미동의·일시 중지·감춤은 모두 [Hidden]이고 화면은 오류 문구 없이 자리를 숨긴다(FR-025). */
sealed interface WeeklyAi {
    data class Shown(
        val sections: WeeklyAiSections,
    ) : WeeklyAi

    data object Hidden : WeeklyAi
}

/**
 * 검사를 통과한 AI 글(018 openapi `WeeklyAiSections`).
 *
 * @property best 가장 좋았던 run(후보가 하나면 그 run) 이유. 짚어보기가 없으면 null
 * @property worst 아쉬웠던 run 이유. 그 카드가 없으면 null
 */
data class WeeklyAiSections(
    val summary: List<String>,
    val best: List<String>?,
    val worst: List<String>?,
    val trends: List<String>,
    val plan: List<String>,
)
