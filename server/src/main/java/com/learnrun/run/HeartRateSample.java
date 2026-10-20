package com.learnrun.run;

import java.time.Instant;

public record HeartRateSample(
    int seq, Instant at, int bpm, boolean trusted, HeartRateSource source) {}
