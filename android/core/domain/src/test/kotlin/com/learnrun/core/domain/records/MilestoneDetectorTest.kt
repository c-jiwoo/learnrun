package com.learnrun.core.domain.records

import com.learnrun.core.fixtures.records.RecordsScenario
import com.learnrun.core.fixtures.records.RecordsScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MilestoneDetectorTest {
    @Test fun `MILESTONE_ONCE matches the existing forty to forty three km fixture`() {
        val fixture = RecordsScenarios.generate(RecordsScenario.MILESTONE_ONCE)
        val expected = fixture.milestones.single()
        val after = fixture.foundation.runs.sumOf { it.tracking.distanceMeters }
        val before =
            after -
                fixture.foundation.runs
                    .last()
                    .tracking.distanceMeters
        assertEquals(listOf(expected.targetKey), MilestoneDetector.detect(before, after, ComparisonTargetCatalog, emptySet()))
        assertTrue(MilestoneDetector.detect(before, after, ComparisonTargetCatalog, setOf(expected.targetKey)).isEmpty())
    }

    @Test fun `crossing includes arrival at a target and excludes an already reached target`() {
        assertEquals(listOf("EIFFEL_TOWER"), MilestoneDetector.detect(0.0, 330.0, ComparisonTargetCatalog, emptySet()))
        assertTrue(MilestoneDetector.detect(330.0, 559.0, ComparisonTargetCatalog, emptySet()).isEmpty())
        assertTrue(MilestoneDetector.detect(330.0, 330.0, ComparisonTargetCatalog, emptySet()).isEmpty())
    }

    @Test fun `one run can cross multiple targets without changing the existing set`() {
        val existing = mutableSetOf("EIFFEL_TOWER")
        assertEquals(
            listOf("LOTTE_WORLD_TOWER", "HALLASAN"),
            MilestoneDetector.detect(0.0, 1_950.0, ComparisonTargetCatalog, existing),
        )
        assertEquals(setOf("EIFFEL_TOWER"), existing)
    }
}
