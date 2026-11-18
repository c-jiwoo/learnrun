package com.learnrun.feedback.weekly.summary;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.lang.Nullable;

/**
 * 서버가 계산한 한 주 요약(FR-015, data-model 2절 {@code WeeklySummary}). {@code weekly_reports.summary}에 그대로
 * 저장하고 API와 AI 입력에 같은 값을 쓴다. 지지난주 대비 차이는 앱과 숫자 검사가 {@code summary - previous}로 구한다.
 *
 * @param distanceMeters 대상 run {@code tracking.distanceMeters} 합. 011 같은 주 요일별 거리 합과 같아야 한다
 * @param movingMs 대상 run {@code tracking.movingMs} 합
 * @param previous 지지난주 값. 지지난주 대상 run이 없으면 null
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record WeeklySummary(
    int runCount, double distanceMeters, long movingMs, Goal goal, @Nullable Previous previous) {

  /** 주간 빈도 목표 달성 여부. {@code NOT_APPLICABLE}이면 완료 수·목표가 없다. */
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Goal(GoalStatus status, @Nullable Integer completed, @Nullable Integer target) {
    public static Goal notApplicable() {
      return new Goal(GoalStatus.NOT_APPLICABLE, null, null);
    }
  }

  public enum GoalStatus {
    ACHIEVED,
    NOT_ACHIEVED,
    NOT_APPLICABLE
  }

  /** 지지난주 대상 run의 같은 세 값. */
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Previous(int runCount, double distanceMeters, long movingMs) {}
}
