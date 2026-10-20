package com.learnrun.core.domain.onboarding

/** 온보딩 단계(data-model 2절). 선언 순서가 화면 순서이고 [OnboardingProgress.lastSavedStep]은 이 순서로만 늘어난다. */
enum class OnboardingStep {
    EXPERIENCE,
    RUN_ANSWER,
    GOAL,
    WEEKLY_FREQUENCY,
    REMINDER,
    COMPLETED,
}

/** 알림 단계 결과(research R11). 저장 실패·취소 뒤 완료도 SKIPPED다. */
enum class ReminderOutcome {
    ENABLED,
    SKIPPED,
}
