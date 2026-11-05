package com.learnrun.feedback.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.run.ImprovementKind;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * {@code feedback/report-lexicon-v1.json}(018 research R2 8~10단계). "아쉬운 점" 중립·반대 표현, "잘한 점" 주장 표현과
 * 입력 조건, 인터벌 페이스 흔들림 표현을 담는다. 표현은 공백을 지운 형태로 갖고 있다.
 */
final class ReportLexicon {
  static final String CLASSPATH = "/feedback/report-lexicon-v1.json";

  /** "잘한 점" 주장에 필요한 입력 조건. */
  enum Claim {
    PASSED,
    COMPLETED,
    CHECK_IN,
    IN_RANGE
  }

  private final String version;
  private final List<String> neutral;
  private final List<String> neutralEndings;
  private final int notContradictionWindow;
  private final List<String> notContradictionMarkers;
  private final Map<ImprovementKind, List<String>> contradictions;
  private final Map<Claim, List<String>> goodClaims;
  private final List<String> intervalPaceWavering;

  private ReportLexicon(JsonNode root) {
    this.version = root.get("version").asText();
    this.neutral = phrases(root.at("/shortfall/neutral"));
    this.neutralEndings = phrases(root.at("/shortfall/neutralEndings"));
    this.notContradictionWindow = root.at("/shortfall/notContradictionWindow").asInt();
    this.notContradictionMarkers = phrases(root.at("/shortfall/notContradictionMarkers"));
    Map<ImprovementKind, List<String>> byKind = new EnumMap<>(ImprovementKind.class);
    root.at("/shortfall/contradictions")
        .fields()
        .forEachRemaining(
            entry ->
                byKind.put(ImprovementKind.valueOf(entry.getKey()), phrases(entry.getValue())));
    this.contradictions = Map.copyOf(byKind);
    Map<Claim, List<String>> claims = new EnumMap<>(Claim.class);
    root.at("/goodClaims")
        .fields()
        .forEachRemaining(
            entry -> claims.put(Claim.valueOf(entry.getKey()), phrases(entry.getValue())));
    this.goodClaims = Map.copyOf(claims);
    this.intervalPaceWavering = phrases(root.at("/intervalPaceWavering"));
  }

  static ReportLexicon load(ObjectMapper objectMapper) {
    try (InputStream in = ReportLexicon.class.getResourceAsStream(CLASSPATH)) {
      if (in == null) {
        throw new IllegalStateException(CLASSPATH + "가 없다");
      }
      return new ReportLexicon(objectMapper.readTree(in));
    } catch (IOException e) {
      throw new UncheckedIOException(CLASSPATH + "를 읽지 못했다", e);
    }
  }

  String version() {
    return version;
  }

  /** 고칠 점이 NONE일 때만 허용하는 "아쉬운 점 없음" 표현. */
  List<String> neutral() {
    return neutral;
  }

  /** 중립 표현 뒤에 붙어 문장을 끝내는 어미(공백 없는 형태, 빈 문자열 포함). */
  List<String> neutralEndings() {
    return neutralEndings;
  }

  /** 반대 표현 뒤에서 부정·대조 표현을 찾는 글자 수. */
  int notContradictionWindow() {
    return notContradictionWindow;
  }

  /** 반대 표현 바로 뒤에 오면 반대 사실로 보지 않는 부정·대조 표현. */
  List<String> notContradictionMarkers() {
    return notContradictionMarkers;
  }

  /** 이 고칠 점에서 "아쉬운 점" 칸에 나오면 반대 사실이 되는 표현. */
  List<String> contradictions(ImprovementKind kind) {
    return contradictions.getOrDefault(kind, List.of());
  }

  Map<Claim, List<String>> goodClaims() {
    return goodClaims;
  }

  List<String> intervalPaceWavering() {
    return intervalPaceWavering;
  }

  private static List<String> phrases(JsonNode node) {
    List<String> values = new ArrayList<>();
    node.forEach(item -> values.add(ActionLexicon.compact(item.asText())));
    return values.stream().distinct().toList();
  }
}
