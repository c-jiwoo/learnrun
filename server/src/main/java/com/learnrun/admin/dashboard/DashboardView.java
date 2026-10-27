package com.learnrun.admin.dashboard;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.lang.Nullable;

/** contracts/openapi.yaml Dashboard. */
public record DashboardView(List<Metric> metrics) {

  public enum Status {
    OK,
    ERROR
  }

  /**
   * @param unit {@code count} 또는 {@code percent}. 웹은 label·unit을 그대로 그린다.
   * @param value 계산할 데이터가 없거나 실패하면 null이다.
   */
  public record Metric(
      String key,
      String label,
      String unit,
      LocalDate from,
      LocalDate to,
      @Nullable Double value,
      Status status,
      Instant computedAt) {}
}
