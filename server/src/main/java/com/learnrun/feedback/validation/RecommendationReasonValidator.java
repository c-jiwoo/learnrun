package com.learnrun.feedback.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.run.RecommendationKind;
import com.learnrun.shared.coach.CoachRules;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * 결과 화면 추천에 붙는 AI 이유 한 문장을 본다(018 US7, FR-039, research R19). 세 칸 검사를 통과한 응답에만 돌리고, 탈락해도 세 칸은 그대로
 * 둔다. 아래 순서로 보고 처음 실패한 사유만 남긴다.
 *
 * <ol>
 *   <li>있어야 할 때 없음({@code REASON_EMPTY}), 없어야 할 때 있음({@code REASON_UNEXPECTED})
 *   <li>한 문장({@code REASON_MULTI_SENTENCE}), 길이({@code REASON_TOO_LONG})
 *   <li>언어·코치 규칙·통증 원인·숫자 일치(010 검사, 사유 코드 앞에 {@code REASON_})
 *   <li>행동 일치({@code REASON_ACTION_MISMATCH})
 *   <li>사유 일치({@code REASON_BASIS_MISMATCH})
 * </ol>
 */
@Component
public class RecommendationReasonValidator {
  static final String PREFIX = "REASON_";
  static final String EMPTY = "REASON_EMPTY";
  static final String UNEXPECTED = "REASON_UNEXPECTED";
  static final String MULTI_SENTENCE = "REASON_MULTI_SENTENCE";
  static final String ACTION_MISMATCH = "REASON_ACTION_MISMATCH";
  static final String BASIS_MISMATCH = "REASON_BASIS_MISMATCH";

  static final String NOT_CHALLENGE = "NOT_CHALLENGE";

  /** 문장 속 "N단계". 결과 수준 안내 이유는 안내 단계와 지금 단계만 말할 수 있다. */
  private static final Pattern STAGE = Pattern.compile("(\\d+)단계");

  private static final String CLASSPATH = "/feedback/recommendation-reason-lexicon-v1.json";

  /** 기록 유지가 말해야 할 사유를 찾을 때 표현 뒤에서 부정을 찾는 글자 수. "기록 유지라 부담 없이"를 부정으로 읽지 않게 좁게 둔다. */
  private static final int MENTION_NEGATION_WINDOW = 6;

  private final List<SentenceCheck> textChecks;
  private final Lexicon lexicon;

  @Autowired
  public RecommendationReasonValidator(
      ObjectMapper objectMapper, CoachRules coachRules, FeedbackProperties properties) {
    this(objectMapper, coachRules, properties.report().maxSectionLength());
  }

  RecommendationReasonValidator(ObjectMapper objectMapper, CoachRules coachRules, int maxLength) {
    this.textChecks =
        List.of(
            new LengthCheck(maxLength),
            new LanguageCheck(),
            new CoachRuleCheck(coachRules.getCharacter()),
            PainCauseCheck.load(objectMapper),
            new NumberCheck());
    this.lexicon = Lexicon.load(objectMapper);
  }

  /** 칸당 90자 기본값으로 만든다. 테스트에서 쓴다. */
  public static RecommendationReasonValidator standard(
      ObjectMapper objectMapper, CoachRules coachRules) {
    return new RecommendationReasonValidator(
        objectMapper, coachRules, ReportOutputValidator.DEFAULT_MAX_SECTION_LENGTH);
  }

  /**
   * report-v2 기준으로 이 run에 추천 이유를 받아야 하는지. 기록 도전·기록 유지 추천일 때만이다(측정·추천 없음·NONE은 아님). 결과 수준 안내가 있는
   * run은 v2가 안내 이유를 모르므로 받지 않는다.
   */
  public static boolean expects(FeedbackInput input) {
    return input.levelGuidance() == null
        && (input.recommendationKind() == RecommendationKind.MAINTENANCE
            || input.recommendationKind() == RecommendationKind.CHALLENGE);
  }

  /**
   * report-v3 기준(018 T119). 결과 수준 안내가 있으면 더 높은 단계 안내이고 근거가 있을 때만 받는다. 안내가 없으면 v2와 같되, 사유가
   * NOT_CHALLENGE 하나뿐인 기록 유지는 "기록 유지 달리기였어요"처럼 추천 문구를 되풀이할 뿐이라 받지 않는다.
   */
  public static boolean expectsWithLevel(FeedbackInput input) {
    if (input.levelGuidance() != null) {
      return input.levelGuidance().explainable();
    }
    return expects(input)
        && !(input.recommendationKind() == RecommendationKind.MAINTENANCE
            && input.recommendationReasons().equals(List.of(NOT_CHALLENGE)));
  }

  /**
   * @param raw 모델이 낸 {@code recommendationReason}. 없으면 null
   * @param expected 이 run에 이유를 받아야 하는지({@link #expects}와 결과 수준 안내 여부로 부르는 쪽이 정한다)
   */
  public ValidationOutcome validate(@Nullable String raw, boolean expected, FeedbackInput input) {
    List<String> passed = new ArrayList<>();
    String text = raw == null ? "" : Normalizer.normalize(raw, Normalizer.Form.NFC).strip();
    if (!expected) {
      return text.isEmpty()
          ? new ValidationOutcome.Rejected(UNEXPECTED, "이유를 받지 않는 run", passed)
          : new ValidationOutcome.Rejected(UNEXPECTED, "추천이 없는데 이유가 옴", passed);
    }
    if (text.isEmpty()) {
      return new ValidationOutcome.Rejected(EMPTY, "추천 이유 없음", passed);
    }
    if (SectionShapeCheck.multiSentence(text)) {
      return new ValidationOutcome.Rejected(MULTI_SENTENCE, text, passed);
    }
    passed.add("reason-shape");
    for (SentenceCheck check : textChecks) {
      SentenceCheck.Failure failure = check.check(List.of(text), null, input);
      if (failure != null) {
        return new ValidationOutcome.Rejected(PREFIX + failure.reason(), failure.detail(), passed);
      }
      passed.add("reason-" + check.name());
    }
    String compact = text.replaceAll("\\s+", "");
    if (input.levelGuidance() != null) {
      return levelOutcome(compact, input, passed, text);
    }
    RecommendationKind kind = input.recommendationKind();
    for (String phrase : lexicon.actionConflicts().getOrDefault(kind.name(), List.of())) {
      if (compact.contains(phrase)) {
        return new ValidationOutcome.Rejected(ACTION_MISMATCH, phrase, passed);
      }
    }
    passed.add("reason-action");
    String basis = basisFailure(compact, kind, input.recommendationReasons());
    if (basis != null) {
      return new ValidationOutcome.Rejected(BASIS_MISMATCH, basis, passed);
    }
    passed.add("reason-basis");
    return new ValidationOutcome.Passed(List.of(text), null, passed);
  }

  /**
   * 결과 수준 안내 이유(018 T119). 더 높은 단계에 도전해도 된다는 방향이라 기록 도전과 같은 반대 행동 표현(쉬기·유지·단계 낮추기)을 막고, 안내 단계를
   * "N단계"로 말해야 하며 안내 단계와 지금 단계 말고 다른 단계를 말하면 안 된다. 단계 번호 말고 근거 숫자(오늘 값·단계 목표)가 하나는 있어야 한다.
   */
  private ValidationOutcome levelOutcome(
      String compact, FeedbackInput input, List<String> passed, String text) {
    for (String phrase :
        lexicon.actionConflicts().getOrDefault(RecommendationKind.CHALLENGE.name(), List.of())) {
      if (compact.contains(phrase)) {
        return new ValidationOutcome.Rejected(ACTION_MISMATCH, phrase, passed);
      }
    }
    passed.add("reason-action");
    int level = input.levelGuidance().stageNumber();
    boolean saidLevel = false;
    Matcher matcher = STAGE.matcher(compact);
    while (matcher.find()) {
      int number = Integer.parseInt(matcher.group(1));
      if (number == level) {
        saidLevel = true;
      } else if (!java.util.Objects.equals(number, input.stageNumber())) {
        return new ValidationOutcome.Rejected(
            BASIS_MISMATCH, "안내 단계 " + level + "가 아닌 " + number + "단계", passed);
      }
    }
    if (!saidLevel) {
      return new ValidationOutcome.Rejected(
          BASIS_MISMATCH, "안내 단계 " + level + "단계를 말하지 않음", passed);
    }
    // 근거 숫자(오늘 값이나 단계 목표)가 하나는 있어야 한다. 숫자가 맞는지는 앞의 숫자 검사가 이미 봤다.
    if (!compact.replaceAll("\\d+단계", "").matches(".*\\d.*")) {
      return new ValidationOutcome.Rejected(BASIS_MISMATCH, "근거 숫자 없음", passed);
    }
    passed.add("reason-basis");
    return new ValidationOutcome.Passed(List.of(text), null, passed);
  }

  /**
   * 기록 유지면 사유 목록 중 하나를 말해야 하고 목록에 없는 억제 사유를 말하면 안 된다. 기록 도전이면 억제 사유를 긍정으로 말하면 안 된다("피로 신호가 없었어요"는
   * 통과).
   */
  @Nullable
  private String basisFailure(String compact, RecommendationKind kind, List<String> reasons) {
    // 억제 사유는 절 끝까지 부정을 찾는다("피로 신호와 높은 체감 강도가 없었어요"). 기록 유지가 말해야 할 사유는 표현 바로 뒤만 본다.
    Set<String> suppressed = mentioned(compact, this::clause);
    if (kind == RecommendationKind.CHALLENGE) {
      for (String code : lexicon.suppressionCodes()) {
        if (suppressed.contains(code)) {
          return "도전 추천에 억제 사유 " + code;
        }
      }
      return null;
    }
    Set<String> said =
        mentioned(
            compact, tail -> tail.substring(0, Math.min(tail.length(), MENTION_NEGATION_WINDOW)));
    // 사유를 알 수 없는 기록 유지(구 버전 앱의 사유 코드)는 말할 사유를 강제하지 않는다.
    if (!reasons.isEmpty() && reasons.stream().noneMatch(said::contains)) {
      return "사유 " + reasons + " 중 어느 것도 말하지 않음";
    }
    for (String code : lexicon.suppressionCodes()) {
      if (suppressed.contains(code) && !reasons.contains(code)) {
        return "사유에 없는 " + code;
      }
    }
    return null;
  }

  private Set<String> mentioned(String compact, UnaryOperator<String> scope) {
    Set<String> codes = new TreeSet<>();
    lexicon
        .reasonPhrases()
        .forEach(
            (code, phrases) -> {
              if (phrases.stream().anyMatch(phrase -> affirmed(compact, phrase, scope))) {
                codes.add(code);
              }
            });
    return codes;
  }

  // 표현이 있고, 그 뒤 scope가 정한 범위에 부정('없'·'않')이 오지 않은 곳이 한 군데라도 있으면 긍정으로 본다.
  private static boolean affirmed(String compact, String phrase, UnaryOperator<String> scope) {
    int from = 0;
    while (true) {
      int at = compact.indexOf(phrase, from);
      if (at < 0) {
        return false;
      }
      String tail = scope.apply(compact.substring(at + phrase.length()));
      if (!tail.contains("없") && !tail.contains("않")) {
        return true;
      }
      from = at + 1;
    }
  }

  // 가장 먼저 나오는 절 경계("지만", "고" 등) 앞까지. 경계가 없으면 문장 끝까지다. 경계를 잘못 짚으면 범위가 짧아져 탈락 쪽으로 기운다.
  private String clause(String tail) {
    int cut = tail.length();
    for (String mark : lexicon.clauseBreaks()) {
      int at = tail.indexOf(mark);
      if (at >= 0 && at < cut) {
        cut = at;
      }
    }
    return tail.substring(0, cut);
  }

  record Lexicon(
      Map<String, List<String>> actionConflicts,
      Map<String, List<String>> reasonPhrases,
      List<String> suppressionCodes,
      List<String> clauseBreaks) {
    static Lexicon load(ObjectMapper objectMapper) {
      try (InputStream in = RecommendationReasonValidator.class.getResourceAsStream(CLASSPATH)) {
        if (in == null) {
          throw new IllegalStateException(CLASSPATH + "가 없다");
        }
        JsonNode root = objectMapper.readTree(in);
        List<String> suppression = new ArrayList<>();
        root.get("suppressionCodes").forEach(code -> suppression.add(code.asText()));
        List<String> clauseBreaks = new ArrayList<>();
        root.get("clauseBreaks").forEach(mark -> clauseBreaks.add(mark.asText()));
        return new Lexicon(
            lists(root.get("actionConflicts")),
            lists(root.get("reasonPhrases")),
            suppression,
            clauseBreaks);
      } catch (IOException e) {
        throw new UncheckedIOException(CLASSPATH + "를 읽지 못했다", e);
      }
    }

    private static Map<String, List<String>> lists(JsonNode node) {
      Map<String, List<String>> map = new HashMap<>();
      node.fields()
          .forEachRemaining(
              entry -> {
                List<String> values = new ArrayList<>();
                entry
                    .getValue()
                    .forEach(value -> values.add(value.asText().replaceAll("\\s+", "")));
                map.put(entry.getKey(), List.copyOf(values));
              });
      return Map.copyOf(map);
    }
  }
}
