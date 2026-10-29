package com.learnrun.core.domain.tracking

import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.flow.StateFlow

/**
 * 진행 중 달리기 경로 읽기 창구(017 contracts 1절). 달리기 화면 지도가 구독한다.
 * [RunSessionReader]와 따로 둔다. snapshot은 1초마다 비교·복사되므로 긴 경로 목록을 넣지 않는다.
 */
interface LiveRouteReader {
    /** 진행 중 달리기가 없으면 null. 시작했지만 첫 점이 없으면 점이 빈 경로다. */
    val liveRoute: StateFlow<LiveRoute?>
}

/**
 * 진행 중 경로(017 data-model 1절). 006이 저장한 점을 저장 순서대로 담고 원본 기록은 바꾸지 않는다.
 * 좌표가 로그·오류 메시지에 실리지 않게 이 파일의 모든 타입은 [toString]에서 좌표를 감춘다.
 */
data class LiveRoute(
    val runId: RunId,
    val points: List<LiveRoutePoint>,
    val gaps: List<LiveRouteGap>,
    val kilometers: List<LiveRouteKilometer>,
    val current: LiveRouteCurrent,
) {
    override fun toString(): String = "LiveRoute(points=${points.size}, gaps=${gaps.size}, kilometers=${kilometers.size})"

    companion object {
        fun empty(runId: RunId): LiveRoute = LiveRoute(runId, emptyList(), emptyList(), emptyList(), LiveRouteCurrent.SEARCH)
    }
}

/**
 * 저장한 경로 점 하나. [paceState]·[policyTag]는 저장할 때의 값이고 나중에 바꾸지 않는다.
 * 이어 달리기로 복원한 점은 두 값이 null이라 기본 경로색으로 그린다(data-model 5절).
 * [weak]는 정확도가 기준(006 `maxAccuracyMeters`)보다 나빠 거리에서 뺀 점이다.
 */
data class LiveRoutePoint(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double,
    val atEpochMs: Long,
    val paceState: PaceState?,
    val policyTag: String?,
    val weak: Boolean,
) {
    override fun toString(): String = "LiveRoutePoint(hidden)"
}

enum class LiveRouteGapKind {
    SIGNAL_LOST,
    APP_GAP,
}

/** 경로를 잇지 않는 시간 범위. [endEpochMs]가 null이면 아직 열려 있다. */
data class LiveRouteGap(
    val kind: LiveRouteGapKind,
    val startEpochMs: Long,
    val endEpochMs: Long?,
)

/** 끝난 1km 구간. [kilometer]는 1부터다. [point]는 그 구간을 끝낸 저장 점이다. */
data class LiveRouteKilometer(
    val kilometer: Int,
    val point: LiveRoutePoint,
    val paceSecPerKm: Double?,
) {
    override fun toString(): String = "LiveRouteKilometer($kilometer)"
}

/** 지금 위치의 GPS 상태. 점 색은 화면이 이 값과 snapshot(멈춤·목표 달성)으로 정한다. */
enum class LiveGpsState {
    /** 첫 점을 아직 못 받았다. */
    SEARCH,

    AVAILABLE,

    /** 마지막 저장 점의 정확도가 나쁘다. */
    WEAK,

    /** 신호 불량 구간이 열려 있다. [LiveRouteCurrent.point]는 마지막으로 받은 위치다. */
    LOST,
}

/** 마지막 위치와 진행 방향(북쪽 0도, 시계 방향). 방향을 모르면 null이다. */
data class LiveRouteCurrent(
    val point: LiveRoutePoint?,
    val headingDegrees: Double?,
    val gpsState: LiveGpsState,
) {
    override fun toString(): String = "LiveRouteCurrent($gpsState)"

    companion object {
        val SEARCH = LiveRouteCurrent(null, null, LiveGpsState.SEARCH)
    }
}
