package com.learnrun.core.domain.assessment.model

/**
 * 무효 결과 화면 안내(FR-021, research R12).
 * [streak]은 마지막 유효 측정 뒤 이어진 무효 수, [emphasis]는 3회 이상이라 해결 방법을 강조할지다.
 */
data class InvalidAdvice(
    val streak: Int,
    val dominantReason: InvalidReason?,
    val emphasis: Boolean,
    val tip: InvalidTip,
)

/** 강조할 해결 방법. */
enum class InvalidTip {
    // 위치 권한을 켜고 다시 재요.
    ENABLE_PERMISSION,

    // 하늘이 트인 곳으로 옮겨요.
    OPEN_SKY,

    // 걷기는 멈춤이 아니에요. 힘들면 속도를 줄이거나 걸어서라도 10분 동안 멈추지 말아요(2026-11-09, 걷기·달리기 섞기 권유는 지웠다).
    WALKING_IS_NOT_STOP,

    // 10분 이상 달려요.
    RUN_LONGER,

    // 300m 이상 달려요.
    RUN_FARTHER,
}
