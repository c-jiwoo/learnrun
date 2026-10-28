package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.network.dto.GoalDto
import com.learnrun.core.data.network.dto.PaceRangeDto
import com.learnrun.core.domain.model.Id
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

internal object StageRemoteFixtures {
    val user = Id(UUID.fromString("00000000-0000-4000-8000-000000000001"))
    val now: Instant = Instant.parse("2026-10-27T00:00:00Z")
    val week: LocalDate = LocalDate.parse("2026-10-26")

    fun ladder(axis: String = "DURATION"): StageLadderCreateDto =
        StageLadderCreateDto(
            UUID.randomUUID(),
            axis,
            if (axis == "RECORD") 5000.0 else null,
            "FIRST_ASSESSMENT",
            UUID.randomUUID(),
            null,
            null,
            UUID.randomUUID(),
            1,
            when (axis) {
                "DURATION" -> GoalDto(axis, durationMs = 1200000)
                "DISTANCE" -> GoalDto(axis, distanceMeters = 3000.0)
                else -> GoalDto(axis, distanceMeters = 5000.0, targetTimeMs = 1920000)
            },
            PaceRangeDto(360.0, 390.0),
            30,
            "stage-1.0.0",
            now,
            now,
        )

    fun guide(ids: List<UUID> = emptyList()): WeeklyRunGuideUpsertDto =
        WeeklyRunGuideUpsertDto(
            week,
            "Asia/Seoul",
            3,
            "DURATION",
            listOf("MAINTENANCE", "MAINTENANCE", "CHALLENGE"),
            ids,
            null,
        )
}
