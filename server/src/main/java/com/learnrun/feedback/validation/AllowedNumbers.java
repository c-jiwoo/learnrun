package com.learnrun.feedback.validation;

import com.learnrun.feedback.input.FeedbackInput;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.lang.Nullable;

/**
 * 문장에 나와도 되는 숫자 집합(research R6 "허용 숫자 집합"). 입력의 모든 수치를 화면에 쓰는 표현으로 바꿔 만든다. 시간은 분 정수(내림·반올림)와
 * 초(내림·반올림), 거리는 km 소수 1자리와 정수, 비율은 % 정수와 소수 1자리, 페이스는 분:초와 분, 단계 번호·순번·구간 서수와 흔한 {@code 1}·{@code
 * 2}는 허용한다.
 *
 * <p>숫자 뒤 단위(km·m·%·분·초·bpm)를 보고 같은 종류의 값과만 비교한다. 목표 페이스 7분이 있다고 "7km"가 통과하면 안 되기 때문이다. 단위가 없는 숫자는
 * 모든 값과 비교한다.
 */
final class AllowedNumbers {
  /** 문장 속 숫자 토큰과 바로 뒤 단위. {@code 6:30}, {@code 1:05:20}, {@code 5.0km}, {@code 92%}. */
  static final Pattern TOKEN =
      Pattern.compile("(\\d+(?::\\d{2}){1,2}|\\d+(?:\\.\\d+)?)\\s*(km|bpm|m|%|분|초)?");

  private enum Kind {
    KILOMETER,
    METER,
    PERCENT,
    MINUTE,
    SECOND,
    BPM,
    COUNT
  }

  private final Map<Kind, Set<BigDecimal>> numbers = new EnumMap<>(Kind.class);
  private final Set<String> clockTimes = new HashSet<>();

  private AllowedNumbers() {
    for (Kind kind : Kind.values()) {
      numbers.put(kind, new HashSet<>());
    }
  }

  static AllowedNumbers of(FeedbackInput input) {
    AllowedNumbers allowed = new AllowedNumbers();
    allowed.count(1);
    allowed.count(2);
    // "처음 1km"처럼 흔히 쓰는 표현
    allowed.add(Kind.KILOMETER, BigDecimal.ONE);
    allowed.count(input.stageNumber());
    allowed.count(input.stageRunOrdinal());
    allowed.count(input.perceivedExertion());
    if (input.checkIn() != null) {
      allowed.count(input.checkIn().fatigue());
    }
    allowed.duration(input.goalDurationMs());
    allowed.duration(input.goalTargetTimeMs());
    allowed.duration(input.movingMs());
    allowed.distance(input.goalDistanceMeters());
    allowed.distance(input.distanceMeters());
    allowed.pace(input.targetPaceFastSecPerKm());
    allowed.pace(input.targetPaceSlowSecPerKm());
    List<Double> splits = input.gapSplitPacesSecPerKm();
    for (int i = 0; i < splits.size(); i++) {
      allowed.pace(splits.get(i));
      // n번째 구간, n km 지점
      allowed.count(i + 1);
      allowed.add(Kind.KILOMETER, BigDecimal.valueOf(i + 1));
    }
    allowed.plain(Kind.COUNT, input.cadenceAvgSpm());
    allowed.plain(Kind.COUNT, input.cadenceEarlySpm());
    allowed.plain(Kind.COUNT, input.cadenceLateSpm());
    allowed.ratio(input.inRangeTimeRatio());
    allowed.plain(Kind.PERCENT, input.heartRateDriftPercent());
    allowed.duration(input.overloadMs());
    for (FeedbackInput.FatigueSignal signal : input.fatigueSignals()) {
      allowed.duration(signal.startOffsetSec() * 1000L);
    }
    allowed.count(input.fatigueSignals().size());
    // 018 US7 추천 이유: 도전 기준 비율과 "체감 강도 4~5" 같은 억제 기준 숫자
    if (input.challengeThresholdPercent() != null) {
      allowed.add(Kind.PERCENT, BigDecimal.valueOf(input.challengeThresholdPercent()));
      allowed.count(input.challengeThresholdPercent());
    }
    if (input.recommendationReasons().contains("RPE_HIGH")
        || input.recommendationReasons().contains("CHECKIN_FATIGUE_HIGH")) {
      allowed.count(4);
      allowed.count(5);
    }
    // 018 T118 결과 수준 안내 이유: 안내 단계, 오늘 값과 그 단계 목표. 근거 거리는 차이가 작아 km 소수 2자리도 받는다(4.32km·4.30km).
    FeedbackInput.LevelGuidance level = input.levelGuidance();
    if (level != null) {
      allowed.count(level.stageNumber());
      allowed.duration(level.todayDurationMs());
      allowed.duration(level.stageGoalDurationMs());
      allowed.duration(level.stageGoalTargetTimeMs());
      allowed.preciseDistance(level.todayDistanceMeters());
      allowed.preciseDistance(level.stageGoalDistanceMeters());
    }
    // 018 US8 첫 측정 배치 요약: 측정 값, 갈 수 있는 거리·기록, 1단계 목표와 범위, 걷기 기준. 1단계 거리는 km 소수 2자리로 말한다(3.97km).
    FeedbackInput.Placement placement = input.placement();
    if (placement != null) {
      allowed.duration(placement.fixedDurationMs());
      allowed.duration(placement.measuredSustainedMs());
      allowed.duration(placement.reachableTimeMs());
      allowed.duration(placement.stage1DurationMs());
      allowed.duration(placement.stage1TargetTimeMs());
      allowed.preciseDistance(placement.fixedDistanceMeters());
      allowed.preciseDistance(placement.measuredDistanceMeters());
      allowed.preciseDistance(placement.reachableDistanceMeters());
      allowed.preciseDistance(placement.stage1DistanceMeters());
      allowed.pace(placement.stage1PaceFastSecPerKm());
      allowed.pace(placement.stage1PaceSlowSecPerKm());
      allowed.pace(placement.walkingPaceSecPerKm());
    }
    input
        .improvementEvidence()
        .values()
        .forEach(
            value -> {
              allowed.plain(Kind.COUNT, value);
              allowed.plain(Kind.PERCENT, value);
              if (value != null && value >= 0 && value <= 1) {
                allowed.ratio(value);
              }
            });
    return allowed;
  }

  /** 문장에서 허용되지 않은 첫 숫자(단위 포함). 없으면 null. */
  @Nullable
  String firstUnknown(String sentence) {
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
      case "분" -> Kind.MINUTE;
      case "초" -> Kind.SECOND;
      case "bpm" -> Kind.BPM;
      default -> null;
    };
  }

  private void count(@Nullable Integer value) {
    if (value != null) {
      add(Kind.COUNT, BigDecimal.valueOf(value));
    }
  }

  // 분 단위 내림·반올림, 초, 분:초·시:분:초. 초는 내림과 반올림 둘 다 받는다(187.7초 → 3분 7초·3분 8초, 018 T030 실측).
  private void duration(@Nullable Long millis) {
    if (millis == null) {
      return;
    }
    durationSeconds(millis / 1000);
    durationSeconds(Math.round(millis / 1000.0));
  }

  private void durationSeconds(long seconds) {
    add(Kind.MINUTE, BigDecimal.valueOf(seconds / 60));
    add(Kind.MINUTE, BigDecimal.valueOf(Math.round(seconds / 60.0)));
    add(Kind.SECOND, BigDecimal.valueOf(seconds));
    add(Kind.SECOND, BigDecimal.valueOf(seconds % 60));
    clockTimes.add(clock(seconds));
    if (seconds >= 3600) {
      clockTimes.add(
          String.format("%d:%02d:%02d", seconds / 3600, (seconds % 3600) / 60, seconds % 60));
    }
  }

  // km 소수 1자리와 정수(내림·반올림), m 정수.
  private void distance(@Nullable Double meters) {
    if (meters == null) {
      return;
    }
    BigDecimal km = BigDecimal.valueOf(meters / 1000.0);
    add(Kind.KILOMETER, km.setScale(1, RoundingMode.HALF_UP));
    add(Kind.KILOMETER, km.setScale(0, RoundingMode.DOWN));
    add(Kind.KILOMETER, km.setScale(0, RoundingMode.HALF_UP));
    add(Kind.METER, BigDecimal.valueOf(Math.round(meters)));
  }

  // km 소수 1자리·정수에 더해 소수 2자리(내림·반올림)까지.
  private void preciseDistance(@Nullable Double meters) {
    if (meters == null) {
      return;
    }
    distance(meters);
    BigDecimal km = BigDecimal.valueOf(meters / 1000.0);
    add(Kind.KILOMETER, km.setScale(2, RoundingMode.HALF_UP));
    add(Kind.KILOMETER, km.setScale(2, RoundingMode.DOWN));
  }

  // 1km당 초 → 분:초, 분, 초.
  private void pace(@Nullable Double secondsPerKm) {
    if (secondsPerKm == null) {
      return;
    }
    long seconds = Math.round(secondsPerKm);
    clockTimes.add(clock(seconds));
    add(Kind.MINUTE, BigDecimal.valueOf(seconds / 60));
    add(Kind.SECOND, BigDecimal.valueOf(seconds % 60));
  }

  // 0~1 비율 → % 정수(내림·반올림)와 소수 1자리(0.6468 → 64.7%, 018 T030 실측).
  private void ratio(@Nullable Double ratio) {
    if (ratio == null) {
      return;
    }
    add(Kind.PERCENT, BigDecimal.valueOf((long) Math.floor(ratio * 100)));
    add(Kind.PERCENT, BigDecimal.valueOf(Math.round(ratio * 100)));
    add(Kind.PERCENT, BigDecimal.valueOf(ratio * 100).setScale(1, RoundingMode.HALF_UP));
  }

  // 값 그대로(정수 내림·반올림과 소수 1자리).
  private void plain(Kind kind, @Nullable Double value) {
    if (value == null) {
      return;
    }
    BigDecimal decimal = BigDecimal.valueOf(value);
    add(kind, decimal.setScale(1, RoundingMode.HALF_UP));
    add(kind, decimal.setScale(0, RoundingMode.DOWN));
    add(kind, decimal.setScale(0, RoundingMode.HALF_UP));
  }

  private void add(Kind kind, BigDecimal value) {
    numbers.get(kind).add(normalize(value));
  }

  private static String clock(long seconds) {
    return String.format("%d:%02d", seconds / 60, seconds % 60);
  }

  private static BigDecimal normalize(BigDecimal value) {
    BigDecimal stripped = value.stripTrailingZeros();
    return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
  }
}
