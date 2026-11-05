package com.learnrun.core.fixtures.records

import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.weeklyreport.WeeklyAi
import com.learnrun.core.domain.weeklyreport.WeeklyAiSections
import com.learnrun.core.domain.weeklyreport.WeeklyGoal
import com.learnrun.core.domain.weeklyreport.WeeklyGoalStatus
import com.learnrun.core.domain.weeklyreport.WeeklyPick
import com.learnrun.core.domain.weeklyreport.WeeklyPickRole
import com.learnrun.core.domain.weeklyreport.WeeklyPrevious
import com.learnrun.core.domain.weeklyreport.WeeklyReport
import com.learnrun.core.domain.weeklyreport.WeeklySummaryValues
import com.learnrun.core.domain.weeklyreport.WeeklyVerdict
import java.time.Instant
import java.time.LocalDate

/** 018 주간 리포트 화면 시나리오(spec US2·quickstart W1~W9). 카드는 넘겨받은 run id를 가리켜 누르면 그 기록 상세가 열린다. */
enum class WeeklyReportScenario {
    /** 3회 · 12.4km · 1시간 18분, 주간 목표 3/3, 지지난주 2회, 짚어보기 두 개, AI 글 있음. */
    NORMAL,

    /** 수치·카드는 있고 AI 글은 실패·탈락 등으로 숨김. */
    AI_HIDDEN,

    /** 판정 run이 하나라 "지난주 러닝" 카드 하나. */
    ONE_PICK,

    /** 판정 run이 없어(측정·짧은 기록만) 짚어보기 영역이 없고 목표는 해당 없음. */
    NO_PICKS,

    /** 지지난주 기록이 없어 비교하지 않음. */
    NO_COMPARISON,
}

object WeeklyReportScenarios {
    val WEEK: LocalDate = LocalDate.parse("2026-10-19")

    /**
     * @param best 가장 좋았던(또는 하나뿐인) run
     * @param worst 아쉬웠던 run
     */
    fun generate(
        scenario: WeeklyReportScenario,
        best: RunId,
        worst: RunId,
        weekStart: LocalDate = WEEK,
    ): WeeklyReport {
        val bestCard = WeeklyPick(WeeklyPickRole.BEST, best, weekStart.plusDays(5), RunKind.CHALLENGE, 4_100.0, WeeklyVerdict.PASSED)
        val worstCard = WeeklyPick(WeeklyPickRole.WORST, worst, weekStart.plusDays(2), RunKind.MAINTENANCE, 4_200.0, WeeklyVerdict.FAILED)
        val picks =
            when (scenario) {
                WeeklyReportScenario.ONE_PICK -> listOf(bestCard.copy(role = WeeklyPickRole.ONLY))
                WeeklyReportScenario.NO_PICKS -> emptyList()
                else -> listOf(bestCard, worstCard)
            }
        val summary =
            WeeklySummaryValues(
                runCount = 3,
                distanceMeters = 12_400.0,
                movingMs = 4_680_000,
                goal =
                    if (scenario == WeeklyReportScenario.NO_PICKS) {
                        WeeklyGoal(WeeklyGoalStatus.NOT_APPLICABLE, null, null)
                    } else {
                        WeeklyGoal(WeeklyGoalStatus.ACHIEVED, 3, 3)
                    },
                previous =
                    if (scenario == WeeklyReportScenario.NO_COMPARISON || scenario == WeeklyReportScenario.NO_PICKS) {
                        null
                    } else {
                        WeeklyPrevious(2, 8_000.0, 3_000_000)
                    },
            )
        val ai =
            when (scenario) {
                WeeklyReportScenario.AI_HIDDEN -> {
                    WeeklyAi.Hidden
                }

                else -> {
                    WeeklyAi.Shown(
                        WeeklyAiSections(
                            summary =
                                if (summary.previous == null) {
                                    listOf("지난주 3회 12.4km를 1시간 18분 동안 달렸어요.")
                                } else {
                                    listOf("지난주 3회 12.4km를 1시간 18분 동안 달렸어요.", "지지난주보다 1회 더 달렸어요.")
                                },
                            best = if (picks.isEmpty()) null else listOf("목표 범위 안에서 가장 오래 달린 러닝이었어요."),
                            worst = if (picks.size == 2) listOf("후반에 발걸음이 조금 느려졌어요.") else null,
                            trends = listOf("페이스가 대체로 고르게 유지됐어요.", "무릎이 아프다고 한 번 답했어요. 아프면 가볍게 가요."),
                            plan = listOf("이번 주도 기록 유지 러닝으로 가볍게 시작해요.", "세 번째 러닝에서 기록 도전을 해 봐요."),
                        ),
                    )
                }
            }
        return WeeklyReport(
            weekStart = weekStart,
            summary = summary,
            picks = picks,
            ai = ai,
            aggregatedAt = Instant.parse("2026-10-25T18:05:00Z"),
            hasLaterRuns = false,
        )
    }

    /** 시나리오마다 한 주씩, 최신 주가 [WeeklyReportScenario.NORMAL]인 목록. */
    fun all(
        best: RunId,
        worst: RunId,
    ): List<WeeklyReport> =
        WeeklyReportScenario.entries.mapIndexed { index, scenario ->
            generate(scenario, best, worst, WEEK.minusWeeks(index.toLong()))
        }
}
