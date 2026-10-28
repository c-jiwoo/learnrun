package com.learnrun.admin.users;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.lang.Nullable;

/**
 * contracts/openapi.yaml UserDetail(016 data-model 4절). 생년월일·경로 좌표·Google subject·토큰은 여기에 두지
 * 않는다(spec FR-009).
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
    int friendCount) {

  public record Consent(
      String kind, String textVersion, Instant agreedAt, @Nullable Instant withdrawnAt) {}

  public record Stage(int currentStageNumber, String axis, Instant reachedAt) {}

  public record Runs(
      int count, int completedCount, double totalDistanceMeters, @Nullable Instant lastStartedAt) {}

  public record Engagement(int currentStreak, int bestStreak, int totalXp) {}
}
