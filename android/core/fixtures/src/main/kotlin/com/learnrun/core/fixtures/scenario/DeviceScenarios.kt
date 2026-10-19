package com.learnrun.core.fixtures.scenario

import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.CadenceSource
import com.learnrun.core.domain.model.run.HeartRateSource
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.fixtures.GapKind
import com.learnrun.core.fixtures.HeartRateSpec
import com.learnrun.core.fixtures.SampleBundle
import com.learnrun.core.fixtures.SampleFactory
import com.learnrun.core.fixtures.TimelineGap
import com.learnrun.core.fixtures.TrackSpec
import com.learnrun.core.fixtures.stageBundle

/** 006·013이 읽는 기기·권한 표본. id 유지, 결측, 중단 사유를 담는다. */
internal object DeviceScenarios {
    // 워치만 차고 달린 run. 워치가 만든 runId를 그대로 쓰고 휴대폰 위치는 없다.
    fun watchOnly(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val run =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(1), 18),
                    distanceMeters = f.vary(3_300.0, 0.02),
                    paceSecPerKm = f.vary(425.0),
                    signalLost = listOf(400_000L..520_000L),
                    cadence = CadenceSource.WATCH,
                    heartRate = HeartRateSpec(startBpm = 125, peakBpm = 170, source = HeartRateSource.WATCH_LIVE),
                ),
                mode = RunMode.WATCH,
            )
        return f.stageBundle(setup, listOf(run.run))
    }

    // 동작 권한 거절. 달리기는 허용하고 케이던스는 비운다(0 측정과 구분).
    fun noCadence(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val run =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(2), 7),
                    distanceMeters = f.vary(3_200.0, 0.02),
                    paceSecPerKm = f.vary(430.0),
                    cadence = null,
                ),
            )
        return f.stageBundle(setup, listOf(run.run))
    }

    // 달리는 중 앱이 잠시 죽었다가 돌아온 뒤 위치 권한이 회수돼 끝난 run.
    fun permissionRevoked(f: SampleFactory): SampleBundle {
        val setup = f.stageSetup(currentStage = 3)
        val run =
            f.stageRun(
                setup,
                RunKind.MAINTENANCE,
                TrackSpec(
                    startedAt = f.at(f.lastMonday.plusDays(3), 7),
                    distanceMeters = f.vary(1_800.0, 0.02),
                    paceSecPerKm = f.vary(430.0),
                    gaps = listOf(TimelineGap(atMovingMs = 500_000, durationMs = 120_000, kind = GapKind.APP_GAP)),
                    endReason = TrackingEndReason.PERMISSION_REVOKED,
                    completed = false,
                ),
            )
        return f.stageBundle(setup, listOf(run.run))
    }
}
