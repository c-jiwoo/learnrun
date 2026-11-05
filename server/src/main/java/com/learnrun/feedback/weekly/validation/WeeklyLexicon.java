package com.learnrun.feedback.weekly.validation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.stage.RunKind;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;

/**
 * {@code feedback/weekly-lexicon-v1.json}(research R9). 표현은 공백을 뺀 문장과 비교한다.
 *
 * @param comparison 지지난주 값이 없을 때 쓰면 안 되는 비교 표현
 * @param heartRate 워치를 찬 run이 없을 때 쓰면 안 되는 심박 표현
 * @param kinds 계획에서 배치 종류를 가리키는 표현
 * @param firstChallenge 첫 러닝부터 기록 도전을 권하는 정규식
 * @param countWords 횟수를 말하는 한글 표현과 그 수
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record WeeklyLexicon(
    String version,
    List<String> comparison,
    List<String> heartRate,
    Map<RunKind, List<String>> kinds,
    List<String> firstChallenge,
    Map<String, Integer> countWords) {
  static final String RESOURCE = "feedback/weekly-lexicon-v1.json";

  static WeeklyLexicon load(ObjectMapper objectMapper) {
    try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
      return objectMapper.readValue(in, WeeklyLexicon.class);
    } catch (IOException e) {
      throw new UncheckedIOException("주간 검사 표현 목록을 읽지 못했다: " + RESOURCE, e);
    }
  }
}
