package com.learnrun.feedback.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.shared.coach.CoachRules;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * provider 응답을 사용자에게 보이기 전에 검사한다(FR-009~FR-013, research R6). 형식 → 개수 → 문장 검사 순서로 보고 처음 실패한 검사의 사유만
 * 남긴다. 개수는 빈 문장을 뺀 1~2개만 받는다. 탈락하면 다시 생성하지 않는다. 문장 검사는 숫자 일치·행동 일치이고, 길이·언어·코치 규칙·통증 원인은 US2(T043)가
 * 숫자 일치 앞에 더한다.
 */
@Component
public class FeedbackOutputValidator {
  static final String FORMAT = "FORMAT";
  static final String EMPTY = "EMPTY";
  static final String TOO_MANY = "TOO_MANY";
  static final int MAX_SENTENCES = 2;

  /** 모델이 돌려줄 수 있는 {@code nextAction}(contracts/feedback-provider.md). */
  static final Set<String> NEXT_ACTIONS =
      Set.of("MAINTENANCE", "CHALLENGE", "PACE_EVEN", "SLOW_DOWN", "REST", "NONE");

  private final List<SentenceCheck> checks;

  @Autowired
  public FeedbackOutputValidator(ObjectMapper objectMapper, CoachRules coachRules) {
    this(standardChecks(objectMapper, coachRules));
  }

  FeedbackOutputValidator(List<SentenceCheck> checks) {
    this.checks = List.copyOf(checks);
  }

  public static FeedbackOutputValidator standard(ObjectMapper objectMapper, CoachRules coachRules) {
    return new FeedbackOutputValidator(objectMapper, coachRules);
  }

  static List<SentenceCheck> standardChecks(ObjectMapper objectMapper, CoachRules coachRules) {
    return List.of(
        new LengthCheck(LengthCheck.SENTENCE_MAX_CODE_POINTS),
        new LanguageCheck(),
        new CoachRuleCheck(coachRules.getCharacter()),
        PainCauseCheck.load(objectMapper),
        new NumberCheck(),
        new ActionCheck(ActionLexicon.load(objectMapper)));
  }

  /** provider 원문까지 보고 검사한다. 원문이 비었으면 형식 오류가 아니라 빈 응답이다(quickstart 13). */
  public ValidationOutcome validate(
      @Nullable String rawText, @Nullable ProviderOutput output, FeedbackInput input) {
    if (output == null && (rawText == null || rawText.isBlank())) {
      return new ValidationOutcome.Rejected(EMPTY, "빈 응답", List.of());
    }
    return validate(output, input);
  }

  public ValidationOutcome validate(@Nullable ProviderOutput output, FeedbackInput input) {
    List<String> passed = new ArrayList<>();
    // 세 칸은 ReportOutputValidator가 본다. 여기서는 문장형만 받는다.
    if (!(output instanceof ProviderOutput.Sentences sentencesOutput)) {
      return new ValidationOutcome.Rejected(FORMAT, "JSON {sentences, nextAction}을 찾지 못함", passed);
    }
    return validateSentences(sentencesOutput, input, passed);
  }

  private ValidationOutcome validateSentences(
      ProviderOutput.Sentences output, FeedbackInput input, List<String> passed) {
    if (output.nextAction() != null && !NEXT_ACTIONS.contains(output.nextAction())) {
      return new ValidationOutcome.Rejected(FORMAT, "nextAction=" + output.nextAction(), passed);
    }
    passed.add("format");
    List<String> sentences =
        output.sentences().stream()
            .map(sentence -> Normalizer.normalize(sentence, Normalizer.Form.NFC).strip())
            .filter(sentence -> !sentence.isEmpty())
            .toList();
    if (sentences.isEmpty()) {
      return new ValidationOutcome.Rejected(EMPTY, "빈 문장", passed);
    }
    // 2개를 넘으면 앞 문장만 골라 쓰지 않고 탈락시킨다(FR-009). 잘린 문장이 앞 문장의 맥락을 끊을 수 있다.
    if (sentences.size() > MAX_SENTENCES) {
      return new ValidationOutcome.Rejected(TOO_MANY, "문장 " + sentences.size() + "개", passed);
    }
    passed.add("count");
    for (SentenceCheck check : checks) {
      SentenceCheck.Failure failure = check.check(sentences, output.nextAction(), input);
      if (failure != null) {
        return new ValidationOutcome.Rejected(failure.reason(), failure.detail(), passed);
      }
      passed.add(check.name());
    }
    return new ValidationOutcome.Passed(sentences, output.nextAction(), passed);
  }
}
