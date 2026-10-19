package com.learnrun.core.domain.model

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.WeightSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class CalendarAndTransitionTest {
    private val seoul = ZoneId.of("Asia/Seoul")
    private val la = ZoneId.of("America/Los_Angeles")
    private val userId = id("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b")
    private val runId = id("0b5f8e1a-2c3d-4e4f-9a0b-1c2d3e4f5a6b")

    private fun id(text: String): Id = Id.parse(text).getOrNull()!!

    private fun DomainResult<*>.validationCode(): String? = (errorOrNull() as? DomainError.Validation)?.code

    @Nested
    inner class BelongingWeek {
        @Test
        fun `zoneId 기준으로 localDate와 월요일 belongingWeek를 계산한다`() {
            // 서울 2026-10-19(월) 00:30 = UTC 2026-10-18(일) 15:30
            val at = Instant.parse("2026-10-18T15:30:00Z")
            val inSeoul = RunCalendar.placementOf(at, seoul)
            assertEquals(LocalDate.of(2026, 10, 19), inSeoul.localDate)
            assertEquals(LocalDate.of(2026, 10, 19), inSeoul.belongingWeek)

            val inUtc = RunCalendar.placementOf(at, ZoneId.of("UTC"))
            assertEquals(LocalDate.of(2026, 10, 18), inUtc.localDate)
            assertEquals(LocalDate.of(2026, 10, 12), inUtc.belongingWeek)
        }

        @Test
        fun `일요일 밤은 그 주 월요일에 속한다`() {
            val sundayNight = Instant.parse("2026-10-25T14:59:59Z") // 서울 10-25(일) 23:59:59
            assertEquals(LocalDate.of(2026, 10, 19), RunCalendar.placementOf(sundayNight, seoul).belongingWeek)
        }

        @Test
        fun `시작 snapshot의 달력 소속은 기기 시간대가 바뀌어도 그대로다`() {
            val startedAt = Instant.parse("2026-10-18T15:30:00Z")
            val snapshot = startSnapshot(startedAt, seoul)
            val stored = snapshot.copy()

            // 기기 시간대를 LA로 바꿔 같은 시각을 다시 계산하면 다른 날짜가 나온다.
            val recomputed = RunCalendar.placementOf(startedAt, la)
            assertNotEquals(snapshot.localDate, recomputed.localDate)

            // 저장된 snapshot은 시작 당시 zoneId로 계산한 값을 유지하고 검증도 통과한다.
            assertEquals(stored, snapshot)
            assertEquals(seoul, snapshot.zoneId)
            assertEquals(LocalDate.of(2026, 10, 19), snapshot.localDate)
            assertInstanceOf(DomainResult.Success::class.java, snapshot.validateAgainst(startedAt))
        }

        @Test
        fun `belongingWeek가 월요일이 아니거나 localDate와 맞지 않으면 거절한다`() {
            val startedAt = Instant.parse("2026-10-18T15:30:00Z")
            val snapshot = startSnapshot(startedAt, seoul)
            assertEquals(
                ValidationCodes.MISMATCH,
                snapshot.copy(belongingWeek = LocalDate.of(2026, 10, 20)).validate().validationCode(),
            )
            assertEquals(
                ValidationCodes.MISMATCH,
                snapshot
                    .copy(localDate = LocalDate.of(2026, 10, 20), belongingWeek = LocalDate.of(2026, 10, 19))
                    .validateAgainst(startedAt)
                    .validationCode(),
            )
        }
    }

    @Nested
    inner class GoalChangeEffectiveOn {
        @Test
        fun `월요일에 바꿔도 다음 월요일에 적용한다`() {
            val monday = Instant.parse("2026-10-19T01:00:00Z") // 서울 10-19(월) 10:00
            assertEquals(LocalDate.of(2026, 10, 26), GoalChangeReservation.effectiveOnFor(monday, seoul))
        }

        @Test
        fun `주 중간과 일요일 변경은 바로 다음 월요일이다`() {
            val wednesday = Instant.parse("2026-10-21T03:00:00Z")
            assertEquals(LocalDate.of(2026, 10, 26), GoalChangeReservation.effectiveOnFor(wednesday, seoul))
            val sunday = Instant.parse("2026-10-25T14:00:00Z") // 서울 10-25(일) 23:00
            assertEquals(LocalDate.of(2026, 10, 26), GoalChangeReservation.effectiveOnFor(sunday, seoul))
        }

        @Test
        fun `변경 당시 시간대 기준으로 계산한다`() {
            // 서울은 월요일 00:30, LA는 일요일 08:30
            val at = Instant.parse("2026-10-18T15:30:00Z")
            assertEquals(LocalDate.of(2026, 10, 26), GoalChangeReservation.effectiveOnFor(at, seoul))
            assertEquals(LocalDate.of(2026, 10, 19), GoalChangeReservation.effectiveOnFor(at, la))
        }

        @Test
        fun `예약은 PENDING에서 APPLIED나 CANCELLED로 한 번만 바뀐다`() {
            val changedAt = Instant.parse("2026-10-21T03:00:00Z")
            val reservation =
                GoalChangeReservation.create(
                    id = id("1a2b3c4d-5e6f-4a7b-8c9d-0e1f2a3b4c5d"),
                    userId = userId,
                    previousValue = GoalChangeValue.WeeklyFrequency(3),
                    newValue = GoalChangeValue.WeeklyFrequency(4),
                    changedAt = changedAt,
                    zoneId = seoul,
                )
            assertEquals(GoalChangeStatus.PENDING, reservation.status)
            assertEquals(GoalChangeField.WEEKLY_FREQUENCY, reservation.field)
            assertEquals(LocalDate.of(2026, 10, 26), reservation.effectiveOn)
            assertInstanceOf(DomainResult.Success::class.java, reservation.validate())

            val appliedAt = Instant.parse("2026-10-25T15:00:00Z")
            val applied = reservation.apply(appliedAt).getOrNull()!!
            assertEquals(GoalChangeStatus.APPLIED, applied.status)
            assertEquals(appliedAt, applied.appliedAt)
            assertEquals(ValidationCodes.INVALID_TRANSITION, applied.apply(appliedAt).validationCode())
            assertEquals(ValidationCodes.INVALID_TRANSITION, applied.cancel(appliedAt).validationCode())

            val cancelled = reservation.cancel(appliedAt).getOrNull()!!
            assertEquals(GoalChangeStatus.CANCELLED, cancelled.status)
            assertEquals(appliedAt, cancelled.cancelledAt)
            assertEquals(ValidationCodes.INVALID_TRANSITION, cancelled.apply(appliedAt).validationCode())
        }

        @Test
        fun `field와 값 타입이 다르면 거절한다`() {
            val reservation =
                GoalChangeReservation.create(
                    id = id("1a2b3c4d-5e6f-4a7b-8c9d-0e1f2a3b4c5d"),
                    userId = userId,
                    previousValue = GoalChangeValue.AxisValue(Axis.DURATION),
                    newValue = GoalChangeValue.AxisValue(Axis.DISTANCE),
                    changedAt = Instant.parse("2026-10-21T03:00:00Z"),
                    zoneId = seoul,
                )
            assertInstanceOf(DomainResult.Success::class.java, reservation.validate())
            assertEquals(
                ValidationCodes.MISMATCH,
                reservation.copy(newValue = GoalChangeValue.WeeklyFrequency(3)).validate().validationCode(),
            )
            assertEquals(
                ValidationCodes.MISMATCH,
                reservation.copy(effectiveOn = LocalDate.of(2026, 10, 21)).validate().validationCode(),
            )
        }
    }

    @Nested
    inner class JudgementTransition {
        private val finalizedAt = Instant.parse("2026-10-21T04:00:00Z")

        @Test
        fun `초기 판정은 PENDING이고 finalizedAt이 없다`() {
            val initial = Judgement.initial()
            assertEquals(JudgementStatus.PENDING, initial.status)
            assertNull(initial.finalizedAt)
            assertEquals(false, initial.promotionApplied)
            assertNull(initial.stageRunRecognized)
            assertInstanceOf(DomainResult.Success::class.java, initial.validate())
        }

        @Test
        fun `PENDING에서 최종 상태로 한 번만 바뀐다`() {
            val passed = Judgement.initial().finalize(JudgementStatus.PASSED, finalizedAt).getOrNull()!!
            assertEquals(JudgementStatus.PASSED, passed.status)
            assertEquals(finalizedAt, passed.finalizedAt)
            assertEquals(ValidationCodes.INVALID_TRANSITION, passed.finalize(JudgementStatus.FAILED, finalizedAt).validationCode())
            assertEquals(
                ValidationCodes.INVALID_TRANSITION,
                Judgement.initial().finalize(JudgementStatus.PENDING, finalizedAt).validationCode(),
            )
        }

        @Test
        fun `PENDING만 finalizedAt이 null이다`() {
            assertEquals(
                ValidationCodes.NOT_ALLOWED,
                Judgement
                    .initial()
                    .copy(finalizedAt = finalizedAt)
                    .validate()
                    .validationCode(),
            )
            assertEquals(
                ValidationCodes.REQUIRED,
                Judgement(JudgementStatus.FAILED, null, promotionApplied = false, stageRunRecognized = true).validate().validationCode(),
            )
        }

        @Test
        fun `promotionApplied는 PASSED에서 false에서 true로 한 번만 바뀐다`() {
            val passed = Judgement.initial().finalize(JudgementStatus.PASSED, finalizedAt).getOrNull()!!
            val promoted = passed.applyPromotion().getOrNull()!!
            assertEquals(true, promoted.promotionApplied)
            assertEquals(ValidationCodes.INVALID_TRANSITION, promoted.applyPromotion().validationCode())

            listOf(JudgementStatus.FAILED, JudgementStatus.NOT_APPLICABLE).forEach { status ->
                val judged = Judgement.initial().finalize(status, finalizedAt).getOrNull()!!
                assertEquals(ValidationCodes.INVALID_TRANSITION, judged.applyPromotion().validationCode())
            }
            assertEquals(ValidationCodes.INVALID_TRANSITION, Judgement.initial().applyPromotion().validationCode())
            assertEquals(
                ValidationCodes.NOT_ALLOWED,
                Judgement(JudgementStatus.FAILED, finalizedAt, promotionApplied = true, stageRunRecognized = true)
                    .validate()
                    .validationCode(),
            )
        }
    }

    private fun startSnapshot(
        startedAt: Instant,
        zoneId: ZoneId,
    ): RunStartSnapshot {
        val placement = RunCalendar.placementOf(startedAt, zoneId)
        return RunStartSnapshot(
            runId = runId,
            axis = Axis.DURATION,
            targetDistanceMeters = null,
            ladderId = null,
            currentStageNumber = null,
            selectedStageNumber = null,
            challengeStageNumber = null,
            challengeGoal = null,
            targetPace = null,
            zoneId = placement.zoneId,
            localDate = placement.localDate,
            belongingWeek = placement.belongingWeek,
            weightKg = 65.0,
            weightSource = WeightSource.DEFAULT,
            aiConsentId = null,
            trainingConsentId = null,
            autoPause = true,
        )
    }
}
