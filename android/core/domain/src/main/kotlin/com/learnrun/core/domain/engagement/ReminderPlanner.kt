package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.model.RunCalendar
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/** 다음 예약 계산 입력. 이번 주 완료 수·빈도는 004 값 그대로다(FR-015). */
data class ReminderPlanInput(
    val enabled: Boolean,
    val time: LocalTime?,
    val days: Set<Int>,
    val isNotificationDevice: Boolean,
    val permissionGranted: Boolean,
    val hasStage: Boolean,
    val weekCompleted: Int,
    val weekFrequency: Int?,
    val now: Instant,
    val zone: ZoneId,
)

/**
 * [fireAt]은 다음에 알람을 걸 시각이자 설정 화면 "다음 알림" 값이다. 예약할 수 없으면 null과 [blockedReason]을 준다.
 * 이번 주 목표를 채웠으면 다음 주 첫 선택 요일과 WEEK_DONE을 함께 준다.
 */
data class ReminderPlan(
    val fireAt: ZonedDateTime?,
    val blockedReason: ReminderBlockedReason?,
)

/** 알람이 울린 순간의 판단 입력(research R10). [ranToday]는 오늘 시작한 run이 하나라도 있는지(종류·완료 무관)다. */
data class ReminderContext(
    val active: Boolean,
    val days: Set<Int>,
    val scheduledFor: Instant,
    val firedAt: Instant,
    val zone: ZoneId,
    val permissionGranted: Boolean,
    val hasStage: Boolean,
    val lastSentOn: LocalDate?,
    val ranToday: Boolean,
    val weekCompleted: Int,
    val weekFrequency: Int?,
)

data class ReminderDecision(
    val outcome: ReminderOutcome,
    val localDate: LocalDate,
)

/** 하루 한 번 알림 규칙(FR-013~FR-017, research R7·R10). 같은 입력이면 같은 결과다. */
object ReminderPlanner {
    // 예정보다 이만큼 넘게 늦게 울리면 보내지 않는다(research R7 초안). 꺼져 있던 휴대폰이 늦게 울리는 경우다.
    val LATE_LIMIT: Duration = Duration.ofMinutes(60)
    private const val SEARCH_DAYS = 15L

    fun next(input: ReminderPlanInput): ReminderPlan {
        val time = input.time
        when {
            !input.enabled -> return ReminderPlan(null, ReminderBlockedReason.DISABLED)
            time == null || input.days.isEmpty() -> return ReminderPlan(null, ReminderBlockedReason.NO_DAYS)
            !input.isNotificationDevice -> return ReminderPlan(null, ReminderBlockedReason.NOT_NOTIFICATION_DEVICE)
            !input.permissionGranted -> return ReminderPlan(null, ReminderBlockedReason.NO_PERMISSION)
            !input.hasStage -> return ReminderPlan(null, ReminderBlockedReason.NO_STAGE)
        }
        val now = input.now.atZone(input.zone)
        val thisWeek = RunCalendar.belongingWeekOf(now.toLocalDate())
        val weekDone = input.weekFrequency?.let { input.weekCompleted >= it } ?: false
        val fireAt =
            (0 until SEARCH_DAYS)
                .asSequence()
                .map { ZonedDateTime.of(now.toLocalDate().plusDays(it), time, input.zone) }
                .filter { it.isAfter(now) && it.dayOfWeek.value in input.days }
                // 이번 주 목표를 채웠으면 이번 주에는 보내지 않는다. 다음 주부터 다시 본다(FR-015).
                .filterNot { weekDone && RunCalendar.belongingWeekOf(it.toLocalDate()) == thisWeek }
                .firstOrNull()
        return ReminderPlan(fireAt, if (weekDone) ReminderBlockedReason.WEEK_DONE else null)
    }

    fun decide(context: ReminderContext): ReminderDecision {
        val today = RunCalendar.localDateOf(context.firedAt, context.zone)
        val outcome =
            when {
                !context.active -> ReminderOutcome.SKIPPED_NOT_ACTIVE
                today.dayOfWeek.value !in context.days -> ReminderOutcome.SKIPPED_NOT_SELECTED_DAY
                context.firedAt.isAfter(context.scheduledFor.plus(LATE_LIMIT)) -> ReminderOutcome.MISSED_LATE
                !context.permissionGranted -> ReminderOutcome.SKIPPED_NO_PERMISSION
                !context.hasStage -> ReminderOutcome.SKIPPED_NO_STAGE
                context.lastSentOn == today -> ReminderOutcome.SKIPPED_ALREADY_SENT
                context.ranToday -> ReminderOutcome.SKIPPED_RAN_TODAY
                context.weekFrequency != null && context.weekCompleted >= context.weekFrequency -> ReminderOutcome.SKIPPED_WEEK_DONE
                else -> ReminderOutcome.SENT
            }
        return ReminderDecision(outcome, today)
    }
}
