package com.learnrun.elevation;

import com.learnrun.shared.json.Required;
import java.util.List;

/**
 * 경로를 누적 거리 10m 간격으로 뽑은 점(contracts/openapi.yaml ElevationLookupRequest). runId·시각은 받지 않는다. 좌표가 로그에
 * 찍히지 않도록 toString에는 점 개수만 넣는다.
 */
public record ElevationLookupRequest(@Required List<LatLng> points) {
  @Override
  public String toString() {
    return "ElevationLookupRequest[points=" + points.size() + "]";
  }
}
