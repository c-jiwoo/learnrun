package com.learnrun.core.data.network.dto

import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.stage.LadderReplacementHistory
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

class ProfileGoalHistoryWireTest {
    private val id = Id(UUID.randomUUID())
    private val at = Instant.parse("2026-10-19T00:00:00Z")
    private val legacy =
        LadderReplacementHistory(
            id,
            id,
            id,
            id,
            LadderReplacementReason.GOAL_CHANGE,
            null,
            id,
            at,
            at,
            LocalDate.parse("2026-10-19"),
            8,
            9,
            Axis.DURATION,
            Goal(Axis.DURATION, durationMs = 1200000),
        )

    @Test
    fun oldWireOmitsOptionalFieldAndDecodesWithNullDefault() {
        val encoded = NetworkJson.json.encodeToString(legacy.toDto())
        assertFalse(encoded.contains("profileChangeId"))
        val decoded = NetworkJson.json.decodeFromString<LadderHistoryDto>(encoded)
        assertEquals(legacy, decode(decoded).getOrNull())
    }

    @Test
    fun newWirePreservesProfileChangeIdAndRejectsAmbiguousBasis() {
        val direct = legacy.copy(goalChangeReservationId = null, referenceRunId = id, profileChangeId = id)
        val encoded = NetworkJson.json.encodeToString(direct.toDto())
        assertTrue(encoded.contains("profileChangeId"))
        val dto = NetworkJson.json.decodeFromString<LadderHistoryDto>(encoded)
        assertEquals(direct, decode(dto).getOrNull())
        assertTrue(decode(dto.copy(goalChangeReservationId = id.value)) is DomainResult.Failure)
        assertTrue(decode(dto.copy(profileChangeId = null)) is DomainResult.Failure)
        assertTrue(decode(dto.copy(referenceRunId = null)) is DomainResult.Failure)
    }

    private fun decode(dto: LadderHistoryDto): DomainResult<LadderReplacementHistory> = decodeWire { ladderHistory(dto, id) }
}
