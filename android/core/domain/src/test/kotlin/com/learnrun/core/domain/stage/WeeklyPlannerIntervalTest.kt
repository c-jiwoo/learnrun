package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.fixtures.SampleRunGenerator
import com.learnrun.core.fixtures.SampleScenario
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** T057: 인터벌 선택·취소는 이번 달리기의 의도이며 주간 기본 배치를 바꾸지 않는다(FR-022). */
class WeeklyPlannerIntervalTest {
    private val planner = WeeklyPlanner()

    @ParameterizedTest
    @ValueSource(ints = [2, 3, 4, 5])
    fun `주 2에서 5회 모두 인터벌을 자동 배치하지 않고 추가 회차는 유지다`(frequency: Int) {
        val slots = planner.slotKinds(frequency)

        assertEquals(frequency, slots.size)
        assertFalse(RunSlotKind.INTERVAL in slots)
        for (completedRuns in 0..frequency + 2) {
            val expected =
                if (completedRuns == frequency - 1) RunSlotKind.CHALLENGE else RunSlotKind.MAINTENANCE
            assertEquals(expected, planner.nextDefaultKind(frequency, completedRuns), "완료 $completedRuns/$frequency")
            if (completedRuns < frequency) assertEquals(expected, slots[completedRuns])
        }
    }

    @Test
    fun `첫 회차 인터벌 선택과 취소는 이후 기본 종류와 저장된 안내 및 현재 단계를 바꾸지 않는다`() {
        val sample =
            SampleRunGenerator.generate(
                scenario = SampleScenario.STAGE_WEEK_3X_FRESH,
                seed = 42,
                clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul")),
                owner = Id(UUID(0, 1)),
            )
        val guide = sample.weeklyRunGuides.single()
        val state = requireNotNull(sample.stageState)
        val savedGuide = guide.copy(slotKinds = guide.slotKinds.toList(), recognizedRunIds = guide.recognizedRunIds.toSet())
        val savedState = state.copy()
        val defaults =
            listOf(
                RunSlotKind.MAINTENANCE,
                RunSlotKind.MAINTENANCE,
                RunSlotKind.CHALLENGE,
                RunSlotKind.MAINTENANCE,
                RunSlotKind.MAINTENANCE,
                RunSlotKind.MAINTENANCE,
            )
        val initialSelection = RunSelection(planner.nextDefaultKind(guide.weeklyFrequency, guide.completedRuns))
        var selection = initialSelection

        for (kind in listOf(RunSlotKind.INTERVAL, RunSlotKind.MAINTENANCE)) {
            selection = selection.copy(kind = kind)

            assertEquals(kind, selection.kind)
            assertEquals(initialSelection.stage, selection.stage)
            assertEquals(defaults.take(guide.weeklyFrequency), planner.slotKinds(guide.weeklyFrequency))
            assertEquals(
                defaults,
                (0..guide.weeklyFrequency + 2).map { planner.nextDefaultKind(guide.weeklyFrequency, it) },
            )
            assertEquals(savedGuide, guide)
            assertEquals(savedState, state)
        }
        assertEquals(initialSelection, selection)
    }
}
