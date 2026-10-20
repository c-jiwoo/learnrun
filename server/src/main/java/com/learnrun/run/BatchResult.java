package com.learnrun.run;

import java.util.List;

public record BatchResult(List<BatchItemResult> results) {
  public BatchResult {
    results = List.copyOf(results);
  }
}
