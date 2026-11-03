package com.learnrun.app.debug

import com.learnrun.core.domain.engagement.ReminderBlockedReason
import com.learnrun.core.domain.engagement.ReminderOutcome
import com.learnrun.core.domain.engagement.RescheduleReason
import com.learnrun.core.fixtures.stage.StageDebugClockActions
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime

/**
 * 012 알림 확인 메뉴의 동작(T087, quickstart 24~39). AlarmManager를 기다리지 않고 알람이 울린 것처럼 확인한다.
 * "다음 알람 즉시 실행"은 앱 시계를 예약 시각(늦게 실행이면 그만큼 뒤)으로 옮긴 뒤 receiver와 같은 처리([fire])를 부른다.
 * 시계를 옮기면 예약도 그 시각 기준으로 다시 계산한다.
 */
class ReminderDebugActions(
    private val clock: StageDebugClockActions,
    private val schedule: suspend () -> NextReminder?,
    private val exact: () -> Boolean,
    private val fire: suspend (scheduledFor: Instant, exact: Boolean) -> ReminderOutcome,
    private val reschedule: suspend (RescheduleReason) -> Unit,
) {
    /** 이 기기에 걸린 다음 알람. 예약이 없으면 [scheduledFor]가 null이고 [blockedReason]이 이유다. */
    data class NextReminder(
        val scheduledFor: Instant?,
        val exact: Boolean,
        val blockedReason: ReminderBlockedReason?,
    )

    sealed interface FireResult {
        data class Fired(
            val scheduledFor: Instant,
            val firedAt: Instant,
            val exact: Boolean,
            val outcome: ReminderOutcome,
        ) : FireResult

        data class NotScheduled(
            val blockedReason: ReminderBlockedReason?,
        ) : FireResult
    }

    suspend fun next(): NextReminder? = schedule()

    suspend fun fireNext(late: Duration = Duration.ZERO): FireResult {
        val next = schedule()
        val scheduledFor = next?.scheduledFor ?: return FireResult.NotScheduled(next?.blockedReason)
        val firedAt = scheduledFor.plus(late)
        val exact = exact()
        clock.fix(firedAt)
        return FireResult.Fired(scheduledFor, firedAt, exact, fire(scheduledFor, exact))
    }

    suspend fun fixAt(local: LocalDateTime) {
        clock.fix(local.atZone(clock.zoneId()).toInstant())
        reschedule(RescheduleReason.TIME_CHANGED)
    }

    suspend fun advance(duration: Duration) {
        clock.fix(clock.now().plus(duration))
        reschedule(RescheduleReason.TIME_CHANGED)
    }

    suspend fun resetClock() {
        clock.reset()
        reschedule(RescheduleReason.TIME_CHANGED)
    }

    companion object {
        /** quickstart 36: 예정보다 61분 늦게 울리면 MISSED_LATE다. */
        val LATE: Duration = Duration.ofMinutes(61)
    }
}
