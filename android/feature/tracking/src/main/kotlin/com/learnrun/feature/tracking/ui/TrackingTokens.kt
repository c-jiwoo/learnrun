package com.learnrun.feature.tracking.ui

/**
 * 달리기 화면 동작 값. 색·글자·간격·크기는 `LearnRunTheme` 토큰(DESIGN.md)을 쓰고 여기 두지 않는다.
 */
internal object TrackingTokens {
    // 종료 길게 누르기(research 17절 초안 1.5초).
    const val FINISH_HOLD_MS = 1_500

    // 큰 숫자 한 줄이 차지하는 높이(글자 크기 대비). 디오라마 시안 `.big`의 line-height다.
    const val NUMBER_LINE_RATIO = 0.92f
}
