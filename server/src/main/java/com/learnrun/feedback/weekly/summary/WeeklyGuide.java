package com.learnrun.feedback.weekly.summary;

/**
 * 004 {@code weekly_run_guides} 한 주 행에서 목표 달성에 쓰는 값.
 *
 * @param weeklyFrequency 그 주 월요일 시점 주간 빈도(012 FR-009). 주 중간에 빈도를 바꿔도 이 행은 바뀌지 않는다
 * @param completedRuns 004가 인정한 완료 수
 */
public record WeeklyGuide(int weeklyFrequency, int completedRuns) {}
