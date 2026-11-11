package com.learnrun.core.fixtures.scenario

import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.FatigueEvaluation
import com.learnrun.core.domain.model.run.FatigueSignal
import com.learnrun.core.domain.model.run.FatigueSignalKind
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.HrLimitSource
import com.learnrun.core.domain.model.run.ImprovementKind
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
import com.learnrun.core.fixtures.stageBundle
import java.time.Instant

/** 008·009·010이 읽는 피로·고심박 표본. 수치는 표본 값이며 008 판정 규칙이 아니다. */
internal object FatigueSampleScenarios {
    // 기본 안전 문구(coach-rules.json safeStopPhrase)와 속도 조절 문구.
    private const val SAFE_STOP = "잠시 멈추고 쉬세요"
    private const val EASE_UP = "속도를 조금 줄여요"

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
