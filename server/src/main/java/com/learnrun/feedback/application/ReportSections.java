package com.learnrun.feedback.application;

/**
 * 세 칸 러닝 리포트 본문(018 data-model 1절 {@code feedback_results.sections}). 칸마다 검사를 통과한 한 문장이다.
 *
 * @param good 잘한 점
 * @param shortfall 아쉬운 점. 009 고칠 점({@code improvement})과 헷갈리지 않게 따로 부른다(research R1).
 * @param next 다음엔
 */
public record ReportSections(String good, String shortfall, String next) {}
