package com.learnrun.run;

import java.util.Map;

public record Improvement(ImprovementKind kind, String phraseKey, Map<String, Double> numbers) {
  public Improvement {
    numbers = RunCollections.copyOrNull(numbers);
  }
}
