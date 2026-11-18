package com.learnrun.run;

import java.time.Instant;

public record CadenceSample(
    int seq, Instant at, double spm, CadenceSource source, Boolean estimated) {
  public CadenceSample {
    // 구버전 JSON에는 이 필드가 없다. 누락값만 기본 false로 읽고 명시적 null은 payload 검사가 거절한다.
    estimated = Boolean.TRUE.equals(estimated);
  }

  public CadenceSample(int seq, Instant at, double spm, CadenceSource source) {
    this(seq, at, spm, source, false);
  }
}
