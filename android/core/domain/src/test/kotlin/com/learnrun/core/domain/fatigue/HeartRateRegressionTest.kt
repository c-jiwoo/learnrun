package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.fatigue.finalize.FatigueFinalCalculator
import com.learnrun.core.domain.fatigue.input.LiveFrameAssembler
import com.learnrun.core.domain.fatigue.input.RecordFrameSource
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import com.learnrun.core.fixtures.fatigue.FatigueScenarios
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

class HeartRateRegressionTest {
    @Test
    fun trustedGapClosesPreviousOverloadDespiteUntrustedArrivals() {
        val scenario = FatigueScenarios.highHeartRate()
        val engine = FatigueEngine(scenario.context(), SeededIdGenerator(1))
        val cutoff = scenario.run.startedAt.plusSeconds(13 * 60)
        val frames = RecordFrameSource.frames(scenario.run)
        frames.filter { !it.at.isAfter(cutoff) }.forEach(engine::step)
        val original = engine.signals.single { it.kind == FatigueSignalKind.OVERLOAD && it.endedAt == null }
        val result =
            frames
                .filter { it.at.isAfter(cutoff) && !it.at.isAfter(cutoff.plusSeconds(35)) }
                .map { engine.step(it.copy(heartRate = it.heartRate.map { hr -> hr.copy(trusted = false) })) }
                .last()
        assertTrue(result.active.none { it.id == original.id })
        assertNotNull(engine.signals.single { it.id == original.id }.endedAt)
    }

    @Test
    fun untrustedSafetySignalRemainsStableAfterTrustedOverloadIsClosed() {
        val scenario = FatigueScenarios.highHeartRate()
        val engine = FatigueEngine(scenario.context(), SeededIdGenerator(2))
        val cutoff = scenario.run.startedAt.plusSeconds(13 * 60)
        val frames = RecordFrameSource.frames(scenario.run)
        frames.filter { !it.at.isAfter(cutoff) }.forEach(engine::step)
        val updates =
            frames
                .filter { it.at.isAfter(cutoff) && !it.at.isAfter(cutoff.plusSeconds(120)) }
                .map { engine.step(it.copy(heartRate = it.heartRate.map { hr -> hr.copy(trusted = false) })) }
        val safety =
            updates
                .filter { !it.at.isBefore(cutoff.plusSeconds(95)) }
                .map { it.active.single { signal -> signal.kind == FatigueSignalKind.OVERLOAD } }
        assertTrue(safety.isNotEmpty())
        assertEquals(1, safety.map { it.id }.distinct().size)
        assertEquals(1.0, safety.last().evidence.getValue("stopAdvice"))
        assertEquals(0.0, safety.last().evidence.getValue("overloadMs"))
    }

    @Test
    fun untrustedSafetyClosesWhenAllHeartRateInputStops() {
        val scenario = FatigueScenarios.highHeartRate()
        val engine = FatigueEngine(scenario.context(), SeededIdGenerator(3))
        val cutoff = scenario.run.startedAt.plusSeconds(13 * 60)
        val lastInput = cutoff.plusSeconds(120)
        val frames = RecordFrameSource.frames(scenario.run)
        frames.filter { !it.at.isAfter(cutoff) }.forEach(engine::step)
        frames
            .filter { it.at.isAfter(cutoff) && !it.at.isAfter(lastInput) }
            .forEach { engine.step(it.copy(heartRate = it.heartRate.map { hr -> hr.copy(trusted = false) })) }
        val safety = engine.signals.single { it.kind == FatigueSignalKind.OVERLOAD && it.endedAt == null }
        val updates =
            frames
                .filter { it.at.isAfter(lastInput) && !it.at.isAfter(lastInput.plusSeconds(35)) }
                .map { engine.step(it.copy(heartRate = emptyList())) }
        assertTrue(updates.last().active.none { it.id == safety.id })
        assertNotNull(engine.signals.single { it.id == safety.id }.endedAt)
    }

    @Test
    fun delayedMeasurementIsEmittedExactlyOnce() {
        val scenario = FatigueScenarios.steady()
        val start = scenario.run.startedAt
        val assembler = LiveFrameAssembler()
        val frames =
            RecordFrameSource.samples(scenario.run).take(15).mapIndexedNotNull { index, sample ->
                assembler.add(
                    sample.copy(
                        heartRateBpm = if (index >= 6) 180 else null,
                        heartRateAt = if (index >= 6) start.plusSeconds(1) else null,
                    ),
                )
            }
        assertEquals(3, frames.size)
        assertEquals(listOf(start.plusSeconds(1)), frames.flatMap { it.heartRate }.map { it.at })
    }

    @Test
    fun delayedReadingUsesMeasurementMinuteAcrossBoundary() {
        val base = FatigueScenarios.steady()
        val start = base.run.startedAt
        val assembler = LiveFrameAssembler()
        val metrics =
            com.learnrun.core.domain.fatigue.window
                .MinuteMetricWindows()
        val windows =
            RecordFrameSource
                .samples(base.run)
                .take(100)
                .mapIndexedNotNull { index, sample ->
                    assembler.add(
                        sample.copy(
                            heartRateBpm = if (index == 64) 180 else null,
                            heartRateAt = if (index == 64) start.plusSeconds(59) else null,
                        ),
                    )
                }.flatMap { metrics.add(it) } + metrics.flush()
        assertEquals(1, windows.first().heartRateSampleCount)
        assertEquals(180.0, windows.first().heartRateBpm)
        assertTrue(windows.drop(1).all { it.heartRateSampleCount == 0 })
    }

    @Test
    fun noValidFirstHalfRetainsOverloadOnly() = missingHalf(first = true)

    @Test
    fun noValidSecondHalfRetainsOverloadOnly() = missingHalf(first = false)

    private fun missingHalf(first: Boolean) {
        val base = FatigueScenarios.build("MISSING_HALF") { phase(20.0, 360.0, 172.0, 180) }
        val half = base.run.startedAt.plusSeconds(600)
        val run =
            base.run.copy(
                tracking =
                    base.run.tracking.copy(
                        heartRateSamples =
                            base.run.tracking.heartRateSamples!!.filter {
                                if (first) it.at.isAfter(half) else !it.at.isAfter(half)
                            },
                    ),
            )
        val result = FatigueFinalCalculator.calculate(run, emptyList(), base.context(), FatigueScenarios.CLOCK_AT)
        assertTrue(result.evaluation.evaluated)
        assertNull(result.evaluation.decouplingPct)
        assertNull(result.evaluation.driftDetected)
        assertEquals(600_000L, result.evaluation.overloadTotalMs)
    }

    @Test
    fun windowStraddlingHalfIsWeightedByOverlap() {
        val base = FatigueScenarios.build("STRADDLING_HALF") { phase(23.0, 360.0, 172.0, 140) }
        val run =
            base.run.copy(
                tracking =
                    base.run.tracking.copy(
                        heartRateSamples =
                            base.run.tracking.heartRateSamples!!.map {
                                val seconds = Duration.between(base.run.startedAt, it.at).seconds
                                it.copy(
                                    bpm =
                                        when {
                                            seconds <= 660 -> 140
                                            seconds <= 720 -> 170
                                            else -> 154
                                        },
                                )
                            },
                    ),
            )
        val result = FatigueFinalCalculator.calculate(run, emptyList(), base.context(), FatigueScenarios.CLOCK_AT)
        // Half is 11:30. The first minute has no complete GAP; the 11:00-12:00 window contributes 30s to each half.
        val firstHr = (140 * 10.0 + 170 * 0.5) / 10.5
        val secondHr = (170 * 0.5 + 154 * 11.0) / 11.5
        val expected = (secondHr / firstHr - 1) * 100
        assertNotNull(result.evaluation.decouplingPct)
        assertEquals(expected, result.evaluation.decouplingPct!!, 0.05)
        assertEquals(true, result.evaluation.driftDetected)
    }
}
