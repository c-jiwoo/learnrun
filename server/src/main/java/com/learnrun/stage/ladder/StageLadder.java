package com.learnrun.stage.ladder;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.Instant;
import java.util.UUID;

public record StageLadder(
    @JsonUnwrapped StageLadderCreate value, UUID userId, long revision, Instant updatedAt) {}
