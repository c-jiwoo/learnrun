package com.learnrun.core.domain.assessment.model

/**
 * 006이 위치 갱신·1초 tick마다 넘기는 진행 상태(data-model 5절). 시간은 모두 출발부터의 경과 ms다.
 *
 * - [movingMs]는 측정 기준 이동 시간이다. 자동 일시정지 설정과 무관하게 멈춤(지금 이어지는 멈춤 포함)과 앱 종료 공백을 뺀다(FR-006).
 * - [stoppedSinceMs]는 지금 멈춰 있으면 그 멈춤이 시작된 경과 시간, 움직이고 있으면 null이다. 걷기는 멈춤이 아니다.
 * - [resumedGapMs]는 앱이 꺼졌다 다시 열려 이어 갈 때 끊긴 길이다. 이어 가지 않는 tick에서는 null이다.
 */
data class AssessmentLiveState(
    val elapsedMs: Long,
    val movingMs: Long,
    val distanceMeters: Double,
    val currentPaceSecPerKm: Double?,
    val stoppedSinceMs: Long?,
    val permissionRevoked: Boolean,
    val resumedGapMs: Long?,
    val userRequestedStop: Boolean = false,
)
