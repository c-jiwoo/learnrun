package com.learnrun.admin.users;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.learnrun.shared.json.Required;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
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
   * @param completeFirstAssessmentIfMissing 첫 측정 전 계정이면 첫 측정과 첫 여정을 먼저 만든다(S15P31E104-632). 빠지면
   *     true다. false면 첫 측정 전 계정은 STAGE_NOT_READY로 실패한다.
   */
  public record InjectRuns(
      @Required Instant latestStartedAt,
      @JsonProperty(required = true) double distanceKm,
      @JsonProperty(required = true) int durationMinutes,
      @JsonProperty(required = true) int count,
      @JsonProperty(required = true) int intervalDays,
      @JsonProperty(required = true) boolean aiFeedback,
      @Required String reason,
      @Nullable Boolean completeFirstAssessmentIfMissing) {
    /** 이전 형태(첫 측정 완료 값 없음). */
    public InjectRuns(
        Instant latestStartedAt,
        double distanceKm,
        int durationMinutes,
        int count,
        int intervalDays,
        boolean aiFeedback,
        String reason) {
      this(
          latestStartedAt,
          distanceKm,
          durationMinutes,
          count,
          intervalDays,
          aiFeedback,
          reason,
          null);
    }

    public boolean completesFirstAssessment() {
      return !Boolean.FALSE.equals(completeFirstAssessmentIfMissing);
    }
  }

  /**
   * @param runIds 넣은 run. 시작 시각이 이른 것부터다.
   * @param milestoneKeys 이번에 새로 넘은 거리 이정표.
   * @param firstAssessment 이번에 첫 측정을 마쳤으면 그 값, 이미 스테이지가 있었으면 null이다.
   */
  public record InjectRunsResult(
      List<UUID> runIds,
      List<String> milestoneKeys,
      @Nullable FirstAssessmentResult firstAssessment) {}

  /**
   * QA용 첫 실력 측정 완료(S15P31E104-684). 기록 넣기 없이 첫 측정과 첫 여정만 만든다.
   *
   * @param paceSecPerKm 측정 페이스(1km 초). 빠지면 420(7분)이다. 1단계가 걷기보다 느려지지 않게 서버가 더 빠르게 맞출 수 있다.
   */
  public record CompleteFirstAssessment(@Nullable Integer paceSecPerKm, @Required String reason) {
    public static final int DEFAULT_PACE_SEC_PER_KM = 420;

    public int pace() {
      return paceSecPerKm == null ? DEFAULT_PACE_SEC_PER_KM : paceSecPerKm;
    }
  }

  /**
   * 기록을 넣기 전에 마친 첫 측정(S15P31E104-632).
   *
   * @param runId 측정 run
   * @param firstStageGoal 첫 여정 1단계 목표
   * @param maxStageNumber 첫 여정 단계 수
   */
  public record FirstAssessmentResult(
      UUID runId,
      Instant measuredAt,
      Axis axis,
      String journeyKind,
      Goal firstStageGoal,
      Goal journeyGoal,
      int maxStageNumber) {}
}
