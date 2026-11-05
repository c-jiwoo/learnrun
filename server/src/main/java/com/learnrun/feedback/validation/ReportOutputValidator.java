package com.learnrun.feedback.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.feedback.port.ResponseFormat;
import com.learnrun.shared.coach.CoachRules;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * 러닝 리포트 응답을 렌더링한 형식에 맞는 검사로 본다(018 research R2). 문장형({@code JSON_SENTENCES})은 010 {@link
 * FeedbackOutputValidator}에 넘기고, 세 칸({@code JSON_SECTIONS})은 아래 순서로 보고 처음 실패한 사유만 남긴다. 한 칸이라도 걸리면 세
 * 칸 모두 버린다(FR-002).
 *
 * <ol>
 *   <li>모양: 키 셋·문자열({@code FORMAT}), 빈 칸({@code EMPTY_SECTION}), 칸당 한 문장({@code MULTI_SENTENCE})
 *   <li>칸별 길이({@code TOO_LONG}, 설정 {@code report.max-section-length})
 *   <li>언어·코치 규칙·통증 원인(010 검사, 세 칸 전체)
 *   <li>숫자 일치(010 검사, 세 칸 전체)
 *   <li>"다음엔" 행동 일치(010 {@code ActionCheck}를 {@code next} 칸과 {@code nextAction}에만)
 *   <li>"아쉬운 점" 모순({@code SHORTFALL_MISMATCH}), "잘한 점" 사실({@code FACT_MISMATCH}), 인터벌 페이스
 *       흔들림({@code ACTION_MISMATCH})
 * </ol>
 */
@Component
public class ReportOutputValidator {
  static final String EMPTY = FeedbackOutputValidator.EMPTY;
  static final String FORMAT = FeedbackOutputValidator.FORMAT;

  /** 기본 칸당 길이 상한(초안 값). 설정이 없을 때 쓴다. */
  static final int DEFAULT_MAX_SECTION_LENGTH = 90;

  private final FeedbackOutputValidator sentences;
  private final List<SentenceCheck> sectionTextChecks;
  private final ActionCheck actionCheck;
  private final List<SectionCheck> crossChecks;

  @Autowired
  public ReportOutputValidator(
      FeedbackOutputValidator sentences,
      ObjectMapper objectMapper,
      CoachRules coachRules,
      FeedbackProperties properties) {
    this(sentences, objectMapper, coachRules, properties.report().maxSectionLength());
  }

  ReportOutputValidator(
      FeedbackOutputValidator sentences,
      ObjectMapper objectMapper,
      CoachRules coachRules,
      int maxSectionLength) {
    this.sentences = sentences;
    this.sectionTextChecks =
        List.of(
            new LengthCheck(maxSectionLength),
            new LanguageCheck(),
            new CoachRuleCheck(coachRules.getCharacter()),
            PainCauseCheck.load(objectMapper),
            new NumberCheck());
    this.actionCheck = new ActionCheck(ActionLexicon.load(objectMapper));
    ReportLexicon lexicon = ReportLexicon.load(objectMapper);
    this.crossChecks =
        List.of(
            new ShortfallCheck(lexicon),
            new GoodFactCheck(lexicon),
            new IntervalPaceCheck(lexicon));
  }

  /** 칸당 90자 기본값으로 만든다. 테스트에서 쓴다. */
  public static ReportOutputValidator standard(ObjectMapper objectMapper, CoachRules coachRules) {
    return new ReportOutputValidator(
        FeedbackOutputValidator.standard(objectMapper, coachRules),
        objectMapper,
        coachRules,
        DEFAULT_MAX_SECTION_LENGTH);
  }

  /**
   * @param format 이번 호출에 렌더링한 prompt의 응답 형식
   * @param rawText provider 원문. 비었으면 형식 오류가 아니라 빈 응답이다
   */
  public ValidationOutcome validate(
      ResponseFormat format,
      @Nullable String rawText,
      @Nullable ProviderOutput output,
      FeedbackInput input) {
    if (output == null && (rawText == null || rawText.isBlank())) {
      return new ValidationOutcome.Rejected(EMPTY, "빈 응답", List.of());
    }
    return switch (format) {
      case JSON_SENTENCES -> sentences.validate(output, input);
      case JSON_SECTIONS -> validateSections(output, input);
      case JSON_WEEKLY -> new ValidationOutcome.Rejected(FORMAT, "러닝 리포트에 주간 형식", List.of());
    };
  }

  ValidationOutcome validateSections(@Nullable ProviderOutput output, FeedbackInput input) {
    List<String> passed = new ArrayList<>();
    if (!(output instanceof ProviderOutput.Sections sectionsOutput)) {
      return new ValidationOutcome.Rejected(
          FORMAT, "JSON {sections: {good, shortfall, next}, nextAction}을 찾지 못함", passed);
    }
    String nextAction = sectionsOutput.nextAction();
    if (nextAction != null && !FeedbackOutputValidator.NEXT_ACTIONS.contains(nextAction)) {
      return new ValidationOutcome.Rejected(FORMAT, "nextAction=" + nextAction, passed);
    }
    SectionShapeCheck.Result shape = SectionShapeCheck.check(sectionsOutput);
    if (shape.failure() != null) {
      return rejected(shape.failure(), passed);
    }
    Sections sections = shape.sections();
    passed.add("shape");
    List<String> all = sections.asList();
    for (SentenceCheck check : sectionTextChecks) {
      SentenceCheck.Failure failure = check.check(all, nextAction, input);
      if (failure != null) {
        return rejected(failure, passed);
      }
      passed.add(check.name());
    }
    SentenceCheck.Failure action = actionCheck.check(List.of(sections.next()), nextAction, input);
    if (action != null) {
      return rejected(action, passed);
    }
    passed.add(actionCheck.name());
    for (SectionCheck check : crossChecks) {
      SentenceCheck.Failure failure = check.check(sections, input);
      if (failure != null) {
        return rejected(failure, passed);
      }
      passed.add(check.name());
    }
    return new ValidationOutcome.SectionsPassed(
        sections.good(), sections.shortfall(), sections.next(), nextAction, passed);
  }

  private static ValidationOutcome.Rejected rejected(
      SentenceCheck.Failure failure, List<String> passed) {
    return new ValidationOutcome.Rejected(failure.reason(), failure.detail(), passed);
  }

  /** NFC·strip으로 정규화한 세 칸. */
  record Sections(String good, String shortfall, String next) {
    String get(String key) {
      return switch (key) {
        case "good" -> good;
        case "shortfall" -> shortfall;
        case "next" -> next;
        default -> throw new IllegalArgumentException(key);
      };
    }

    List<String> asList() {
      return List.of(good, shortfall, next);
    }
  }
}
