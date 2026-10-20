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

/** 맞춤 질문 선택지 원문(research R2). UNKNOWN("잘 모르겠어요")은 experience=NEW일 때만 고를 수 있다. */
enum class RunAnswerChoice {
    UNDER_5,
    FROM_5_TO_10,
    FROM_10_TO_20,
    FROM_20_TO_30,
    OVER_30,
    UNKNOWN,
}

/** 알림 단계 결과(research R11). 저장 실패·취소 뒤 완료도 SKIPPED다. */
enum class ReminderOutcome {
    ENABLED,
    SKIPPED,
}
