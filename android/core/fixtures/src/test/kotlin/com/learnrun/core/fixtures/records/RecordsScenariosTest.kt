package com.learnrun.core.fixtures.records

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.records.WeightRecordSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

class RecordsScenariosTest {
    @Test
    fun `seed and owner change generated identifiers without changing the clock`() {
        val original = RecordsScenarios.generate(RecordsScenario.LIST_ORDER)
        val otherSeed = RecordsScenarios.generate(RecordsScenario.LIST_ORDER, seed = RecordsScenarios.SEED + 1)
        val otherOwner = RecordsScenarios.generate(RecordsScenario.LIST_ORDER, owner = RecordsScenarios.OTHER_OWNER)
        assertNotEquals(original.foundation.runs.map { it.id }, otherSeed.foundation.runs.map { it.id })
        assertNotEquals(original.foundation.runs.map { it.id }, otherOwner.foundation.runs.map { it.id })
        assertEquals(original.foundation.generatedAt, otherSeed.foundation.generatedAt)
        assertEquals(original.foundation.generatedAt, otherOwner.foundation.generatedAt)
    }

    @Test
    fun `all fixtures are deterministic valid and refer to their own runs`() {
        RecordsScenario.entries.forEach { scenario ->
            val first = RecordsScenarios.generate(scenario)
            assertEquals(first, RecordsScenarios.generate(scenario), scenario.name)
            assertEquals(Instant.parse("2026-10-23T12:00:00Z"), first.foundation.generatedAt)
            assertTrue(first.foundation.validate() is DomainResult.Success, "$scenario: ${first.foundation.validate()}")
            assertTrue(first.otherUser.validate() is DomainResult.Success, scenario.name)
            assertNotEquals(first.foundation.owner, first.otherUser.owner)
            val runIds =
                first.foundation.runs
                    .map { it.id }
                    .toSet()
            assertTrue(first.cards.all { it.runId in runIds && it.userId == first.foundation.owner })
            assertTrue(first.cards.all { it.validate() is DomainResult.Success })
            assertTrue(first.milestones.all { it.runId in runIds && it.userId == first.foundation.owner })
        }
    }

    @Test
    fun `LIST_ORDER has exactly five stored dates and DETAIL_EQUALS preserves source values`() {
        val list = RecordsScenarios.generate(RecordsScenario.LIST_ORDER).foundation.runs
        assertEquals(listOf(15, 17, 19, 21, 23), list.map { it.start.localDate.dayOfMonth }.sorted())
        val run =
            RecordsScenarios
                .generate(RecordsScenario.DETAIL_EQUALS)
                .foundation.runs
                .single()
        assertEquals(5_000.0, run.tracking.distanceMeters)
        assertEquals(1_800_000L, run.tracking.movingMs)
        assertEquals(5_400L, run.tracking.stepCount)
        assertEquals(5, run.tracking.splits.size)
        assertEquals(320.0, run.report!!.calories!!.caloriesKcal)
    }

    @Test
    fun `AGG_PACE and CADENCE_WEIGHTED contain hand calculated inputs`() {
        val pace = RecordsScenarios.generate(RecordsScenario.AGG_PACE).foundation.runs
        assertEquals(460.0, pace.sumOf { it.tracking.movingMs }.toDouble() / pace.sumOf { it.tracking.distanceMeters })
        val cadence = RecordsScenarios.generate(RecordsScenario.CADENCE_WEIGHTED).cadenceSummaries
        assertEquals(1_800_000L, cadence.sumOf { it.validMs })
        assertEquals(173.333333, cadence.sumOf { it.avgSpm * it.validMs } / cadence.sumOf { it.validMs }, 0.000001)
        assertEquals(
            3,
            RecordsScenarios
                .generate(RecordsScenario.CADENCE_WEIGHTED)
                .foundation.runs.size,
        )
    }

    @Test
    fun `WEEK_4_OF_3 uses recognized IDs without counting assessment or another user`() =
        runTest {
            val fixture = RecordsScenarios.generate(RecordsScenario.WEEK_4_OF_3)
            val guide =
                fixture
                    .dependencies()
                    .weekly
                    .observeWeeklyGuide(LocalDate.of(2026, 10, 23))
                    .first()!!
            assertEquals(4, guide.completedRuns)
            assertEquals(3, guide.weeklyFrequency)
            assertEquals(5, fixture.foundation.runs.count { it.start.belongingWeek == RecordsScenarios.WEEK_START })
            assertEquals(
                fixture.foundation.runs
                    .filter { it.judgement.stageRunRecognized == true }
                    .map { it.id }
                    .toSet(),
                guide.recognizedRunIds,
            )
            assertTrue(fixture.foundation.runs.any { it.kind == RunKind.ASSESSMENT })
            assertTrue(fixture.otherUser.runs.none { it.id in guide.recognizedRunIds })
        }

    @Test
    fun `ALBUM_17 covers two months and multiple runs on one day`() {
        val runs = RecordsScenarios.generate(RecordsScenario.ALBUM_17).foundation.runs
        assertEquals(
            17,
            runs
                .map { it.start.localDate }
                .filter { it.monthValue == 10 }
                .distinct()
                .size,
        )
        assertEquals(1, runs.count { it.start.localDate.monthValue == 9 })
        assertEquals(2, runs.count { it.start.localDate == LocalDate.of(2026, 10, 21) })
    }

    @Test
    fun `WEIGHT_SAME_DAY keeps both sources and measured times`() {
        val weights = RecordsScenarios.generate(RecordsScenario.WEIGHT_SAME_DAY).weights
        assertEquals(2, weights.size)
        assertEquals(1, weights.map { it.localDate }.distinct().size)
        assertEquals(70.5, weights.single { it.source == WeightRecordSource.MANUAL }.weightKg)
        assertEquals(70.1, weights.single { it.source == WeightRecordSource.HEALTH_CONNECT }.weightKg)
    }

    @Test
    fun `DURATION_CONTINUOUS and SUNDAY_WATCH_LATE retain historical facts`() {
        val duration =
            RecordsScenarios
                .generate(RecordsScenario.DURATION_CONTINUOUS)
                .foundation.runs
                .single()
        assertEquals(1_200_000L, duration.tracking.movingMs)
        assertEquals(1_500_000L, duration.tracking.elapsedMs)
        assertEquals(600_000L, duration.tracking.maxContinuousMovingMs)
        assertEquals(false, duration.tracking.durationGoalAchieved)
        val late =
            RecordsScenarios
                .generate(RecordsScenario.SUNDAY_WATCH_LATE)
                .foundation.runs
                .single()
        assertEquals(LocalDate.of(2026, 10, 18), late.start.localDate)
        assertEquals(LocalDate.of(2026, 10, 12), late.start.belongingWeek)
    }
}
