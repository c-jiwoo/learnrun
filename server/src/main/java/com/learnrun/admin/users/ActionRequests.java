package com.learnrun.admin.users;

import com.learnrun.shared.json.Required;
import java.time.Instant;
import java.time.LocalDate;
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
    WEEKLY_REPORT_READY,
    FRIEND_REQUEST_RECEIVED,
    FRIEND_REQUEST_ACCEPTED,
    FRIEND_RUN_FINISHED
  }

  /**
   * @param weekStart 대상 주 월요일. 유저 시간대를 몰라(run이 없어) 주를 정하지 못했으면 null이다.
   */
  public record WeeklyReportResult(PushResult result, @Nullable LocalDate weekStart) {}

  public record TestPushResult(PushResult result) {}
}
