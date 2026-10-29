package com.learnrun.feature.tracking.ui

import com.learnrun.core.designsystem.component.RunMapDot
import com.learnrun.core.domain.model.run.PauseKind
import com.learnrun.core.domain.tracking.LiveGpsState
import com.learnrun.core.domain.tracking.LiveRouteCurrent
import com.learnrun.core.domain.tracking.RunSessionSnapshot
import com.learnrun.core.domain.tracking.RunSessionState

/**
 * 지금 위치 표시(017 research 3절, FR-004). 회색은 GPS 끊김에만 쓰고, 정확도가 나쁜 점은 주황(약함)이다.
 * 위치 권한이 없거나 위치 서비스가 꺼져 기록을 멈췄으면([locationLost]) 위치를 모르므로 표시하지 않는다.
 * [current]가 없으면(경로를 아직 못 받음) snapshot의 신호 불량만 본다.
 */
internal fun runMapDot(
    snapshot: RunSessionSnapshot,
    current: LiveRouteCurrent?,
    locationLost: Boolean = false,
): RunMapDot {
    if (locationLost) return RunMapDot.NONE
    if (snapshot.state == RunSessionState.PREPARING) return RunMapDot.SEARCH
    val gps =
        when {
            current == null -> if (snapshot.signalLost) LiveGpsState.LOST else LiveGpsState.AVAILABLE
            current.point == null -> LiveGpsState.SEARCH
            else -> current.gpsState
        }
    return when {
        gps == LiveGpsState.SEARCH -> RunMapDot.SEARCH
        gps == LiveGpsState.LOST -> RunMapDot.LOST
        gps == LiveGpsState.WEAK -> RunMapDot.WEAK
        snapshot.state == RunSessionState.PAUSED -> if (snapshot.pauseKind == PauseKind.AUTO) RunMapDot.AUTO_PAUSE else RunMapDot.PAUSE
        snapshot.goalCompleted -> RunMapDot.GOAL
        else -> RunMapDot.RUN
    }
}

/** 진행 방향 부채꼴을 그릴지. 엔진이 움직이는 중에만 방향을 주므로 방향이 있을 때만 그린다. */
internal fun runMapShowsHeading(
    dot: RunMapDot,
    current: LiveRouteCurrent?,
): Boolean = (dot == RunMapDot.RUN || dot == RunMapDot.WEAK) && current?.headingDegrees != null
