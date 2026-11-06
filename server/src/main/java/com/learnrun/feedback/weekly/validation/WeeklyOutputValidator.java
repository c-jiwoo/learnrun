package com.learnrun.feedback.weekly.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.feedback.validation.SharedSentenceChecks;
import com.learnrun.feedback.weekly.WeeklyReportProperties;
import com.learnrun.feedback.weekly.input.WeeklyReportInput;
import com.learnrun.feedback.weekly.summary.WeeklyPick;
import com.learnrun.run.RecommendationKind;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.stage.RunKind;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * 주간 리포트 AI 글을 사용자에게 보이기 전에 검사한다(FR-016·FR-019~FR-021·FR-024, research R9). 아래 순서로 보고 처음 실패한 검사의
 * 사유만 남긴다. 한 섹션이라도 걸리면 AI 글 전체를 버린다. 수치 요약·짚어보기 카드는 검사와 관계없이 남는다(FR-025).
 *
 * <ol>
 *   <li>JSON 모양·섹션 구성(입력의 짚어보기 구성과 같은지)·섹션별 문장 수: {@code FORMAT}·{@code EMPTY}·{@code
 *       SECTION_MISMATCH}
 *   <li>문장별·전체 길이: {@code TOO_LONG}·{@code TOO_LONG_TOTAL}
 *   <li>언어·코치 규칙·통증 원인(010 검사 재사용)
 *   <li>숫자 일치: {@code NUMBER_MISMATCH}
 *   <li>비교 기준 없는 비교: {@code COMPARISON_WITHOUT_BASE}
 *   <li>워치 없는 심박: {@code HEART_RATE_WITHOUT_WATCH}
 *   <li>다음 주 계획(빈도 초과·배치에 없는 종류·추천 없는 첫 러닝 기록 도전): {@code PLAN_MISMATCH}
 * </ol>
 */
@Component
public class WeeklyOutputValidator {
  /** 주간 검사 규칙 버전(FR-033의 판정 기준 버전). 검사 단계·lexicon·임계값을 바꾸면 올린다. */
  public static final String VERSION = "weekly-validator-v1";

  static final String FORMAT = "FORMAT";
  static final String EMPTY = "EMPTY";
  static final String SECTION_MISMATCH = "SECTION_MISMATCH";
  static final String TOO_LONG = "TOO_LONG";
  static final String TOO_LONG_TOTAL = "TOO_LONG_TOTAL";
  static final String NUMBER_MISMATCH = "NUMBER_MISMATCH";
  static final String COMPARISON_WITHOUT_BASE = "COMPARISON_WITHOUT_BASE";
  static final String HEART_RATE_WITHOUT_WATCH = "HEART_RATE_WITHOUT_WATCH";
  static final String PLAN_MISMATCH = "PLAN_MISMATCH";

  private static final Pattern WHITESPACE = Pattern.compile("\\s+");
  // "3번째"는 순번이라 횟수로 보지 않는다.
  private static final Pattern COUNT = Pattern.compile("(\\d+)\\s*(?:번|회)(?!째)");

  private final ObjectMapper objectMapper;
  private final SharedSentenceChecks sharedChecks;
  private final WeeklyLexicon lexicon;
  private final List<Pattern> firstChallenge;
  private final int maxSentenceLength;
  private final int maxTotalLength;

  @Autowired
  public WeeklyOutputValidator(
      ObjectMapper objectMapper, CoachRules coachRules, WeeklyReportProperties properties) {
    this.objectMapper = objectMapper;
    this.sharedChecks = SharedSentenceChecks.standard(objectMapper, coachRules);
    this.lexicon = WeeklyLexicon.load(objectMapper);
    this.firstChallenge = lexicon.firstChallenge().stream().map(Pattern::compile).toList();
    this.maxSentenceLength = properties.maxSentenceLength();
    this.maxTotalLength = properties.maxTotalLength();
  }

  /** provider 원문까지 보고 검사한다. 원문이 비었으면 형식 오류가 아니라 빈 응답이다. */
  public WeeklyValidationOutcome validate(
      @Nullable String rawText, @Nullable ProviderOutput output, WeeklyReportInput input) {
    List<String> passed = new ArrayList<>();
    if (output == null && (rawText == null || rawText.isBlank())) {
      return new WeeklyValidationOutcome.Rejected(EMPTY, "빈 응답", passed);
    }
    if (!(output instanceof ProviderOutput.Weekly weekly)) {
      return new WeeklyValidationOutcome.Rejected(
          FORMAT, "JSON {summary, picks, trends, plan}을 찾지 못함", passed);
    }
    Sections sections =
        new Sections(
            normalize(weekly.summary()),
            weekly.best() == null ? null : normalize(weekly.best()),
            weekly.worst() == null ? null : normalize(weekly.worst()),
            normalize(weekly.trends()),
            normalize(weekly.plan()));
    if (sections.all().anyMatch(String::isEmpty)) {
      return new WeeklyValidationOutcome.Rejected(EMPTY, "빈 문장", passed);
    }
    String shape = shapeMismatch(weekly, sections, input);
    if (shape != null) {
      return new WeeklyValidationOutcome.Rejected(SECTION_MISMATCH, shape, passed);
    }
    String count = countMismatch(sections);
    if (count != null) {
      return new WeeklyValidationOutcome.Rejected(FORMAT, count, passed);
    }
    passed.add("format");
    List<String> all = sections.all().toList();
    for (String sentence : all) {
      int length = length(sentence);
      if (length > maxSentenceLength) {
        return new WeeklyValidationOutcome.Rejected(TOO_LONG, length + "자", passed);
      }
    }
    int total = all.stream().mapToInt(WeeklyOutputValidator::length).sum();
    if (total > maxTotalLength) {
      return new WeeklyValidationOutcome.Rejected(TOO_LONG_TOTAL, "전체 " + total + "자", passed);
    }
    passed.add("length");
    SharedSentenceChecks.Violation violation = sharedChecks.firstViolation(all);
    if (violation != null) {
      return new WeeklyValidationOutcome.Rejected(violation.reason(), violation.detail(), passed);
    }
    passed.addAll(sharedChecks.names());
    WeeklyAllowedNumbers allowed = WeeklyAllowedNumbers.of(input, objectMapper);
    for (String sentence : all) {
      String unknown = allowed.firstUnknown(sentence);
      if (unknown != null) {
        return new WeeklyValidationOutcome.Rejected(NUMBER_MISMATCH, unknown, passed);
      }
    }
    passed.add("number");
    if (input.summary().previous() == null) {
      String word = firstContained(all, lexicon.comparison());
      if (word != null) {
        return new WeeklyValidationOutcome.Rejected(COMPARISON_WITHOUT_BASE, word, passed);
      }
    }
    passed.add("comparison");
    if (!input.hasWatchRuns()) {
      String word = firstContained(all, lexicon.heartRate());
      if (word != null) {
        return new WeeklyValidationOutcome.Rejected(HEART_RATE_WITHOUT_WATCH, word, passed);
      }
    }
    passed.add("heartRate");
    String plan = planMismatch(sections.plan(), input.plan());
    if (plan != null) {
      return new WeeklyValidationOutcome.Rejected(PLAN_MISMATCH, plan, passed);
    }
    passed.add("plan");
    return new WeeklyValidationOutcome.Passed(
        new WeeklyAiSections(
            sections.summary(),
            sections.best() == null
                ? null
                : new WeeklyAiSections.Picks(sections.best(), sections.worst()),
            sections.trends(),
            sections.plan()),
        passed);
  }

  // 입력의 짚어보기 구성과 응답 섹션이 같아야 한다. 후보가 하나(ONLY)면 best만 쓴다.
  @Nullable
  private static String shapeMismatch(
      ProviderOutput.Weekly weekly, Sections sections, WeeklyReportInput input) {
    boolean expectPicks = !input.picks().isEmpty();
    boolean expectWorst =
        input.picks().stream().anyMatch(pick -> pick.role() == WeeklyPick.Role.WORST);
    if (!expectPicks && weekly.picksPresent()) {
      return "picks가 없어야 하는데 있음";
    }
    if (expectPicks && sections.best() == null) {
      return "picks.best가 없음";
    }
    if (expectWorst && sections.worst() == null) {
      return "picks.worst가 없음";
    }
    if (!expectWorst && sections.worst() != null) {
      return "picks.worst가 없어야 하는데 있음";
    }
    return null;
  }

  @Nullable
  private static String countMismatch(Sections sections) {
    if (outside(sections.summary(), 1, 2)) return "summary " + sections.summary().size() + "문장";
    if (sections.best() != null && outside(sections.best(), 1, 2))
      return "picks.best " + sections.best().size() + "문장";
    if (sections.worst() != null && outside(sections.worst(), 1, 2))
      return "picks.worst " + sections.worst().size() + "문장";
    if (outside(sections.trends(), 2, 3)) return "trends " + sections.trends().size() + "문장";
    if (outside(sections.plan(), 2, 3)) return "plan " + sections.plan().size() + "문장";
    return null;
  }

  // 빈도보다 많은 횟수, 기본 배치에 없는 종류, 추천이 기록 도전이 아닌데 첫 러닝부터 기록 도전(FR-020).
  @Nullable
  private String planMismatch(List<String> sentences, WeeklyReportInput.Plan plan) {
    for (String sentence : sentences) {
      String compact = compact(sentence);
      if (plan.weeklyFrequency() != null) {
        Matcher matcher = COUNT.matcher(sentence);
        while (matcher.find()) {
          if (Integer.parseInt(matcher.group(1)) > plan.weeklyFrequency()) {
            return "빈도 " + plan.weeklyFrequency() + "에 " + matcher.group();
          }
        }
        for (Map.Entry<String, Integer> word : lexicon.countWords().entrySet()) {
          if (word.getValue() > plan.weeklyFrequency() && countWord(compact, word.getKey())) {
            return "빈도 " + plan.weeklyFrequency() + "에 " + word.getKey();
          }
        }
      }
      if (!plan.slotKinds().isEmpty()) {
        for (Map.Entry<RunKind, List<String>> kind : lexicon.kinds().entrySet()) {
          if (!plan.slotKinds().contains(kind.getKey())) {
            for (String word : kind.getValue()) {
              if (compact.contains(word)) {
                return "배치에 없는 " + word;
              }
            }
          }
        }
      }
      if (plan.lastRecommendationKind() != RecommendationKind.CHALLENGE) {
        for (Pattern pattern : firstChallenge) {
          if (pattern.matcher(compact).find()) {
            return "추천 " + plan.lastRecommendationKind() + "에 첫 러닝 기록 도전";
          }
        }
      }
    }
    return null;
  }

  // "네 번째"는 순번이라 횟수로 보지 않는다.
  private static boolean countWord(String compact, String word) {
    int from = 0;
    int at;
    while ((at = compact.indexOf(word, from)) >= 0) {
      int end = at + word.length();
      if (end >= compact.length() || compact.charAt(end) != '째') {
        return true;
      }
      from = end;
    }
    return false;
  }

  @Nullable
  private static String firstContained(List<String> sentences, List<String> words) {
    for (String sentence : sentences) {
      String compact = compact(sentence);
      for (String word : words) {
        if (compact.contains(compact(word))) {
          return word;
        }
      }
    }
    return null;
  }

  private static boolean outside(List<String> sentences, int min, int max) {
    return sentences.size() < min || sentences.size() > max;
  }

  private static List<String> normalize(List<String> sentences) {
    return sentences.stream()
        .map(sentence -> Normalizer.normalize(sentence, Normalizer.Form.NFC).strip())
        .toList();
  }

  private static String compact(String text) {
    return WHITESPACE.matcher(text).replaceAll("");
  }

  private static int length(String sentence) {
    return sentence.codePointCount(0, sentence.length());
  }

  private record Sections(
      List<String> summary,
      @Nullable List<String> best,
      @Nullable List<String> worst,
      List<String> trends,
      List<String> plan) {
    Stream<String> all() {
      return Stream.of(
              summary.stream(),
              best == null ? Stream.<String>empty() : best.stream(),
              worst == null ? Stream.<String>empty() : worst.stream(),
              trends.stream(),
              plan.stream())
          .flatMap(stream -> stream);
    }
  }
}
