package com.learnrun.run.report;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/** 앱과 같은 report-rules.json에서 서버 판정 검사에 필요한 목표 기록 조건을 읽는다. */
@Component
public final class ReportValidationRules {
  private final boolean recordChallengeRequiresTargetTime;

  public ReportValidationRules(
      ObjectMapper mapper, @Value("classpath:rules/report-rules.json") Resource resource) {
    try (InputStream input = resource.getInputStream()) {
      JsonNode root = mapper.readTree(input);
      JsonNode flag = root == null ? null : root.get("recordChallengeRequiresTargetTime");
      if (flag == null || !flag.isBoolean()) {
        throw new IllegalStateException(
            "report-rules.json의 recordChallengeRequiresTargetTime은 boolean 필수값입니다");
      }
      recordChallengeRequiresTargetTime = flag.booleanValue();
    } catch (IOException e) {
      throw new UncheckedIOException("report-rules.json을 읽지 못했습니다", e);
    }
  }

  public boolean recordChallengeRequiresTargetTime() {
    return recordChallengeRequiresTargetTime;
  }
}
