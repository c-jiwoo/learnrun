package com.learnrun.feedback.weekly.input;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code feedback/weekly-input-items-v1.json}(research R8). 주간 입력 요약 항목 경로와 항목마다의 동의 근거, 그 근거가 된
 * 001 {@code AI_FEEDBACK} 동의 문구 버전을 담는다.
 *
 * @param consentBasis 항목 경로 → 동의 근거. {@code NON_HEALTH}이거나 {@code input-items-v1:...}이다
 */
public record WeeklyInputItemsFile(
    String version, String consentTextVersion, Map<String, String> consentBasis) {
  public static final String CLASSPATH = "/feedback/weekly-input-items-v1.json";

  public WeeklyInputItemsFile {
    consentBasis = Collections.unmodifiableMap(new LinkedHashMap<>(consentBasis));
  }

  public List<String> keys() {
    return new ArrayList<>(consentBasis.keySet());
  }

  public static WeeklyInputItemsFile load(ObjectMapper objectMapper) {
    try (InputStream in = WeeklyInputItemsFile.class.getResourceAsStream(CLASSPATH)) {
      if (in == null) {
        throw new IllegalStateException(CLASSPATH + "가 없다");
      }
      JsonNode root = objectMapper.readTree(in);
      Map<String, String> basis = new LinkedHashMap<>();
      root.get("items")
          .forEach(item -> basis.put(item.get("key").asText(), item.get("consentBasis").asText()));
      return new WeeklyInputItemsFile(
          root.get("version").asText(), root.get("consentTextVersion").asText(), basis);
    } catch (IOException e) {
      throw new UncheckedIOException(CLASSPATH + "를 읽지 못했다", e);
    }
  }
}
