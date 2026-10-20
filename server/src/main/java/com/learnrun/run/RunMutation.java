package com.learnrun.run;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.shared.event.RunSection;
import java.util.Objects;
import java.util.UUID;
import lombok.With;

/** payload는 section에 따라 schema가 달라 JsonNode로 받고 {@link RunPayloadValidator}가 타입으로 바꾼다. */
@With
public record RunMutation(
    UUID mutationId,
    UUID runId,
    RunSection section,
    @JsonProperty(required = true) long baseRevision,
    JsonNode payload) {
  // 필수 값이 빠지거나 null이면 본문을 읽지 못한 것으로 보고 400이다.
  public RunMutation {
    Objects.requireNonNull(mutationId, "mutationId");
    Objects.requireNonNull(runId, "runId");
    Objects.requireNonNull(section, "section");
    Objects.requireNonNull(payload, "payload");
  }
}
