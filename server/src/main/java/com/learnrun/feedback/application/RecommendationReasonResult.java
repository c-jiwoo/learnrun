package com.learnrun.feedback.application;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import org.springframework.lang.Nullable;

/**
 * 결과 화면 추천에 붙는 AI 이유의 저장 값(018 US7, data-model 8절). 세 칸 결과와 상태를 따로 둔다.
 *
 * @param status GENERATED | REJECTED | HIDDEN
 * @param text 통과한 이유 문장. GENERATED일 때만 값이 있다
 * @param basis 이유를 만들 때 본 추천. 앱은 지금 추천과 같을 때만 이유를 그린다(FR-040)
 */
public record RecommendationReasonResult(Status status, @Nullable String text, Basis basis) {

  public enum Status {
    GENERATED,
    REJECTED,
    HIDDEN
  }

  /**
   * @param kind MAINTENANCE | CHALLENGE
   * @param reasons 009 억제 사유 코드. 기록 도전이면 빈 목록
   * @param levelStageNumber 결과 수준 안내 이유면 안내 단계(018 T118). 앱은 지금 안내 단계와 같을 때만 그린다. 추천 이유면 null이라 저장
   *     JSON에서 키를 뺀다
   */
  public record Basis(
      String kind,
      List<String> reasons,
      @JsonInclude(JsonInclude.Include.NON_NULL) @Nullable Integer levelStageNumber) {
    public Basis {
      reasons = List.copyOf(reasons);
    }

    public Basis(String kind, List<String> reasons) {
      this(kind, reasons, null);
    }
  }
}
