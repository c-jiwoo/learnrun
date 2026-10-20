package com.learnrun.core.domain.model.stage

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

class LadderReplacementHistoryTest {
    @Test
    fun `체중 목표는 프로필에 남겨도 사다리 교체 이력의 새 축으로 저장하지 않는다`() {
        val history =
            LadderReplacementHistory(
                id = id("00100000-0000-4000-8000-000000000001"),
                userId = id("00100000-0000-4000-8000-000000000002"),
                previousLadderId = id("00100000-0000-4000-8000-000000000003"),
                newLadderId = id("00100000-0000-4000-8000-000000000004"),
                reason = LadderReplacementReason.REASSESSMENT,
                referenceRunId = id("00100000-0000-4000-8000-000000000005"),
                goalChangeReservationId = null,
                selectedAt = Instant.parse("2026-10-19T00:00:00Z"),
                appliedAt = Instant.parse("2026-10-19T01:00:00Z"),
                appliedWeek = LocalDate.parse("2026-10-19"),
                previousLastStageNumber = 3,
                newStartStageNumber = 4,
                newAxis = Axis.DISTANCE,
                newGoal = Goal(Axis.DISTANCE, distanceMeters = 3000.0),
            )

        assertInstanceOf(DomainResult.Success::class.java, history.validate())
        val invalid = history.copy(newAxis = Axis.WEIGHT, newGoal = Goal(Axis.WEIGHT, targetWeightKg = 63.0))
        assertEquals(
            ValidationCodes.NOT_ALLOWED,
            (invalid.validate().errorOrNull() as DomainError.Validation).code,
        )
    }

    private fun id(value: String) = Id.parse(value).getOrNull()!!
}
