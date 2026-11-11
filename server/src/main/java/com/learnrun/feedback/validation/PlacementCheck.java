package com.learnrun.feedback.validation;

import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.stage.JourneyKind;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.lang.Nullable;

/**
 * 첫 측정 배치 요약(018 US8, FR-045, research R25)을 본다. 입력에 placement가 없으면 지나간다. 있으면 아래 중 하나라도 해당하면 탈락이다.
 *
 * <ul>
 *   <li>"이렇게 정했어요"(shortfall)와 "1단계는"(next) 어디에도 1단계 목표 값이 없다. 거리는 km 소수 1·2자리, 시간·기록은 분이나 분 초로 본다.
 *   <li>1이 아닌 단계 번호를 말한다.
 *   <li>칸이 앞 칸을 가리키는 말("그 기록이면", "그래서" 등)로 시작한다. 칸마다 따로 읽혀야 한다.
 *   <li>늘리기·줄이기인데 "이렇게 정했어요"에 갈 수 있는 거리·기록이 없다(1단계 값만 말한 경우 포함).
 * </ul>
 *
 * 입력에 없는 숫자는 {@link NumberCheck}가 {@link AllowedNumbers}의 placement 값으로 본다.
 */
final class PlacementCheck implements SectionCheck {
  static final String PLACEMENT_MISMATCH = "PLACEMENT_MISMATCH";

  /** 칸 첫머리에 오면 앞 칸을 가리키는 표현. 공백을 뺀 형태로 비교한다. */
  static final List<String> DEICTIC_OPENINGS =
      List.of("그기록이면", "그기록으로", "이기록으로", "이기록이면", "그래서", "그러니", "따라서", "그러므로");

  private static final Pattern STAGE = Pattern.compile("(\\d+)\\s*단계");

  @Override
  public String name() {
    return "placement";
  }

  @Nullable
  @Override
  public SentenceCheck.Failure check(ReportOutputValidator.Sections sections, FeedbackInput input) {
    FeedbackInput.Placement placement = input.placement();
    if (placement == null) {
      return null;
    }
    for (String key : List.of("good", "shortfall", "next")) {
      String compact = ActionLexicon.compact(sections.get(key));
      for (String opening : DEICTIC_OPENINGS) {
        if (compact.startsWith(opening)) {
          return new SentenceCheck.Failure(PLACEMENT_MISMATCH, key + " 첫머리:" + opening);
        }
      }
      Matcher stage = STAGE.matcher(sections.get(key));
      while (stage.find()) {
        if (!"1".equals(stage.group(1))) {
          return new SentenceCheck.Failure(PLACEMENT_MISMATCH, key + " 단계:" + stage.group());
        }
      }
    }
    String body =
        ActionLexicon.compact(sections.shortfall()) + "|" + ActionLexicon.compact(sections.next());
    Set<String> goal = stage1Tokens(placement);
    if (goal.stream().noneMatch(token -> mentions(body, token))) {
      return new SentenceCheck.Failure(PLACEMENT_MISMATCH, "1단계 목표 없음:" + goal);
    }
    // 늘리기·줄이기는 "이렇게 정했어요"에 갈 수 있는 거리·기록을 말해야 한다. 그 자리에 1단계 값을 쓰면 여유를 둔 이유가 사라진다(Bug 513).
    Set<String> reachable = reachableTokens(placement);
    if (!reachable.isEmpty()) {
      String shortfall = ActionLexicon.compact(sections.shortfall());
      if (reachable.stream().noneMatch(token -> mentions(shortfall, token))) {
        return new SentenceCheck.Failure(PLACEMENT_MISMATCH, "갈 수 있는 값 없음:" + reachable);
      }
    }
    return null;
  }

  // 갈 수 있는 거리(늘리기)·기록(줄이기)을 쓸 수 있는 모양들. 버티기는 비어 있다.
  static Set<String> reachableTokens(FeedbackInput.Placement placement) {
    Set<String> tokens = new LinkedHashSet<>();
    if (placement.journeyKind() == JourneyKind.EXTEND
        && placement.reachableDistanceMeters() != null) {
      distance(tokens, placement.reachableDistanceMeters());
    } else if (placement.journeyKind() == JourneyKind.REDUCE
        && placement.reachableTimeMs() != null) {
      long millis = placement.reachableTimeMs();
      duration(tokens, millis);
      // "68분쯤"처럼 어림한 분도 받는다.
      for (long minutes : new long[] {millis / 60_000, Math.round(millis / 60_000.0)}) {
        tokens.add(minutes + "분");
        if (minutes >= 60) {
          tokens.add(minutes / 60 + "시간" + (minutes % 60 == 0 ? "" : minutes % 60 + "분"));
        }
      }
    }
    return tokens;
  }

  // 숫자 경계를 본다. 목표가 4km일 때 "14km"·"0.4km"를, 4분일 때 "24분"·"4분30초"를 목표로 치지 않는다.
  static boolean mentions(String body, String token) {
    return Pattern.compile("(?<![0-9.:])" + Pattern.quote(token) + "(?![0-9])")
        .matcher(body)
        .find();
  }

  // 1단계 목표를 문장에 쓸 수 있는 모양들(공백 없음).
  static Set<String> stage1Tokens(FeedbackInput.Placement placement) {
    Set<String> tokens = new LinkedHashSet<>();
    // 줄이기는 1단계 거리가 고정 거리라 기록만, 늘리기는 1단계 시간이 고정 시간이라 거리만, 버티기는 그 축의 값만 본다.
    if (placement.stage1TargetTimeMs() != null) {
      duration(tokens, placement.stage1TargetTimeMs());
      return tokens;
    }
    Double meters = placement.stage1DistanceMeters();
    if (meters != null) {
      distance(tokens, meters);
      return tokens;
    }
    duration(tokens, placement.stage1DurationMs());
    return tokens;
  }

  // 거리: km 소수 1·2자리(반올림·내림)와 m 정수.
  private static void distance(Set<String> tokens, double meters) {
    BigDecimal km = BigDecimal.valueOf(meters / 1000.0);
    for (int scale = 1; scale <= 2; scale++) {
      for (RoundingMode mode : List.of(RoundingMode.HALF_UP, RoundingMode.DOWN)) {
        String text = km.setScale(scale, mode).toPlainString();
        tokens.add(text + "km");
        tokens.add(new BigDecimal(text).stripTrailingZeros().toPlainString() + "km");
      }
    }
    tokens.add(Math.round(meters) + "m");
  }

  private static void duration(Set<String> tokens, @Nullable Long millis) {
    if (millis == null) {
      return;
    }
    for (long seconds : new long[] {millis / 1000, Math.round(millis / 1000.0)}) {
      long minutes = seconds / 60;
      long rest = seconds % 60;
      if (rest == 0) {
        tokens.add(minutes + "분");
      } else {
        tokens.add(minutes + "분" + rest + "초");
        tokens.add(minutes + ":" + String.format("%02d", rest));
      }
      if (seconds >= 3600) {
        tokens.add(seconds / 3600 + "시간" + (seconds % 3600) / 60 + "분");
      }
    }
  }
}
