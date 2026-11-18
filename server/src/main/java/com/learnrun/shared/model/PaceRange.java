package com.learnrun.shared.model;

import com.learnrun.shared.json.Required;
import java.util.ArrayList;
import java.util.List;
import lombok.With;

/** 0 < fastSecPerKm <= slowSecPerKm */
@With
public record PaceRange(@Required double fastSecPerKm, @Required double slowSecPerKm) {
  public List<String> violations() {
    List<String> issues = new ArrayList<>();
    if (!Double.isFinite(fastSecPerKm) || fastSecPerKm <= 0) {
      issues.add("fastSecPerKm must be > 0");
    }
    if (!Double.isFinite(slowSecPerKm) || slowSecPerKm <= 0) {
      issues.add("slowSecPerKm must be > 0");
    }
    if (fastSecPerKm > slowSecPerKm) {
      issues.add("fastSecPerKm must be <= slowSecPerKm");
    }
    return issues;
  }
}
