package com.learnrun.feature.onboarding.settings

import java.time.LocalDate

// 테스트용 값. 003 spec의 측정 결과가 설정 스냅숏에 들어오면 지운다(마지막 실력 재기 날짜·시간이 없을 때만 쓴다).
object GoalSettingsDemo {
    val lastMeasuredOn: LocalDate = LocalDate.of(2026, 9, 30)
    const val LAST_MEASURED_MINUTES = 21
}
