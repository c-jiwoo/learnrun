package com.learnrun.run;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import org.springframework.lang.Nullable;

/**
 * 1.1.0 추적 구간(006 data-model 17절). 맞바람 구간(HEADWIND)과 그 전용 값(headingDegrees·headwindMps·announced)은
 * 저장하지 않는다(S15P31E104-622). 계약에 읽기용(deprecated)으로 남아 있어 구버전 앱이 보내도 받기만 하고 버리고, 이미 배포된 앱은 응답의 세 키를
 * 필수로 읽으므로 고정값(null·null·false)으로 내보낸다.
 */
@JsonIgnoreProperties(
    value = {"headingDegrees", "headwindMps", "announced"},
    allowGetters = true)
public record TrackSegment(
    int seq, TrackSegmentKind kind, Instant startedAt, @Nullable Instant endedAt) {

  /** 구버전 앱 호환용 고정값. */
  @Nullable
  @JsonProperty("headingDegrees")
  public Double headingDegrees() {
    return null;
  }

  /** 구버전 앱 호환용 고정값. */
  @Nullable
  @JsonProperty("headwindMps")
  public Double headwindMps() {
    return null;
  }

  /** 구버전 앱 호환용 고정값. */
  @JsonProperty("announced")
  public boolean announced() {
    return false;
  }
}
