package com.learnrun.run;

import java.util.List;
import java.util.Objects;

public record RunBatch(String contractVersion, List<RunMutation> items) {
  // 필수 값이 빠지거나 null이면 본문을 읽지 못한 것으로 보고 400이다.
  public RunBatch {
    Objects.requireNonNull(contractVersion, "contractVersion");
    items = RunCollections.copyOrEmpty(Objects.requireNonNull(items, "items"));
  }
}
