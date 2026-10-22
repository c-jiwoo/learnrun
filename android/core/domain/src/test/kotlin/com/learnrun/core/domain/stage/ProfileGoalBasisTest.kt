package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class ProfileGoalBasisTest {
    private val predecessor = Id(UUID(0, 1))
    private val user = Id(UUID(0, 2))

    @Test
    fun `canonical identity ignores irrelevant fields but includes each typed value and null`() {
        val original = AppliedProfileGoal.from(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1200000))
        val extra = AppliedProfileGoal.from(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1200000, distanceMeters = 3000.0), 5000.0)
        val change = LadderIds.profileChangeId(predecessor, original)
        assertEquals(change, LadderIds.profileChangeId(predecessor, extra))
        val alternatives =
            listOf(
                AppliedProfileGoal.from(Axis.DURATION, null),
                AppliedProfileGoal.from(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1200001)),
                AppliedProfileGoal.from(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 3000.0)),
                AppliedProfileGoal.from(Axis.RECORD, Goal(Axis.RECORD, distanceMeters = 5000.0)),
                AppliedProfileGoal.from(Axis.RECORD, Goal(Axis.RECORD, distanceMeters = 5000.0, targetTimeMs = 1800000)),
                AppliedProfileGoal.from(Axis.RECORD, null, 3000.0),
                AppliedProfileGoal.from(Axis.RECORD, null, 5000.0),
            )
        val ids = alternatives.map { LadderIds.profileChangeId(predecessor, it) }
        assertEquals(ids.size, ids.toSet().size)
        assertFalse(change in ids)
        assertEquals(5, change.value.version())
        assertEquals(2, change.value.variant())
    }

    @Test
    fun `returning to an earlier goal has a new predecessor and a new identity`() {
        val a = AppliedProfileGoal.from(Axis.DURATION, null)
        val b = AppliedProfileGoal.from(Axis.DISTANCE, null)
        val firstChange = LadderIds.profileChangeId(predecessor, b)
        val nextLadder = LadderIds.create(user, firstChange)
        assertNotEquals(LadderIds.profileChangeId(predecessor, a), LadderIds.profileChangeId(nextLadder, a))
        repeat(3) { assertEquals(firstChange, LadderIds.profileChangeId(predecessor, b)) }
    }

    @Test
    fun `calculator uses direct change basis and keeps snapshot distinct from stage goal`() {
        val profile = AppliedProfileGoal.from(Axis.DURATION, Goal(Axis.DURATION, durationMs = 3600000))
        val change = LadderIds.profileChangeId(predecessor, profile)
        val basis = LadderBasis(user, basisRunId = Id(UUID(0, 3)), profileChangeId = change)
        val clock =
            object : Clock {
                override fun now(): Instant = Instant.parse("2026-10-19T00:00:00Z")

                override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
            }
        val ladder =
            LadderCalculator().create(
                LadderSource.GOAL_CHANGE,
                Axis.DURATION,
                null,
                Goal(Axis.DURATION, durationMs = 1200000),
                PaceRange(345.0, 375.0),
                9,
                basis,
                clock,
                profile,
            )
        assertEquals(LadderIds.create(user, change), ladder.id)
        assertEquals(change, ladder.profileChangeId)
        assertNull(ladder.goalChangeReservationId)
        assertEquals(profile, ladder.appliedProfileGoal)
        assertNotEquals(profile.goal, ladder.firstStageGoal)
        assertTrue(ladder.validate() is DomainResult.Success)
        assertNull(ladder.copy(appliedProfileGoal = null).appliedProfileGoal)
    }
}
