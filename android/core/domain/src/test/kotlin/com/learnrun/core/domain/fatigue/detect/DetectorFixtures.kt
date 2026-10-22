package com.learnrun.core.domain.fatigue.detect

import com.learnrun.core.domain.fatigue.CheckInSummary
import com.learnrun.core.domain.fatigue.EngineTick
import com.learnrun.core.domain.fatigue.FatigueContext
import com.learnrun.core.domain.fatigue.MinuteMetric
import com.learnrun.core.domain.fatigue.baseline.Baseline
import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import java.time.Instant
import java.util.UUID

// detector 단위 테스트에서 같이 쓰는 1분 창·기준·맥락.
internal object DetectorFixtures {
    private val start = Instant.parse("2026-10-20T06:00:00Z")

    fun window(
        minute: Int,
        pace: Double?,
        cadence: Double? = 172.0,
        gap: Boolean = true,
    ) = MinuteMetric(
        startMovingMs = minute * 60_000L,
        endMovingMs = (minute + 1) * 60_000L,
        startedAt = start.plusSeconds(minute * 60L),
        endedAt = start.plusSeconds((minute + 1) * 60L),
        paceSecPerKm = pace,
        gapPaceSecPerKm = if (gap) pace else null,
        cadenceSpm = cadence,
        heartRateBpm = null,
        heartRateSampleCount = 0,
    )

    fun baseline(
        pace: Double = 360.0,
        cadence: Double? = 172.0,
        range: Double = 10.0,
        gap: Boolean = true,
    ) = Baseline(cadenceSpm = cadence, paceSecPerKm = pace, paceRangeSecPerKm = range, gapAvailable = gap, windowCount = 5)

    fun context(sensitive: Boolean = false) =
        FatigueContext(
            runId = Id(UUID.fromString("00000000-0000-4000-8000-000000000001")),
            runKind = RunKind.MAINTENANCE,
            mode = RunMode.PHONE,
            startedAt = start,
            experience = Experience.CURRENT,
            birthYear = null,
            checkIn = if (sensitive) CheckInSummary(pain = true, fatigue = 2) else null,
            previousPerceivedExertion = null,
            previousStagePassed = null,
        )

    fun tick(
        windows: List<MinuteMetric>,
        baseline: Baseline = baseline(),
        sensitive: Boolean = false,
    ) = EngineTick(windows.last(), windows, baseline, context(sensitive))
}
