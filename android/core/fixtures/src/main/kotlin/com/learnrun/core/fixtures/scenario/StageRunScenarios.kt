package com.learnrun.core.fixtures.scenario

import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.fixtures.GapKind
import com.learnrun.core.fixtures.JourneySpec
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleFactory
import com.learnrun.core.fixtures.StageRunDraft
import com.learnrun.core.fixtures.StageSetup
import com.learnrun.core.fixtures.TimelineGap
import com.learnrun.core.fixtures.TrackSpec
import com.learnrun.core.fixtures.challengeGoalAfter
import com.learnrun.core.fixtures.stageBundle

/**
 * 004·005·009·012가 같은 지표·인정·승급 한 번을 읽는 스테이지 달리기 표본.
 * 1.6.0 여정에 속한 run이다. 여정 단계 목표는 표본 값이며 004 `JourneyRules`가 아니다.
 */
internal object StageRunScenarios {
    // 거리 고정 3km 줄이기 여정. 멈춤·일시정지가 있어도 줄이기는 연속 조건을 보지 않는다(006 FR-038).
    private val REDUCE_3KM = JourneySpec(JourneyKind.REDUCE, Goal(Axis.DISTANCE, distanceMeters = 3_000.0), stageCount = 10)

    // 거리 고정 5km 줄이기 여정. 프로필 5km 목표와 같은 고정 거리다.
    private val REDUCE_5KM = JourneySpec(JourneyKind.REDUCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0), stageCount = 10)

    // 시간 고정 30분 늘리기 여정. 단계마다 30분 안에 달릴 거리가 늘어난다.
    private val EXTEND_30MIN =
        JourneySpec(JourneyKind.EXTEND, Goal(Axis.DURATION, durationMs = 30L * 60_000), stageCount = 12, firstValue = 4_000.0)

    // 거리 버티기 여정. 쉬지 않고 3km를 이어 달리는 것이 여정 목표다.
    private val HOLD_3KM = JourneySpec(JourneyKind.HOLD, Goal(Axis.DISTANCE, distanceMeters = 3_000.0), stageCount = 6)

    fun maintenance(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3, journeySpec = REDUCE_3KM)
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
        val setup = f.stageSetup(currentStage = 3, journeySpec = REDUCE_3KM)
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
        return f.stageBundle(setup, listOf(warmup.run, challenge.run), state = promoted(setup, challenge))
    }

    fun challengeFail(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3, journeySpec = REDUCE_3KM)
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

    /**
     * 늘리기 여정 기록 유지. [reached]면 이동 시간이 30분을 넘겨 고정 시간 안 거리를 남기고,
     * 아니면 30분 전에 끝나 고정 시간 안 거리 행이 없다(data-model 8-1절).
     */
    fun extendFixedTime(
        f: SampleFactory,
        reached: Boolean,
    ): SampleBundle {
        val setup = f.stageSetup(currentStage = 3, journeySpec = EXTEND_30MIN)
        val spec =
            if (reached) {
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(1), 7),
                    distanceMeters = f.vary(5_000.0, 0.01),
                    paceSecPerKm = f.vary(390.0, 0.01),
                )
            } else {
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(1), 19),
                    distanceMeters = f.vary(3_900.0, 0.01),
                    paceSecPerKm = f.vary(420.0, 0.01),
                    completed = false,
                )
            }
        val run = f.stageRun(setup, RunKind.MAINTENANCE, spec)
        return f.stageBundle(setup, listOf(run.run))
    }

    // 5km 줄이기 여정. 도전 run의 목표 거리 실측 기록이 목표 기록 안이라 통과하고 승급한다.
    fun reduceTargetTime(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3, journeySpec = REDUCE_5KM)
        val maintenance =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(1), 7),
                    distanceMeters = f.vary(5_100.0, 0.01),
                    paceSecPerKm = f.vary(420.0, 0.01),
                ),
            )
        val challenge =
            f.stageRun(
                setup,
                RunKind.CHALLENGE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(3), 7),
                    distanceMeters = f.vary(5_200.0, 0.01),
                    paceSecPerKm = f.vary(405.0, 0.01),
                ),
            )
        return f.stageBundle(setup, listOf(maintenance.run, challenge.run), state = promoted(setup, challenge))
    }

    // 거리 버티기 여정. 한 번은 쉬지 않고 이어 달려 완료, 한 번은 중간에 멈춰 전체 거리를 채우고도 미완료다.
    fun holdDistance(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3, journeySpec = HOLD_3KM)
        val continuous =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(1), 7),
                    distanceMeters = f.vary(2_700.0, 0.01),
                    paceSecPerKm = f.vary(470.0, 0.01),
                ),
            )
        val stopped =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(3), 7),
                    distanceMeters = f.vary(2_700.0, 0.01),
                    paceSecPerKm = f.vary(470.0, 0.01),
                    gaps = listOf(TimelineGap(atMovingMs = 600_000, durationMs = 90_000, kind = GapKind.STOPPED)),
                    completed = false,
                ),
            )
        return f.stageBundle(setup, listOf(continuous.run, stopped.run))
    }

    // 승급은 도전 판정 확정 때 한 번 반영한다.
    private fun promoted(
        setup: StageSetup,
        challenge: StageRunDraft,
    ): StageState {
        val promoted = setup.state.currentStageNumber + 1
        return setup.state.copy(
            currentStageNumber = promoted,
            reachedAt = challenge.run.judgement.finalizedAt!!,
            maintenanceGoal = setup.goalFor(promoted),
            challengeGoal = setup.journey.challengeGoalAfter(promoted, setup.goalFor),
        )
    }
}
