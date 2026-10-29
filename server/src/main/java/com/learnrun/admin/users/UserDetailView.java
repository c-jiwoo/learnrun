package com.learnrun.admin.users;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.lang.Nullable;

/**
 * contracts/openapi.yaml UserDetail(016 data-model 4절). 생년월일·경로 좌표·Google subject·토큰은 여기에 두지
 * 않는다(spec FR-009). 수집 정보·기기는 건수와 시각만 둔다(FR-035). push 토큰과 값 원본은 읽지 않는다.
 */
public record UserDetailView(
    UUID userId,
    String nickname,
    Instant createdAt,
    String status,
    @Nullable Instant deletionRequestedAt,
    @Nullable Instant purgeAt,
    List<Consent> consents,
    @Nullable Stage stage,
    Runs runs,
    Engagement engagement,
    int friendCount,
    String logUserHash,
    boolean logUserHashStable,
    List<Collected> collected,
    List<Device> devices) {

  public record Consent(
      String kind, String textVersion, Instant agreedAt, @Nullable Instant withdrawnAt) {}

  public record Stage(int currentStageNumber, String axis, Instant reachedAt) {}

  public record Runs(
      int count, int completedCount, double totalDistanceMeters, @Nullable Instant lastStartedAt) {}

  public record Engagement(int currentStreak, int bestStreak, int totalXp) {}

  /** 저장한 데이터 종류 하나. AUTH_SESSION의 count는 지금 살아 있는 세션 수다. */
  public record Collected(String kind, int count, @Nullable Instant lastCollectedAt) {}

  public record Device(
      String platform, String appVersion, Instant registeredAt, Instant lastSeenAt) {}
}
