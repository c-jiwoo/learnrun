package com.learnrun.run;

import java.time.Instant;

public record CadenceSample(int seq, Instant at, double spm, CadenceSource source) {}
