package com.learnrun.feature.tracking.ui.map

import com.learnrun.core.designsystem.route.LiveRouteCurrentMark
import com.learnrun.core.designsystem.route.RouteCoordinate
import com.learnrun.core.domain.tracking.Geo

/**
 * 따라가기 카메라가 가운데에 둘 좌표(019 FR-009, 017 FR-006 보완). 위치가 들어올 때마다 카메라를 옮기면 GPS 흔들림에 지도가 튄다.
 * 따라가기를 새로 시작하면(모드·지도 크기 변경) 새로 만든다.
 *
 * - 처음 위치는 정확도와 상관없이 그 자리로 간다. 카메라를 한 번도 두지 않으면 엉뚱한 곳을 보여 주기 때문이다.
 * - 그 뒤로는 정확도가 [MAX_ACCURACY_METERS]보다 나쁜 위치와, 지금 카메라 목표에서 그 위치의 정확도 반경 안으로만 움직인 위치는 무시한다.
 * - 다만 정확도가 나쁜 위치가 이어져도 카메라 목표에서 [FAR_DRIFT_METERS]와 정확도 반경보다 멀어지면 옮긴다. 빌딩 숲처럼 정확도가 몇 분씩
 *   나쁘면 지금 위치 표시가 화면 밖으로 나갔다가 좋아지는 순간 크게 튀기 때문이다.
 * - 경로 선과 지금 위치 표시는 이 규칙과 상관없이 모든 위치로 그린다.
 */
internal class FollowCameraTarget {
    var target: RouteCoordinate? = null
        private set

    /** [current]로 카메라 목표를 갱신하고 지금 목표를 돌려준다. 같은 위치로 여러 번 불러도 결과가 같다. */
    fun next(current: LiveRouteCurrentMark?): RouteCoordinate? {
        if (current != null && shouldMove(target, current)) target = current.at
        return target
    }

    companion object {
        // 이보다 정확도가 나쁜 위치로는 카메라를 옮기지 않는다(초안 값).
        const val MAX_ACCURACY_METERS = 20.0

        // 정확도가 나빠도 카메라 목표에서 이보다 멀어지면 옮긴다(초안 값).
        const val FAR_DRIFT_METERS = 50.0

        fun shouldMove(
            previous: RouteCoordinate?,
            current: LiveRouteCurrentMark,
        ): Boolean {
            if (previous == null) return true
            val moved = Geo.distanceMeters(previous.latitude, previous.longitude, current.at.latitude, current.at.longitude)
            if (moved <= current.accuracyMeters) return false
            return current.accuracyMeters <= MAX_ACCURACY_METERS || moved > FAR_DRIFT_METERS
        }
    }
}
