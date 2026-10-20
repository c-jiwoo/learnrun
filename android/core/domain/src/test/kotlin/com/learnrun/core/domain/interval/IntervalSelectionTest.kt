package com.learnrun.core.domain.interval

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.RunKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

// T010: 인터벌 선택·해제(FR-007, US1-6·7). 구성 여부는 회차 기본 배치가 아니라 이번에 고른 종류로만 정한다.
class IntervalSelectionTest {
    private val notInterval = DomainError.Validation(IntervalValidationCodes.NOT_INTERVAL, "selectedKind")

    private fun input(
        selectedKind: RunKind,
        source: IntervalSource,
    ) = IntervalPlanInput(
        selectedKind = selectedKind,
        source = source,
        experience = Experience.CURRENT,
        selectedStageNumber = 3,
        stageTargetPace = PaceRange(420.0, 450.0),
        mode = RunMode.PHONE,
        heartRateBasis = null,
    )

    @Test
    fun `기록 도전 기본 회차에서 기록 유지를 거쳐 인터벌을 고르면 구성이 생기고 기록 도전으로 돌아가면 없다`() {
        // 005 시작 화면에서 종류를 바꿀 때마다 그때 고른 종류로 build를 다시 부른다.
        val results =
            listOf(RunKind.CHALLENGE, RunKind.MAINTENANCE, RunKind.INTERVAL, RunKind.CHALLENGE)
                .map { IntervalPlanner.build(input(it, IntervalSource.USER_SELECTED)) }

        assertEquals(notInterval, results[0].errorOrNull())
        assertEquals(notInterval, results[1].errorOrNull())
        assertEquals(IntervalSource.USER_SELECTED, results[2].getOrNull()?.source)
        assertEquals(6, results[2].getOrNull()?.repetitions)
        assertNull(results[3].getOrNull())
        assertEquals(notInterval, results[3].errorOrNull())
    }

    @Test
    fun `인터벌 예정 회차라도 기록 도전을 고르면 구성이 없다`() {
        assertEquals(IntervalSource.PLACEMENT, IntervalPlanner.build(input(RunKind.INTERVAL, IntervalSource.PLACEMENT)).getOrNull()?.source)
        assertEquals(notInterval, IntervalPlanner.build(input(RunKind.CHALLENGE, IntervalSource.PLACEMENT)).errorOrNull())
    }

    @Test
    fun `출처가 달라도 같은 종류면 판단이 같다`() {
        RunKind.entries.forEach { kind ->
            val placement = IntervalPlanner.build(input(kind, IntervalSource.PLACEMENT))
            val selected = IntervalPlanner.build(input(kind, IntervalSource.USER_SELECTED))

            assertEquals(placement.errorOrNull(), selected.errorOrNull(), kind.name)
            assertEquals(placement.getOrNull()?.segments, selected.getOrNull()?.segments, kind.name)
        }
    }
}
