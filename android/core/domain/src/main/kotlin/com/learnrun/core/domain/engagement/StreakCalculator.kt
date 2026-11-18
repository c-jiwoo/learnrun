package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * [StreakCalculator] 입력. 주별 인정 run과 빈도는 004 값을 그대로 넘기고 012는 다시 세지 않는다(FR-006).
 *
 * @property weeks 지금까지 저장한 주 결과
 * @property completedByWeek 004 주간 안내의 인정 run 목록
 * @property frequencyByWeek 그 주 월요일에 적용된 빈도(FR-009). 처음 쓴 뒤에는 저장된 값을 쓴다
 * @property arrivals run이 이 기기에 처음 들어온 시각(research R5). 없으면 지금 들어온 것으로 본다
 * @property firstWeek 004 첫 안내 주. null이면 판정하지 않는다
 */
data class StreakInput(
    val weeks: List<StreakWeek>,
    val completedByWeek: Map<LocalDate, List<Id>>,
    val frequencyByWeek: Map<LocalDate, Int>,
    val arrivals: Map<Id, Instant>,
    val firstWeek: LocalDate?,
    val previousBest: Int,
    val now: Instant,
    val zone: ZoneId,
)

/** [weeks]는 첫 주부터 이번 주까지 모든 주, [changed]는 이번 계산으로 새로 생기거나 바뀐 주다. */
data class StreakResult(
    val weeks: List<StreakWeek>,
    val changed: List<StreakWeek>,
    val current: Int,
    val best: Int,
    val thisWeekStart: LocalDate,
    val lastEvaluatedWeek: LocalDate?,
    val lastSuccessWeek: LocalDate?,
)

/**
 * 주 단위 연속 기록(research R4·R5). 같은 입력이면 같은 결과를 낸다(FR-012).
 * - 이번 주(OPEN)는 완료 수가 [requiredRuns]에 닿는 순간 성공이고 연속 기록이 바로 1 는다(FR-007). 닿기 전이면 success=null이다.
 * - [ONE_RUN_FROM] 주부터는 인정 run 1개면 성공이다. 그 전 주는 그 주 빈도를 채워야 성공이다(FR-006, 2026-11-11).
 * - 끝난 주는 EVALUATED로 true/false가 정해지고, 마감(다음 주 월요일 0시 + 7일)이 지나면 FINAL로 더 바뀌지 않는다(FR-024).
 * - 완료 수에는 마감 전에 이 기기에 들어온 run만 센다. 012가 004 값에 거는 필터는 이것뿐이다.
 * - success는 null·false에서 true로만, 완료 수는 줄지 않고, 최고 기록은 max로만 바뀐다(FR-008).
 */
object StreakCalculator {
    private const val DAYS_TO_REJUDGE = 7L

    /** 이 주부터 주에 인정 run 1개면 연속 기록이 이어진다(FR-006, 2026-11-11). 그 전 주는 다시 판정하지 않고 빈도 기준을 유지한다. */
    val ONE_RUN_FROM: LocalDate = LocalDate.of(2026, 11, 9)

    /** [week]가 성공하려면 필요한 인정 run 수. 서버 주 병합 검사도 같은 기준을 쓴다. */
    fun requiredRuns(
        week: LocalDate,
        weeklyFrequency: Int,
    ): Int = if (week.isBefore(ONE_RUN_FROM)) weeklyFrequency else 1

    fun evaluate(input: StreakInput): StreakResult {
        val thisWeek = RunCalendar.belongingWeekOf(RunCalendar.localDateOf(input.now, input.zone))
        val first = input.firstWeek?.let(RunCalendar::belongingWeekOf)
        val stored = input.weeks.associateBy { it.weekStart }
        if (first == null || first.isAfter(thisWeek)) {
            return StreakResult(emptyList(), emptyList(), 0, input.previousBest, thisWeek, null, null)
        }

        val weeks = mutableListOf<StreakWeek>()
        val changed = mutableListOf<StreakWeek>()
        var lastFrequency: Int? = null
        var week: LocalDate = first
        while (!week.isAfter(thisWeek)) {
            val before = stored[week]
            val next = judge(week, before, input, thisWeek, lastFrequency)
            if (next != null) {
                weeks += next
                lastFrequency = next.weeklyFrequency
                if (next != before) changed += next
            }
            week = week.plusWeeks(1)
        }

        val current = currentStreak(weeks, first, thisWeek)
        return StreakResult(
            weeks = weeks,
            changed = changed,
            current = current,
            best = maxOf(input.previousBest, current, bestRun(weeks)),
            thisWeekStart = thisWeek,
            lastEvaluatedWeek = weeks.lastOrNull { it.state != StreakWeekState.OPEN }?.weekStart,
            lastSuccessWeek = weeks.lastOrNull { it.success == true }?.weekStart,
        )
    }

    private fun judge(
        week: LocalDate,
        before: StreakWeek?,
        input: StreakInput,
        thisWeek: LocalDate,
        lastFrequency: Int?,
    ): StreakWeek? {
        if (before?.state == StreakWeekState.FINAL) return before
        // 안내가 없는 주는 직전 주 빈도로 실패 주를 만든다. 빈도를 한 번도 모르면 주를 만들지 않는다(연속이 끊긴다).
        val frequency = before?.weeklyFrequency ?: input.frequencyByWeek[week] ?: lastFrequency ?: return null
        val zone = before?.zoneId ?: input.zone
        val closesAt =
            before?.closesAt ?: week
                .plusWeeks(1)
                .plusDays(DAYS_TO_REJUDGE)
                .atStartOfDay(zone)
                .toInstant()
        val counted =
            input.completedByWeek[week].orEmpty().count { runId -> (input.arrivals[runId] ?: input.now).isBefore(closesAt) }
        val completed = maxOf(before?.completedCount ?: 0, counted)
        val reached = completed >= requiredRuns(week, frequency) || before?.success == true

        val state =
            when {
                week == thisWeek -> StreakWeekState.OPEN
                !input.now.isBefore(closesAt) -> StreakWeekState.FINAL
                else -> StreakWeekState.EVALUATED
            }
        val success =
            when {
                reached -> true
                state == StreakWeekState.OPEN -> null
                else -> false
            }
        val evaluatedAt = before?.evaluatedAt ?: input.now.takeIf { state != StreakWeekState.OPEN }
        val next =
            StreakWeek(
                weekStart = week,
                weeklyFrequency = frequency,
                completedCount = completed,
                success = success,
                state = state,
                zoneId = zone,
                closesAt = closesAt,
                evaluatedAt = evaluatedAt,
                syncState = before?.syncState ?: StreakWeekSyncState.PENDING,
            )
        if (before == null) return next
        val same =
            before.copy(syncState = next.syncState) == next
        return if (same) before else next.copy(syncState = StreakWeekSyncState.PENDING)
    }

    // 이번 주가 성공이면 이번 주부터, 아니면 지난주부터 거꾸로 이어진 성공 주를 센다. 빠진 주는 끊긴 것으로 본다.
    private fun currentStreak(
        weeks: List<StreakWeek>,
        first: LocalDate,
        thisWeek: LocalDate,
    ): Int {
        val byWeek = weeks.associateBy { it.weekStart }
        var count = 0
        var week = if (byWeek[thisWeek]?.success == true) thisWeek else thisWeek.minusWeeks(1)
        while (!week.isBefore(first)) {
            if (byWeek[week]?.success != true) break
            count++
            week = week.minusWeeks(1)
        }
        return count
    }

    private fun bestRun(weeks: List<StreakWeek>): Int {
        var best = 0
        var run = 0
        var previous: LocalDate? = null
        for (week in weeks.sortedBy { it.weekStart }) {
            val contiguous = previous != null && week.weekStart == previous.plusWeeks(1)
            run = if (week.success == true) (if (contiguous) run + 1 else 1) else 0
            best = maxOf(best, run)
            previous = week.weekStart
        }
        return best
    }
}
