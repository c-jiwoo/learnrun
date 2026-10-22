package com.learnrun.elevation;

import com.learnrun.shared.json.Required;

/** 경로 표본 점. 좌표가 로그에 찍히지 않도록 toString에 값을 넣지 않는다. */
public record LatLng(@Required double latitude, @Required double longitude) {
  @Override
  public String toString() {
    return "LatLng[REDACTED]";
  }
}
