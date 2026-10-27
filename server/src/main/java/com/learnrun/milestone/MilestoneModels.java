package com.learnrun.milestone;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.learnrun.shared.json.Required;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.lang.Nullable;

public final class MilestoneModels {
  private MilestoneModels() {}

  public enum Action {
    CREATE,
    MARK_CELEBRATED
  }

  public record Batch(@Required String contractVersion, @Required List<Mutation> items) {}

  public record Mutation(
      @Required UUID mutationId,
      @Required Action action,
      @Nullable Create create,
      @Nullable String targetKey,
      @Nullable Instant celebratedAt) {}

  public record Create(
      @Required UUID id,
      @Required String targetKey,
      @Required String catalogVersion,
      @Required UUID runId,
      @JsonProperty(required = true) double cumulativeBeforeMeters,
      @JsonProperty(required = true) double cumulativeAfterMeters,
      @Required Instant reachedAt) {}

  public record View(
      UUID id,
      String targetKey,
      String catalogVersion,
      UUID runId,
      double cumulativeBeforeMeters,
      double cumulativeAfterMeters,
      Instant reachedAt,
      @Nullable Instant celebratedAt,
      long revision,
      Instant updatedAt) {}

  public record Page(List<View> items, String nextCursor, boolean hasMore) {}
}
