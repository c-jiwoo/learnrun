package com.learnrun.feature.stage.usecase

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.LowerStageSuggestionMarker
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.util.UUID

class MarkLowerStageSuggestedTest {
    private val plan =
        TodayRunPlan(
            version = 55,
            readiness = StageReadiness.READY,
            ladderId = Id(UUID(0, 55)),
            currentStageNumber = 6,
            weekStart = LocalDate.of(2026, 10, 19),
            lowerStageSuggestion = true,
        )
    private val calls = mutableListOf<Triple<Id, Int, LocalDate>>()
    private var result: DomainResult<Unit> = DomainResult.Success(Unit)
    private val marker =
        object : LowerStageSuggestionMarker {
            override suspend fun markShown(
                ladderId: Id,
                currentStageNumber: Int,
                weekStart: LocalDate,
            ): DomainResult<Unit> {
                calls += Triple(ladderId, currentStageNumber, weekStart)
                return result
            }
        }

    @Test
    fun `생성만으로 기록하지 않고 표시한 계획의 불변 식별자를 전달한다`() =
        runTest {
            val mark = MarkLowerStageSuggested(marker)
            assertEquals(emptyList<Triple<Id, Int, LocalDate>>(), calls)
            assertEquals(DomainResult.Success(Unit), mark(plan))
            assertEquals(listOf(Triple(plan.ladderId, plan.currentStageNumber, plan.weekStart)), calls)
        }

    @Test
    fun `잠금 상태와 제안 없음과 불완전한 식별자는 저장하지 않는다`() =
        runTest {
            val mark = MarkLowerStageSuggested(marker)
            val invalid =
                StageReadiness.entries.filter { it != StageReadiness.READY }.map { plan.copy(readiness = it) } +
                    listOf(
                        plan.copy(lowerStageSuggestion = false),
                        plan.copy(ladderId = null),
                        plan.copy(currentStageNumber = null),
                        plan.copy(weekStart = null),
                    )
            invalid.forEach { assertEquals(DomainResult.Success(Unit), mark(it)) }
            assertEquals(emptyList<Triple<Id, Int, LocalDate>>(), calls)
        }

    @Test
    fun `저장 실패와 취소는 호출자에게 전달한다`() =
        runTest {
            result = DomainResult.Failure(DomainError.Unavailable())
            assertSame(result, MarkLowerStageSuggested(marker)(plan))
            val cancellation = CancellationException("cancel mark")
            val cancelling =
                object : LowerStageSuggestionMarker {
                    override suspend fun markShown(
                        ladderId: Id,
                        currentStageNumber: Int,
                        weekStart: LocalDate,
                    ): DomainResult<Unit> = throw cancellation
                }
            try {
                MarkLowerStageSuggested(cancelling)(plan)
                error("취소가 전파되어야 한다")
            } catch (actual: CancellationException) {
                assertSame(cancellation, actual)
            }
        }
}
