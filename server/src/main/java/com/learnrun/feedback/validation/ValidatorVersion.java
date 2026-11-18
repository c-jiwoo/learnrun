package com.learnrun.feedback.validation;

/**
 * 출력 검사 규칙 버전(FR-021의 판정 기준 버전). 검사 단계·lexicon·임계값을 바꾸면 올린다. v2는 018 세 칸 검사를 더했다. v7은 018 배치 요약에 갈
 * 수 있는 거리·기록 검사를 더했다(T136). 010 문장형 검사 결과는 v1과 같다.
 */
public final class ValidatorVersion {
  public static final String CURRENT = "validator-v7";

  private ValidatorVersion() {}
}
