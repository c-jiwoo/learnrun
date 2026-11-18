package com.learnrun.onboarding;

/** 목표 검사 위반. code는 contracts/onboarding-api.yaml GoalValidationCode, field는 프로필 필드 경로다. */
public record GoalViolation(String code, String field) {}
