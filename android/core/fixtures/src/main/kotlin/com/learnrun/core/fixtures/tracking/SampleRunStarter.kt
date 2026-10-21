package com.learnrun.core.fixtures.tracking

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.IdGenerator
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.RunCalendar
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.port.StartRequest
import com.learnrun.core.domain.tracking.RunStartRequest

/** debug "샘플 목표로 시작"에서 고르는 목표(T048). */
enum class SampleRunGoal(
    val label: String,
) {
    MAINTENANCE_25_MIN("기록 유지 25분"),
    DISTANCE_5_KM("거리 축 5km"),
    FIRST_VALID("첫 측정(003 정책 필요)"),
}

/**
 * 005 시작 화면 없이 006 엔진을 확인하는 debug 시작 요청(T048). 목표 페이스는 7:00~7:30/km다.
 * 시작 시각은 지금([Clock])이고 runId는 새로 만든다. 측정은 003 `RunPolicy`가 등록돼 있어야 시작된다.
 */
object SampleRunStarter {
    fun request(
        goal: SampleRunGoal,
        clock: Clock,
        ids: IdGenerator,
        autoPause: Boolean = true,
    ): RunStartRequest {
        val runId = ids.newId()
        val now = clock.now()
        val start: StartRequest =
            when (goal) {
                SampleRunGoal.MAINTENANCE_25_MIN -> {
                    TrackingStarts.stage(
                        Goal(Axis.DURATION, durationMs = 25 * 60_000L),
                        RunKind.MAINTENANCE,
                        now,
                        runId,
                        autoPause,
                        TrackingStarts.TARGET_PACE,
                        RunMode.PHONE,
                        emptyList(),
                    )
                }

                SampleRunGoal.DISTANCE_5_KM -> {
                    TrackingStarts.stage(
                        Goal(Axis.DISTANCE, distanceMeters = 5_000.0),
                        RunKind.MAINTENANCE,
                        now,
                        runId,
                        autoPause,
                        TrackingStarts.TARGET_PACE,
                        RunMode.PHONE,
                        emptyList(),
                    )
                }

                SampleRunGoal.FIRST_VALID -> {
                    TrackingStarts.firstAssessment(now, runId, autoPause)
                }
            }
        // 시작 시각은 RunRepository가 Clock으로 정한다. snapshot의 달력 소속도 기기 시간대로 같은 시각 기준으로 맞춘다.
        val placement = RunCalendar.placementOf(now, clock.zoneId())
        val snapshot =
            start.startSnapshot?.copy(zoneId = clock.zoneId(), localDate = placement.localDate, belongingWeek = placement.belongingWeek)
        return RunStartRequest(start.copy(startedAt = null, startSnapshot = snapshot))
    }
}
