package com.learnrun.core.domain.interval

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.RunKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// T007: 기본·걷기달리기 구성, 빠른 구간 목표, 심박 구간, 거절 규칙(quickstart 1절, research 3·4·5절)
class IntervalPlannerTest {
    private val stage = PaceRange(420.0, 450.0)

    private fun input(
        experience: Experience = Experience.CURRENT,
        mode: RunMode = RunMode.PHONE,
        heartRateBasis: HeartRateBasis? = null,
        selectedKind: RunKind = RunKind.INTERVAL,
        stageTargetPace: PaceRange = stage,
    ) = IntervalPlanInput(
        selectedKind = selectedKind,
        source = IntervalSource.USER_SELECTED,
        experience = experience,
        selectedStageNumber = 3,
        stageTargetPace = stageTargetPace,
        mode = mode,
        heartRateBasis = heartRateBasis,
    )

    // A: 경험 CURRENT, 휴대폰만.
    private val userA = input()

    // B: 처음 달려요.
    private val userB = input(experience = Experience.NEW)

    // C: A + 휴대폰+워치, 최대 심박 190.
    private val userC = input(mode = RunMode.PHONE_WATCH, heartRateBasis = HeartRateBasis(190, estimated = false))

    private fun build(input: IntervalPlanInput) = (IntervalPlanner.build(input) as DomainResult.Success).value

    private fun IntervalPlan.fast() = segments.filter { it.kind == SegmentKind.FAST }

    private fun IntervalPlan.recovery() = segments.filter { it.kind == SegmentKind.RECOVERY }

    @Test
    fun `A는 워밍업 5분, 빠르게 1분 + 회복 2분 × 6, 쿨다운 3분이다`() {
        val plan = build(userA)

        assertEquals(IntervalVariant.DEFAULT, plan.variant)
        assertEquals(IntervalSource.USER_SELECTED, plan.source)
        assertEquals(stage, plan.stageTargetPace)
        assertEquals(IntervalRuleConfig.RULE_VERSION, plan.ruleVersion)
        val kinds =
            listOf(SegmentKind.WARMUP) +
                List(6) { listOf(SegmentKind.FAST, SegmentKind.RECOVERY) }.flatten() +
                SegmentKind.COOLDOWN
        assertEquals(kinds, plan.segments.map { it.kind })
        assertEquals((0 until 14).toList(), plan.segments.map { it.index })
        assertEquals(300_000L, plan.segments.first().plannedMs)
        assertEquals(180_000L, plan.segments.last().plannedMs)
        assertEquals(listOf(60_000L), plan.fast().map { it.plannedMs }.distinct())
        assertEquals(listOf(120_000L), plan.recovery().map { it.plannedMs }.distinct())
        assertEquals(26L * 60_000, plan.totalPlannedMs)
        assertEquals(6, plan.repetitions)
        assertEquals("빠르게", plan.fastLabel)
        assertEquals("천천히 또는 걷기", plan.recoveryLabel)
    }

    @Test
    fun `A의 빠른 목표는 6분30초~7분이고 회복·워밍업·쿨다운은 목표가 없다`() {
        val plan = build(userA)

        plan.fast().forEach { assertEquals(PaceRange(390.0, 420.0), it.targetPace) }
        plan.segments.filter { it.kind != SegmentKind.FAST }.forEach { assertNull(it.targetPace) }
        plan.segments.forEach {
            assertNull(it.targetHeartRateMin)
            assertNull(it.targetHeartRateMax)
        }
        assertNull(plan.heartRateBasis)
    }

    @Test
    fun `B는 걷기·달리기 라벨이고 달리기 목표는 스테이지 범위 그대로다`() {
        val plan = build(userB)

        assertEquals(IntervalVariant.WALK_RUN, plan.variant)
        assertEquals("달리기", plan.fastLabel)
        assertEquals("걷기", plan.recoveryLabel)
        assertEquals(14, plan.segments.size)
        assertEquals(26L * 60_000, plan.totalPlannedMs)
        plan.fast().forEach { assertEquals(stage, it.targetPace) }
        plan.recovery().forEach { assertNull(it.targetPace) }
    }

    @Test
    fun `C는 빠른 구간 152~171bpm, 회복 구간 114~133bpm이다`() {
        val plan = build(userC)

        assertEquals(HeartRateBasis(190, estimated = false), plan.heartRateBasis)
        plan.fast().forEach { assertEquals(152..171, it.targetHeartRateMin!!..it.targetHeartRateMax!!) }
        plan.recovery().forEach { assertEquals(114..133, it.targetHeartRateMin!!..it.targetHeartRateMax!!) }
        plan.segments.filter { it.kind == SegmentKind.WARMUP || it.kind == SegmentKind.COOLDOWN }.forEach {
            assertNull(it.targetHeartRateMin)
            assertNull(it.targetHeartRateMax)
        }
        plan.fast().forEach { assertEquals(PaceRange(390.0, 420.0), it.targetPace) }
    }

    @Test
    fun `심박 구간은 하한 올림·상한 내림이고 추정 표시는 그대로 넘긴다`() {
        // 최대 심박 187: Z4 149.6~168.3 → 150~168, Z2 112.2~130.9 → 113~130.
        val plan = build(input(mode = RunMode.PHONE_WATCH, heartRateBasis = HeartRateBasis(187, estimated = true)))

        assertEquals(true, plan.heartRateBasis?.estimated)
        assertEquals(150, plan.fast().first().targetHeartRateMin)
        assertEquals(168, plan.fast().first().targetHeartRateMax)
        assertEquals(113, plan.recovery().first().targetHeartRateMin)
        assertEquals(130, plan.recovery().first().targetHeartRateMax)
    }

    @Test
    fun `빠른 쪽은 180초 하한에서 자른다`() {
        val plan = build(input(stageTargetPace = PaceRange(200.0, 230.0)))

        assertEquals(PaceRange(180.0, 200.0), plan.fast().first().targetPace)
    }

    @Test
    fun `선택 종류가 인터벌이 아니면 NOT_INTERVAL이다`() {
        RunKind.entries.filter { it != RunKind.INTERVAL }.forEach { kind ->
            assertEquals(
                DomainError.Validation(IntervalValidationCodes.NOT_INTERVAL, "selectedKind"),
                IntervalPlanner.build(input(selectedKind = kind)).errorOrNull(),
            )
        }
    }

    @Test
    fun `워치만이면 WATCH_ONLY_NOT_ALLOWED다`() {
        assertEquals(
            DomainError.Validation(IntervalValidationCodes.WATCH_ONLY_NOT_ALLOWED, "mode"),
            IntervalPlanner.build(input(mode = RunMode.WATCH)).errorOrNull(),
        )
    }

    @Test
    fun `휴대폰+워치인데 심박 기준이 없거나 휴대폰만인데 있으면 거절한다`() {
        assertEquals(
            DomainError.Validation(ValidationCodes.REQUIRED, "heartRateBasis"),
            IntervalPlanner.build(input(mode = RunMode.PHONE_WATCH)).errorOrNull(),
        )
        assertEquals(
            DomainError.Validation(ValidationCodes.NOT_ALLOWED, "heartRateBasis"),
            IntervalPlanner.build(input(heartRateBasis = HeartRateBasis(190, estimated = false))).errorOrNull(),
        )
    }

    @Test
    fun `같은 입력은 같은 구성을 낸다`() {
        listOf(userA, userB, userC).forEach { input ->
            assertEquals(IntervalPlanner.build(input), IntervalPlanner.build(input))
        }
    }
}
