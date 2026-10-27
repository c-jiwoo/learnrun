package com.learnrun.feature.onboarding

// 테스트용 값. 012 spec이 실제 데이터를 만들면 지운다.
// 온보딩 알림 단계(Figma 210)가 처음 보여 줄 알림 시각. 012 알림 설정이 붙으면 저장된 값을 쓴다.
internal object FirstRunDemo {
    const val REMINDER_HOUR = 7
    const val REMINDER_MINUTE = 0

    // "시간"을 누를 때마다 이만큼 늦춘다. 하루를 넘기면 처음으로 돌아간다.
    const val REMINDER_STEP_MINUTES = 30
}
