package com.learnrun.run;

import java.time.Instant;
import lombok.With;
import org.springframework.lang.Nullable;

@With
public record Pause(Instant startedAt, @Nullable Instant endedAt, PauseKind kind) {}
