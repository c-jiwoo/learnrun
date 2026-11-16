package com.learnrun.admin.users;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.learnrun.shared.json.Required;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.lang.Nullable;

/** contracts/openapi.yaml 조치 요청·응답. */
public final class ActionRequests {
  private ActionRequests() {}

  public record RevokeSessions(@Required String reason) {}

  public record RequestDeletion(@Required String reason, @Required String confirmNickname) {}

  public record RevokeResult(int revokedCount) {}

  public record DeletionResult(Instant deletionRequestedAt, Instant purgeAt) {}

  public record SendWeeklyReport(@Required String reason) {}

  public record SendTestPush(@Required TestPushType type, @Required String reason) {}

  /** 운영자 푸시 조작 결과(019 FR-026·FR-027). 요청은 성공했고 결과만 다르다. */
  public enum PushResult {
    SENT,
    NO_DEVICE,
    RECEIVE_OFF,
    NO_RUNS,
    NO_CONSENT,
    NOT_ACTIVE,
    /** 서버 push provider가 로그 구현이라 기기로 나가지 않았다. */
    PUSH_DISABLED
  }

  /** 테스트로 보낼 수 있는 앱 푸시 종류. */
  public enum TestPushType {
    WEEKLY_REPORT_READY
  }

  /**
   * @param weekStart 대상 주 월요일. 유저 시간대를 몰라(run이 없어) 주를 정하지 못했으면 null이다.
   */
  public record WeeklyReportResult(PushResult result, @Nullable LocalDate weekStart) {}

  public record TestPushResult(PushResult result) {}

  /**
   * QA용 러닝 기록 넣기(S15P31E104-623). 첫 run은 latestStartedAt에 시작하고, 나머지는 intervalDays일씩 앞 날짜의 같은 시각에
   * 둔다.
   *
   * @param aiFeedback true면 유저의 현재 AI 피드백 동의를 시작 기록에 넣어 실제 run처럼 AI 피드백을 만든다.
   */
  public record InjectRuns(
      @Required Instant latestStartedAt,
      @JsonProperty(required = true) double distanceKm,
      @JsonProperty(required = true) int durationMinutes,
      @JsonProperty(required = true) int count,
      @JsonProperty(required = true) int intervalDays,
      @JsonProperty(required = true) boolean aiFeedback,
      @Required String reason) {}

  /**
   * @param runIds 넣은 run. 시작 시각이 이른 것부터다.
   * @param milestoneKeys 이번에 새로 넘은 거리 이정표.
   */
  public record InjectRunsResult(List<UUID> runIds, List<String> milestoneKeys) {}
}
