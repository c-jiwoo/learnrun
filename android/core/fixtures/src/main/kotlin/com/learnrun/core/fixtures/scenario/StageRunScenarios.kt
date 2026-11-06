package com.learnrun.core.fixtures.scenario

import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.fixtures.GapKind
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleFactory
import com.learnrun.core.fixtures.TimelineGap
import com.learnrun.core.fixtures.TrackSpec
import com.learnrun.core.fixtures.stageBundle

/** 004·005·009·012가 같은 지표·인정·승급 한 번을 읽는 스테이지 달리기 표본. */
internal object StageRunScenarios {
    fun maintenance(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val run =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(1), 7),
                    distanceMeters = f.vary(3_400.0, 0.02),
                    paceSecPerKm = f.vary(420.0),
                    gaps =
                        listOf(
                            TimelineGap(atMovingMs = 600_000, durationMs = 30_000, kind = GapKind.MANUAL_PAUSE),
                            TimelineGap(atMovingMs = 900_000, durationMs = 45_000, kind = GapKind.STOPPED),
                        ),
                    headwind = 300_000L..420_000L,
                ),
                elevation = true,
            )
        return f.stageBundle(setup, listOf(run.run))
    }

    fun challengePass(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val warmup =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(1), 7),
                    distanceMeters = f.vary(3_200.0, 0.02),
                    paceSecPerKm = f.vary(425.0),
                ),
            )
        val challenge =
            f.stageRun(
                setup,
                RunKind.CHALLENGE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(3), 7),
                    distanceMeters = f.vary(3_700.0, 0.01),
                    paceSecPerKm = f.vary(415.0),
                    gaps = listOf(TimelineGap(atMovingMs = 720_000, durationMs = 20_000, kind = GapKind.STOPPED)),
                ),
                elevation = true,
            )
        // 승급은 도전 판정 확정 때 한 번 반영한다.
        val promoted = setup.state.currentStageNumber + 1
        val state =
            setup.state.copy(
                currentStageNumber = promoted,
                reachedAt = challenge.run.judgement.finalizedAt!!,
                maintenanceGoal = setup.goalFor(promoted),
                challengeGoal = setup.goalFor(promoted + 1),
            )
        return f.stageBundle(setup, listOf(warmup.run, challenge.run), state = state)
    }

    fun challengeFail(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val challenge =
            f.stageRun(
                setup,
                RunKind.CHALLENGE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(2), 19),
                    distanceMeters = f.vary(2_900.0, 0.02),
                    paceSecPerKm = f.vary(440.0),
                    gaps = listOf(TimelineGap(atMovingMs = 840_000, durationMs = 60_000, kind = GapKind.STOPPED)),
                    completed = false,
                ),
            )
        return f.stageBundle(setup, listOf(challenge.run))
    }
}
