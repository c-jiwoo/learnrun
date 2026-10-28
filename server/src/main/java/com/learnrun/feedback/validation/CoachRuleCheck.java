package com.learnrun.feedback.validation;

import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.shared.coach.CoachCharacterRules;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.lang.Nullable;

/**
 * 001 코치 규칙(shared/coach/coach-rules.json)의 문장 단위 규칙: 표시명 외 이름으로 자신을 부르지 않기, 해요체, 금지 표현(질환명·원인
 * 단정·진단). research R6 5단계. 서버에는 001 {@code CoachPhraseRuleChecker} 구현이 없어 앱 {@code
 * DefaultCoachPhraseRuleChecker}의 텍스트 규칙을 그대로 옮겼다. 두 구현이 같은 판정을 내는지는 공용 사례
 * shared/coach/coach-phrase-cases.json으로 양쪽 테스트에서 확인한다(S15P31E104-280). 음성 채널 규칙(문장 수·TTS 길이)은 AI
 * 피드백에 걸지 않는다(tasks.md 다른 spec 연동).
 */
final class CoachRuleCheck implements SentenceCheck {
  static final String COACH_RULE = "COACH_RULE";
  private static final String ROLE_WORD = "코치";
  // Java 문자열의 "\s"는 공백 한 칸(U+0020)이다. 정규식의 공백 문자 클래스는 "\\s"로 써야 탭·줄바꿈까지 잡는다.
  private static final Pattern WHITESPACE = Pattern.compile("\\s+");
  private static final Pattern SENTENCE_BOUNDARY = Pattern.compile("(?<=[.!?。…])\\s+|\\n+");
  private static final Pattern SELF_INTRO =
      Pattern.compile(
          "(제\\s*이름은|이름은|저는|전|제가|나는|난|내가)\\s*([가-힣A-Za-z0-9]+?)(?:이에요|예요|입니다|이야|야|이라고|라고)(?![가-힣])");

  private final CoachCharacterRules rules;

  CoachRuleCheck(CoachCharacterRules rules) {
    this.rules = rules;
  }

  @Override
  public String name() {
    return "coach";
  }

  @Nullable
  @Override
  public Failure check(List<String> sentences, @Nullable String nextAction, FeedbackInput input) {
    for (String sentence : sentences) {
      String violation = violation(sentence);
      if (violation != null) {
        return new Failure(COACH_RULE, violation);
      }
    }
    return null;
  }

  @Nullable
  private String violation(String text) {
    Matcher intro = SELF_INTRO.matcher(text);
    while (intro.find()) {
      String name = intro.group(2);
      boolean byNameClause = intro.group(1).endsWith("이름은");
      if ((byNameClause || name.endsWith(ROLE_WORD)) && !name.equals(rules.displayName())) {
        return "NAME_MISMATCH";
      }
    }
    boolean allHaeyo =
        Arrays.stream(SENTENCE_BOUNDARY.split(text))
            .map(String::strip)
            .filter(part -> !part.isEmpty())
            .allMatch(CoachRuleCheck::isHaeyo);
    if (!allHaeyo) {
      return "SPEECH_LEVEL_MISMATCH";
    }
    String compact = WHITESPACE.matcher(text).replaceAll("");
    for (String expression : rules.forbiddenExpressions()) {
      if (!expression.isBlank()
          && compact.contains(WHITESPACE.matcher(expression).replaceAll(""))) {
        return "FORBIDDEN_EXPRESSION:" + expression;
      }
    }
    return null;
  }

  // 끝의 문장부호·기호를 떼고 '요'(해요, 세요, 예요…)나 '죠'로 끝나면 해요체다.
  private static boolean isHaeyo(String sentence) {
    int end = sentence.length();
    while (end > 0 && !Character.isLetterOrDigit(sentence.charAt(end - 1))) {
      end--;
    }
    String core = sentence.substring(0, end);
    return core.endsWith("요") || core.endsWith("죠");
  }
}
