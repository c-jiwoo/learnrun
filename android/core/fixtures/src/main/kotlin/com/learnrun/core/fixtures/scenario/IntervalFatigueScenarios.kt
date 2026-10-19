package com.learnrun.core.fixtures.scenario

import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.HrLimitSource
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.Interval
import com.learnrun.core.domain.model.run.IntervalAdjustment
import com.learnrun.core.domain.model.run.IntervalAdjustmentReason
import com.learnrun.core.domain.model.run.IntervalExcludedReason
import com.learnrun.core.domain.model.run.IntervalKind
import com.learnrun.core.domain.model.run.IntervalSource
import com.learnrun.core.domain.model.run.IntervalSummary
import com.learnrun.core.domain.model.run.IntervalVariant
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.SensitiveReason
import com.learnrun.core.domain.model.run.VoiceLog
import com.learnrun.core.fixtures.GapKind
import com.learnrun.core.fixtures.HeartRateSpec
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleFactory
import com.learnrun.core.fixtures.SampleTrack
import com.learnrun.core.fixtures.SampleVersions
import com.learnrun.core.fixtures.TimelineGap
import com.learnrun.core.fixtures.TrackSpec
import com.learnrun.core.fixtures.round1
import com.learnrun.core.fixtures.round2
import com.learnrun.core.fixtures.stageBundle
import java.time.Instant

/** 007·008·009·010이 읽는 인터벌·피로·고심박 표본. 수치는 표본 값이며 007·008 판정 규칙이 아니다. */
internal object IntervalFatigueScenarios {
    private const val WARMUP_MS = 300_000L
    private const val FAST_MS = 60_000L
    private const val RECOVERY_MS = 120_000L
    private const val COOLDOWN_MS = 300_000L
    private const val REPEATS = 4

    // 기본 안전 문구(coach-rules.json safeStopPhrase)와 속도 조절 문구.
    private const val SAFE_STOP = "멈추고 쉬어요"
    private const val EASE_UP = "속도를 조금 줄여요"

    fun interval(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val plan =
            buildList {
                add(IntervalKind.WARMUP to WARMUP_MS)
                repeat(REPEATS) {
                    add(IntervalKind.FAST to FAST_MS)
                    add(IntervalKind.RECOVERY to RECOVERY_MS)
                }
                add(IntervalKind.COOLDOWN to COOLDOWN_MS)
            }
        val plannedTotal = plan.sumOf { it.second }
        val pace = f.vary(390.0)
        // 두 번째 회복 구간 중간에 멈춰 판정에서 뺀다.
        val stopAt = WARMUP_MS + FAST_MS + RECOVERY_MS + FAST_MS + 60_000
        val draft =
            f.stageRun(
                setup,
                RunKind.INTERVAL,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(2), 7),
                    distanceMeters = round1(plannedTotal / pace),
                    paceSecPerKm = pace,
                    gaps = listOf(TimelineGap(atMovingMs = stopAt, durationMs = 40_000, kind = GapKind.STOPPED)),
                    heartRate = HeartRateSpec(startBpm = 120, peakBpm = 178, source = HeartRateSource.WATCH_LIVE),
                ),
                mode = RunMode.PHONE_WATCH,
                improvement = ImprovementKind.FAST,
            )
        val track = draft.track
        val fastPace = PaceRange(330.0, 360.0)
        val adjustedPace = PaceRange(345.0, 375.0)
        val recoveryPace = PaceRange(450.0, 510.0)
        val adjustedIndex = plan.indexOfLast { it.first == IntervalKind.FAST }

        // 세 번째 빠른 구간 끝에서 과강도 신호가 나 마지막 빠른 구간 목표를 늦춘다.
        val signalStartMoving = WARMUP_MS + (FAST_MS + RECOVERY_MS) * 2 + FAST_MS - 20_000
        val signal =
            signal(
                f,
                track,
                FatigueSignalKind.OVERLOAD,
                signalStartMoving,
                60_000,
                listOf("HR_OVER_LIMIT"),
                mapOf("heartRateBpm" to 181.0),
            )
        val adjustment =
            IntervalAdjustment(signal.startedAt, IntervalAdjustmentReason.OVERLOAD, signal.id, adjustedIndex, fastPace, adjustedPace)

        var cursor = 0L
        val intervals =
            plan.mapIndexed { index, (kind, planned) ->
                val start = cursor
                val end = if (index == plan.lastIndex) track.movingMs else minOf(cursor + planned, track.movingMs)
                cursor = end
                val excluded = stopAt in start until end
                val target =
                    when (kind) {
                        IntervalKind.FAST -> if (index == adjustedIndex) adjustedPace else fastPace
                        IntervalKind.RECOVERY -> recoveryPace
                        else -> null
                    }
                Interval(
                    index = index,
                    kind = kind,
                    plannedMs = planned,
                    targetPace = target,
                    targetHeartRateMin = null,
                    targetHeartRateMax = null,
                    adjusted = index == adjustedIndex,
                    originalTargetPace = if (index == adjustedIndex) fastPace else null,
                    startedAt = track.wall(start),
                    endedAt = track.wall(end),
                    movingMs = end - start,
                    averagePaceSecPerKm =
                        when (kind) {
                            IntervalKind.FAST -> f.vary(350.0)
                            IntervalKind.RECOVERY -> f.vary(480.0)
                            else -> f.vary(430.0)
                        },
                    inRangeTimeRatio = if (target == null) null else round2(0.7 + f.random.nextDouble() * 0.25),
                    inHeartRateRangeRatio = null,
                    excluded = excluded,
                    excludedReason = if (excluded) IntervalExcludedReason.STOPPED_EXCLUDED else null,
                )
            }
        val tracking = draft.run.tracking
        val summary =
            IntervalSummary(
                variant = IntervalVariant.DEFAULT,
                source = IntervalSource.PLACEMENT,
                stageTargetPace = setup.state.targetPace,
                maxHeartRate = 185,
                maxHeartRateEstimated = true,
                plannedWorkSegments = REPEATS,
                finishedWorkSegments = REPEATS,
                completed = tracking.completed,
                fastAverageRatio = round2(0.78 + f.random.nextDouble() * 0.1),
                recoveryAverageRatio = round2(0.72 + f.random.nextDouble() * 0.1),
                judgeable = true,
                passed = true,
                adjustmentCount = 1,
                adjustments = listOf(adjustment),
                finishSuggestedAt = null,
                ruleVersion = SampleVersions.INTERVAL,
            )
        val run =
            draft.run.copy(
                tracking =
                    tracking.copy(
                        intervals = intervals,
                        intervalSummary = summary,
                        fatigueSignals = listOf(signal),
                        voiceLogs = listOf(voice(signal.startedAt.plusSeconds(5), "sample.interval.ease", EASE_UP, signal)),
                        fatigueEvaluation =
                            evaluation(track).copy(
                                hrLimitBpm = 185,
                                hrLimitSource = HrLimitSource.BIRTH_YEAR,
                                decouplingPct = 3.1,
                                driftDetected = false,
                                overloadTotalMs = 60_000,
                            ),
                    ),
            )
        return f.stageBundle(setup, listOf(run))
    }

    fun fatigue(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val startedAt = f.at(f.lastMonday.plusDays(3), 7)
        val draft =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(startedAt = startedAt, distanceMeters = f.vary(3_300.0, 0.02), paceSecPerKm = f.vary(430.0)),
                improvement = ImprovementKind.FATIGUE,
            )
        val track = draft.track
        val signal =
            signal(
                f,
                track,
                FatigueSignalKind.FATIGUE,
                startMoving = 1_000_000,
                durationMs = 120_000,
                causes = listOf("PACE_DROP", "CADENCE_DROP"),
                evidence = mapOf("paceDropPct" to 8.5, "cadenceDropPct" to 4.0),
                sensitive = true,
            )
        val run =
            draft.run.copy(
                checkIn = f.checkIn(draft.run.id, startedAt, fatigue = 4),
                tracking =
                    draft.run.tracking.copy(
                        fatigueSignals = listOf(signal),
                        voiceLogs = listOf(voice(signal.startedAt.plusSeconds(3), "sample.fatigue.ease", EASE_UP, signal)),
                        fatigueEvaluation =
                            evaluation(
                                track,
                            ).copy(sensitive = true, sensitiveReasons = setOf(SensitiveReason.CHECKIN_FATIGUE)),
                    ),
            )
        return f.stageBundle(setup, listOf(run))
    }

    fun highHeartRate(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val restAt = 1_000_000L
        val draft =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(4), 19),
                    distanceMeters = f.vary(3_300.0, 0.02),
                    paceSecPerKm = f.vary(410.0),
                    gaps = listOf(TimelineGap(atMovingMs = restAt, durationMs = 90_000, kind = GapKind.STOPPED)),
                    cadence = CadenceSource.WATCH,
                    heartRate = HeartRateSpec(startBpm = 130, peakBpm = 192, source = HeartRateSource.WATCH_LIVE),
                ),
                mode = RunMode.PHONE_WATCH,
                improvement = ImprovementKind.FAST,
            )
        val track = draft.track
        // 심박 상한을 넘은 뒤 안전 문구를 듣고 멈춰 쉰다. 멈춘 동안 신호가 끝난다.
        val signalStart = track.wall(restAt - 60_000)
        val signal =
            FatigueSignal(
                id = f.newId(),
                kind = FatigueSignalKind.OVERLOAD,
                startedAt = signalStart,
                endedAt = track.wall(restAt).plusSeconds(80),
                causes = listOf("HR_OVER_LIMIT"),
                evidence = mapOf("heartRateBpm" to 191.0, "hrLimitBpm" to 185.0),
                sensitive = false,
                spoken = true,
                ruleVersion = SampleVersions.FATIGUE,
            )
        val run =
            draft.run.copy(
                tracking =
                    draft.run.tracking.copy(
                        fatigueSignals = listOf(signal),
                        voiceLogs = listOf(voice(signalStart.plusSeconds(3), "coach.safety.stop", SAFE_STOP, signal)),
                        fatigueEvaluation =
                            evaluation(track).copy(
                                hrLimitBpm = 185,
                                hrLimitSource = HrLimitSource.BIRTH_YEAR,
                                decouplingPct = 6.2,
                                driftDetected = true,
                                overloadTotalMs = 95_000,
                            ),
                    ),
            )
        return f.stageBundle(setup, listOf(run))
    }

    private fun signal(
        f: SampleFactory,
        track: SampleTrack,
        kind: FatigueSignalKind,
        startMoving: Long,
        durationMs: Long,
        causes: List<String>,
        evidence: Map<String, Double>,
        sensitive: Boolean = false,
    ): FatigueSignal =
        FatigueSignal(
            id = f.newId(),
            kind = kind,
            startedAt = track.wall(startMoving),
            endedAt = track.wall(startMoving + durationMs),
            causes = causes,
            evidence = evidence,
            sensitive = sensitive,
            spoken = true,
            ruleVersion = SampleVersions.FATIGUE,
        )

    private fun voice(
        at: Instant,
        phraseKey: String,
        text: String,
        signal: FatigueSignal,
    ) = VoiceLog(at, phraseKey, text, signal.id, metronomeRequested = false, ruleVersion = SampleVersions.COACH)

    private fun evaluation(track: SampleTrack): FatigueEvaluation =
        FatigueEvaluation(
            ruleVersion = SampleVersions.FATIGUE,
            evaluated = true,
            notEvaluatedReason = null,
            sensitive = false,
            sensitiveReasons = emptySet(),
            cadenceAvailable = track.tracking.cadenceSamples.isNotEmpty(),
            gapAvailable = track.tracking.gapSplits.isNotEmpty(),
            hrLimitBpm = null,
            hrLimitSource = null,
            decouplingPct = null,
            driftDetected = null,
            overloadTotalMs = null,
            liveEvaluated = true,
            evaluatedAt = track.endedAt!!.plusSeconds(3),
        )
}
