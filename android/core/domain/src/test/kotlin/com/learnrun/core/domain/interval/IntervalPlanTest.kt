package com.learnrun.core.domain.interval

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.run.IntervalExcludedReason
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalVariant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

// T003: 인터벌 구성·정책 상태 타입의 검증 규칙(data-model 1·2절)
class IntervalPlanTest {
    private val stage = PaceRange(420.0, 450.0)
    private val fastPace = PaceRange(390.0, 420.0)

    private fun segment(
        index: Int,
        kind: SegmentKind,
        plannedMs: Long,
        hr: IntRange? = null,
    ) = IntervalSegmentPlan(
        index = index,
        kind = kind,
        plannedMs = plannedMs,
        targetPace = if (kind == SegmentKind.FAST) fastPace else null,
        targetHeartRateMin = hr?.first,
        targetHeartRateMax = hr?.last,
    )

    private fun plan(
        variant: IntervalVariant = IntervalVariant.DEFAULT,
        segments: List<IntervalSegmentPlan> = defaultSegments(),
        heartRateBasis: HeartRateBasis? = null,
    ) = IntervalPlan(variant, IntervalSource.USER_SELECTED, stage, heartRateBasis, segments, IntervalRuleConfig.RULE_VERSION)

    private fun defaultSegments(): List<IntervalSegmentPlan> =
        buildList {
            add(segment(0, SegmentKind.WARMUP, 300_000))
            repeat(6) {
                add(segment(size, SegmentKind.FAST, 60_000))
                add(segment(size, SegmentKind.RECOVERY, 120_000))
            }
            add(segment(size, SegmentKind.COOLDOWN, 180_000))
        }

    @Test
    fun `기본 구성은 14구간·6회·26분이고 검증을 통과한다`() {
        val plan = plan()

        assertTrue(plan.validate() is DomainResult.Success)
        assertEquals(14, plan.segments.size)
        assertEquals(6, plan.repetitions)
        assertEquals(26L * 60_000, plan.totalPlannedMs)
        assertEquals("빠르게", plan.fastLabel)
        assertEquals("천천히 또는 걷기", plan.recoveryLabel)
    }

    @Test
    fun `걷기 달리기 라벨`() {
        val plan = plan(variant = IntervalVariant.WALK_RUN)

        assertEquals("달리기", plan.fastLabel)
        assertEquals("걷기", plan.recoveryLabel)
    }

    @Test
    fun `빠른 구간과 회복 구간 수가 다르면 거절한다`() {
        val error = plan(segments = defaultSegments().dropLast(2).mapIndexed { i, s -> s.copy(index = i) }).validate().errorOrNull()

        assertEquals(DomainError.Validation(ValidationCodes.MISMATCH, "segments"), error)
    }

    @Test
    fun `빠른 구간에 목표 페이스가 없으면 거절한다`() {
        val segments = defaultSegments().toMutableList().also { it[1] = it[1].copy(targetPace = null) }

        assertEquals(
            DomainError.Validation(ValidationCodes.REQUIRED, "segments[1].targetPace"),
            plan(segments = segments).validate().errorOrNull(),
        )
    }

    @Test
    fun `회복 구간에 목표 페이스가 있으면 거절한다`() {
        val segments = defaultSegments().toMutableList().also { it[2] = it[2].copy(targetPace = stage) }

        assertEquals(
            DomainError.Validation(ValidationCodes.NOT_ALLOWED, "segments[2].targetPace"),
            plan(segments = segments).validate().errorOrNull(),
        )
    }

    @Test
    fun `심박 범위는 하한이 상한 이하이고 심박 기준이 있을 때만 둔다`() {
        val withHr =
            defaultSegments().map {
                when (it.kind) {
                    SegmentKind.FAST -> it.copy(targetHeartRateMin = 152, targetHeartRateMax = 171)
                    SegmentKind.RECOVERY -> it.copy(targetHeartRateMin = 114, targetHeartRateMax = 133)
                    else -> it
                }
            }
        val basis = HeartRateBasis(190, estimated = false)
        assertTrue(plan(segments = withHr, heartRateBasis = basis).validate() is DomainResult.Success)
        // 심박 기준이 있는데 회복 구간 목표 심박이 빠지면 거절한다.
        val missingRecoveryHr =
            withHr.map {
                if (it.kind ==
                    SegmentKind.RECOVERY
                ) {
                    it.copy(targetHeartRateMin = null, targetHeartRateMax = null)
                } else {
                    it
                }
            }
        assertEquals(
            DomainError.Validation(ValidationCodes.REQUIRED, "segments[2].targetHeartRateMin"),
            plan(segments = missingRecoveryHr, heartRateBasis = basis).validate().errorOrNull(),
        )
        assertEquals(
            DomainError.Validation(ValidationCodes.NOT_ALLOWED, "segments[1].targetHeartRateMin"),
            plan(segments = withHr).validate().errorOrNull(),
        )

        val flipped = segment(1, SegmentKind.FAST, 60_000, hr = 171..152)
        assertEquals(DomainError.Validation(ValidationCodes.OUT_OF_RANGE, "targetHeartRateMin"), flipped.validate().errorOrNull())
    }

    @Test
    fun `순서가 어긋난 index는 거절한다`() {
        val segments = defaultSegments().reversed()

        assertEquals(DomainError.Validation(ValidationCodes.ORDER, "segments"), plan(segments = segments).validate().errorOrNull())
    }

    @Test
    fun `계획 구간은 실제 값이 빈 001 Interval이 된다`() {
        val interval = segment(1, SegmentKind.FAST, 60_000, hr = 152..171).toPlannedInterval()

        assertEquals(1, interval.index)
        assertEquals(fastPace, interval.targetPace)
        assertEquals(152, interval.targetHeartRateMin)
        assertEquals(171, interval.targetHeartRateMax)
        assertFalse(interval.adjusted)
        assertNull(interval.startedAt)
        assertNull(interval.inRangeTimeRatio)
        assertFalse(interval.excluded)
        assertTrue(interval.validate() is DomainResult.Success)
    }

    @Test
    fun `정책 상태는 진행 중 구간이 ACTIVE여야 한다`() {
        val statuses = List(14) { if (it == 0) SegmentStatus.ACTIVE else SegmentStatus.PLANNED }
        val state =
            IntervalPolicyState(
                currentIndex = 0,
                segmentStartMovingMs = 0,
                plannedMsOverride = null,
                preAnnounced = false,
                paceOffsetSecPerKm = 0,
                adjustmentCount = 0,
                handledSignalIds = emptySet(),
                finishSuggested = false,
                segmentStatus = statuses,
            )

        assertTrue(state.validate() is DomainResult.Success)
        assertFalse(state.finished)
        assertEquals(
            DomainError.Validation(ValidationCodes.MISMATCH, "segmentStatus"),
            state.copy(currentIndex = 1).validate().errorOrNull(),
        )
        // 깨진 복구 값은 예외 없이 검증 실패로 돌려준다.
        assertEquals(
            DomainError.Validation(ValidationCodes.OUT_OF_RANGE, "currentIndex"),
            state.copy(currentIndex = -1).validate().errorOrNull(),
        )
        val done = state.copy(currentIndex = 14, segmentStatus = List(14) { SegmentStatus.DONE })
        assertTrue(done.validate() is DomainResult.Success)
        assertTrue(done.finished)
    }

    @Test
    fun `제외 사유는 001 계약 1_1_0 코드 순서를 따른다`() {
        assertEquals(
            listOf("PAUSED", "SIGNAL_LOST", "STOPPED_EXCLUDED", "APP_GAP", "UNFINISHED"),
            ExcludedReason.entries.map { it.name },
        )
        assertEquals(IntervalExcludedReason.APP_GAP, ExcludedReason.APP_GAP)
    }

    @Test
    fun `PaceSecond 페이스는 0보다 커야 한다`() {
        val at = java.time.Instant.parse("2026-10-20T07:00:00Z")

        assertTrue(PaceSecond(at, null).validate() is DomainResult.Success)
        assertEquals(DomainError.Validation(ValidationCodes.OUT_OF_RANGE, "paceSecPerKm"), PaceSecond(at, 0.0).validate().errorOrNull())
    }
}
