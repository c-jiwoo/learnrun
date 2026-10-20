package com.learnrun.run;

import java.time.Instant;
import java.util.List;

public record ElevationProfile(String dataset, List<ElevationPoint> points, Instant fetchedAt) {
  public ElevationProfile {
    points = RunCollections.copyOrNull(points);
  }
}
