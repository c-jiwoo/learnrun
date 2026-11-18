package com.learnrun.feedback.weekly.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.weekly.input.WeeklyReportInput;
import com.learnrun.feedback.weekly.summary.WeeklySummary;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.lang.Nullable;

/**
 * 주간 리포트 AI 글에 나와도 되는 숫자 집합(FR-016, contracts/feedback-provider.md "숫자 일치 허용 집합"). 입력 JSON의 모든 숫자를
 * 화면에 쓰는 표기로 바꿔 만든다. 거리는 km 소수 한 자리와 정수, 시간은 "N시간 M분"의 시·분과 전체 분, 비율은 % 정수, 페이스는 분:초다. 지지난주 대비
 * 차이(횟수·km· 시간)의 절댓값, 피로 신호·통증이 있었던 run 수, 흔한 {@code 1}·{@code 2}도 허용한다.
 *
 * <p>010 {@code AllowedNumbers}처럼 숫자 뒤 단위를 보고 같은 종류의 값과만 비교한다. 단위가 없는 숫자는 모든 값과 비교한다.
 */
public final class WeeklyAllowedNumbers {
  /** 문장 속 숫자 토큰과 바로 뒤 단위. */
  static final Pattern TOKEN =
      Pattern.compile(
          "(\\d+(?::\\d{2}){1,2}|\\d+(?:\\.\\d+)?)\\s*(km|bpm|spm|m|%|시간|분|초|회|번째|번|개|단계|스테이지)?");

  private enum Kind {
    KILOMETER,
    METER,
    PERCENT,
    HOUR,
    MINUTE,
    SECOND,
    COUNT,
    PLAIN
  }

  private final Map<Kind, Set<BigDecimal>> numbers = new EnumMap<>(Kind.class);
  private final Set<String> clockTimes = new HashSet<>();

  private WeeklyAllowedNumbers() {
    for (Kind kind : Kind.values()) {
      numbers.put(kind, new HashSet<>());
    }
  }

  public static WeeklyAllowedNumbers of(WeeklyReportInput input, ObjectMapper objectMapper) {
    WeeklyAllowedNumbers allowed = new WeeklyAllowedNumbers();
    allowed.count(1);
    allowed.count(2);
    allowed.walk("", objectMapper.valueToTree(input));
    WeeklySummary summary = input.summary();
    WeeklySummary.Previous previous = summary.previous();
    if (previous != null) {
      allowed.count(Math.abs(summary.runCount() - previous.runCount()));
      allowed.distance(Math.abs(summary.distanceMeters() - previous.distanceMeters()));
      allowed.duration(Math.abs(summary.movingMs() - previous.movingMs()));
    }
    allowed.count(
        (int) input.runs().stream().filter(line -> line.fatigueSignal().present()).count());
    allowed.count(
        (int)
            input.runs().stream()
                .filter(line -> line.checkIn() != null && line.checkIn().pain())
                .count());
    return allowed;
  }

  /** 문장에서 허용되지 않은 첫 숫자(단위 포함). 없으면 null. */
  @Nullable
  public String firstUnknown(String sentence) {
    Matcher matcher = TOKEN.matcher(sentence);
    while (matcher.find()) {
      String value = matcher.group(1);
      String unit = matcher.group(2);
      boolean known =
          value.contains(":")
              ? clockTimes.contains(value)
              : contains(kindOf(unit), normalize(new BigDecimal(value)));
      if (!known) {
        return unit == null ? value : value + unit;
      }
    }
    return null;
  }

  // 키 이름으로 값의 종류를 정한다. 배열 원소는 배열 키를 따른다.
  private void walk(String key, JsonNode node) {
    if (node.isObject()) {
      Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
      while (fields.hasNext()) {
        Map.Entry<String, JsonNode> field = fields.next();
        String child = "improvementEvidence".equals(key) ? key : field.getKey();
        walk(child, field.getValue());
      }
    } else if (node.isArray()) {
      node.forEach(element -> walk(key, element));
    } else if (node.isNumber()) {
      number(key, node.asDouble());
    }
  }

  private void number(String key, double value) {
    if (key.endsWith("DistanceMeters") || key.equals("distanceMeters")) {
      distance(value);
    } else if (key.endsWith("Ms")) {
      duration((long) value);
    } else if (key.endsWith("Sec")) {
      duration((long) value * 1000);
    } else if (key.contains("Ratio")) {
      ratio(value);
    } else if (key.contains("SecPerKm")) {
      pace(value);
    } else if (key.equals("improvementEvidence")) {
      plain(Kind.COUNT, value);
      plain(Kind.PERCENT, value);
      if (value >= 0 && value <= 1) {
        ratio(value);
      }
    } else if (key.endsWith("Percent")) {
      plain(Kind.PERCENT, value);
    } else {
      plain(Kind.COUNT, value);
      plain(Kind.PLAIN, value);
    }
  }

  private boolean contains(@Nullable Kind kind, BigDecimal value) {
    if (kind != null) {
      return numbers.get(kind).contains(value);
    }
    return numbers.values().stream().anyMatch(values -> values.contains(value));
  }

  @Nullable
  private static Kind kindOf(@Nullable String unit) {
    if (unit == null) {
      return null;
    }
    return switch (unit) {
      case "km" -> Kind.KILOMETER;
      case "m" -> Kind.METER;
      case "%" -> Kind.PERCENT;
      case "시간" -> Kind.HOUR;
      case "분" -> Kind.MINUTE;
      case "초" -> Kind.SECOND;
      case "bpm", "spm" -> Kind.PLAIN;
      default -> Kind.COUNT;
    };
  }

  private void count(int value) {
    add(Kind.COUNT, BigDecimal.valueOf(value));
  }

  // "N시간 M분"의 시·분, 전체 분(내림·반올림), 초, 분:초.
  private void duration(long millis) {
    long seconds = millis / 1000;
    long minutes = seconds / 60;
    add(Kind.HOUR, BigDecimal.valueOf(minutes / 60));
    add(Kind.MINUTE, BigDecimal.valueOf(minutes % 60));
    add(Kind.MINUTE, BigDecimal.valueOf(Math.round(seconds / 60.0) % 60));
    add(Kind.MINUTE, BigDecimal.valueOf(minutes));
    add(Kind.MINUTE, BigDecimal.valueOf(Math.round(seconds / 60.0)));
    add(Kind.SECOND, BigDecimal.valueOf(seconds));
    add(Kind.SECOND, BigDecimal.valueOf(seconds % 60));
    clockTimes.add(String.format("%d:%02d", minutes, seconds % 60));
  }

  // km 소수 한 자리와 정수(내림·반올림), m 정수.
  private void distance(double meters) {
    BigDecimal km = BigDecimal.valueOf(meters / 1000.0);
    add(Kind.KILOMETER, km.setScale(1, RoundingMode.HALF_UP));
    add(Kind.KILOMETER, km.setScale(0, RoundingMode.DOWN));
    add(Kind.KILOMETER, km.setScale(0, RoundingMode.HALF_UP));
    add(Kind.METER, BigDecimal.valueOf(Math.round(meters)));
  }

  private void pace(double secondsPerKm) {
    long seconds = Math.round(secondsPerKm);
    clockTimes.add(String.format("%d:%02d", seconds / 60, seconds % 60));
    add(Kind.MINUTE, BigDecimal.valueOf(seconds / 60));
    add(Kind.SECOND, BigDecimal.valueOf(seconds % 60));
  }

  private void ratio(double ratio) {
    add(Kind.PERCENT, BigDecimal.valueOf((long) Math.floor(ratio * 100)));
    add(Kind.PERCENT, BigDecimal.valueOf(Math.round(ratio * 100)));
  }

  private void plain(Kind kind, double value) {
    BigDecimal decimal = BigDecimal.valueOf(value);
    add(kind, decimal.setScale(1, RoundingMode.HALF_UP));
    add(kind, decimal.setScale(0, RoundingMode.DOWN));
    add(kind, decimal.setScale(0, RoundingMode.HALF_UP));
  }

  private void add(Kind kind, BigDecimal value) {
    numbers.get(kind).add(normalize(value));
  }

  private static BigDecimal normalize(BigDecimal value) {
    BigDecimal stripped = value.stripTrailingZeros();
    return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
  }
}
