package com.learnrun.feedback.weekly.input;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.feedback.weekly.summary.WeeklyPick;
import com.learnrun.feedback.weekly.summary.WeeklySummary;
import com.learnrun.run.RecommendationKind;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.RunKind;
import java.util.List;
import org.springframework.lang.Nullable;

/**
 * 주간 리포트 provider 입력 요약(FR-022·FR-023, data-model 4절, research R8). 허용 필드만 갖는다. 날짜·요일·run
 * id·좌표·이름·닉네임· 연락처·계정 식별자를 담을 필드를 두지 않으므로 조립 쪽에서 실수로 넣을 수 없다. run은 그 주 안 순번({@code ordinal})으로만
 * 가리킨다. 항목과 동의 근거는 {@code feedback/weekly-input-items-v1.json}에 있고 직렬화한 key 집합이 그 파일과 같아야 한다(T034).
 *
 * <p>모든 키를 null과 함께 직렬화한다.
 *
 * @param summary 서버가 계산한 한 주 요약. 날짜가 없다
 * @param runs 러닝별 줄. 짚어보기 run과 최근 run을 합쳐 최대 14개(설정)이고 순번 순서다
 * @param omittedRunCount 줄에서 빠진 run 수. 빠진 run은 수치 요약에만 들어간다
 * @param picks 짚어보기로 고른 run과 그 run의 010 입력 요약
 * @param hasWatchRuns 워치를 찬 run이 있는지. 없으면 AI가 심박을 말하지 않는다
 * @param experience 001 profile 러닝 경험
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record WeeklyReportInput(
    WeeklySummary summary,
    List<RunLine> runs,
    int omittedRunCount,
    List<PickInput> picks,
    boolean hasWatchRuns,
    Plan plan,
    @Nullable FeedbackInput.Experience experience) {

  public WeeklyReportInput {
    runs = List.copyOf(runs);
    picks = List.copyOf(picks);
  }

  /**
   * 러닝별 줄(FR-022).
   *
   * @param ordinal 그 주 안 순번(시작 시각 순, 1부터)
   * @param stageNumber 선택 단계. 측정이면 null
   * @param gapPaceSecPerKm 평균 GAP 페이스. 인터벌은 페이스 흐름에서 빼므로 null이다(spec Edge Cases)
   * @param inRangeTimeRatio 기록 유지·도전 run의 범위 안 시간 비율
   * @param intervalFastAverageRatio 인터벌 run의 빠른 구간 평균 달성률. 판정할 수 없으면 null
   * @param heartRateDriftPercent 워치를 찬 run만
   * @param overloadMs 워치를 찬 run만
   */
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record RunLine(
      int ordinal,
      RunKind runKind,
      @Nullable Integer stageNumber,
      Axis axis,
      double distanceMeters,
      long movingMs,
      @Nullable Double gapPaceSecPerKm,
      @Nullable Double cadenceAvgSpm,
      @Nullable Double inRangeTimeRatio,
      @Nullable Double intervalFastAverageRatio,
      Verdict verdict,
      FatigueLine fatigueSignal,
      @Nullable FeedbackInput.CheckIn checkIn,
      @Nullable Integer perceivedExertion,
      @Nullable Double heartRateDriftPercent,
      @Nullable Long overloadMs) {}

  /** 짚어보기 비교에 쓰는 판정. 판정 없이 보관한 run·측정·판정할 수 없는 인터벌은 {@code NONE}이다. */
  public enum Verdict {
    PASSED,
    FAILED,
    NONE
  }

  /**
   * 008 피로 신호 유무와 첫 신호 시작 시점.
   *
   * @param startOffsetSec 달리기 시작 기준 초. 신호가 없으면 null
   */
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record FatigueLine(boolean present, @Nullable Integer startOffsetSec) {}

  /**
   * 짚어보기로 고른 run.
   *
   * @param feedbackInput 그 run의 010 입력 요약({@code FeedbackInputAssembler} 결과). 날짜 없는 허용 목록이다
   */
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record PickInput(WeeklyPick.Role role, int ordinal, FeedbackInput feedbackInput) {}

  /**
   * 다음 주 계획 입력(FR-020). "다음 주"는 리포트가 나온 주다.
   *
   * @param currentStage 현재 스테이지. 스테이지 상태가 없으면 null
   * @param isTopStage 최고 스테이지인지(004 FR-010). 모르면 null
   * @param weeklyFrequency 리포트가 나온 주의 주간 빈도
   * @param slotKinds 그 주 기본 배치 순서(004 FR-002). 가이드 행이 없으면 빈 목록
   * @param lastRecommendationKind 지난주 마지막 판정 run의 009 추천 종류
   */
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Plan(
      @Nullable Integer currentStage,
      @Nullable Boolean isTopStage,
      @Nullable Integer weeklyFrequency,
      List<RunKind> slotKinds,
      @Nullable RecommendationKind lastRecommendationKind) {
    public Plan {
      slotKinds = List.copyOf(slotKinds);
    }
  }
}
