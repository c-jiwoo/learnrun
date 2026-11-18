package com.learnrun.feedback.application;

/** 러닝 리포트 출력 형식(018 data-model 1절). 외부 호출 시점의 활성 템플릿으로 정해지고 결과 행에 남는다. 앱은 이 값으로 칸형·문장형을 고른다. */
public enum FeedbackFormatVersion {
  /** 010 문장형({@code feedback-v1}). 018 이전 결과는 모두 이 값이다. */
  SENTENCES_V1,
  /** 018 세 칸({@code report-v1}). 문장은 비우고 {@link ReportSections}만 채운다. */
  SECTIONS_V1
}
