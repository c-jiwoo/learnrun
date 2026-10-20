package com.learnrun.run;

import java.time.Instant;
import java.util.UUID;
import org.springframework.lang.Nullable;

public record VoiceLog(
    Instant at,
    String phraseKey,
    String text,
    @Nullable UUID triggerSignalId,
    boolean metronomeRequested,
    String ruleVersion) {}
