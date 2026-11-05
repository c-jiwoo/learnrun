package com.learnrun.feedback.validation;

import com.learnrun.feedback.port.ProviderOutput;
import java.text.Normalizer;
import java.util.List;
import java.util.Set;
import org.springframework.lang.Nullable;

/**
 * 세 칸 응답의 모양(018 research R2 1~3단계). 키가 정확히 {@code good}·{@code shortfall}·{@code next}이고 모두
 * 문자열인지({@code FORMAT}), 빈 칸이 없는지({@code EMPTY_SECTION}), 칸마다 한 문장인지({@code MULTI_SENTENCE}) 본다. 칸은
 * NFC로 정규화하고 앞뒤 공백을 지운 값으로 본다.
 */
final class SectionShapeCheck {
  static final String FORMAT = "FORMAT";
  static final String EMPTY_SECTION = "EMPTY_SECTION";
  static final String MULTI_SENTENCE = "MULTI_SENTENCE";
  static final Set<String> KEYS = Set.of("good", "shortfall", "next");

  private SectionShapeCheck() {}

  /** 모양을 통과하면 정규화한 세 칸을, 아니면 실패를 돌려준다. */
  static Result check(ProviderOutput.Sections output) {
    if (!output.keys().equals(KEYS)
        || output.good() == null
        || output.shortfall() == null
        || output.next() == null) {
      return new Result(null, new SentenceCheck.Failure(FORMAT, "keys=" + output.keys()));
    }
    ReportOutputValidator.Sections sections =
        new ReportOutputValidator.Sections(
            normalize(output.good()), normalize(output.shortfall()), normalize(output.next()));
    for (String key : List.of("good", "shortfall", "next")) {
      if (sections.get(key).isEmpty()) {
        return new Result(null, new SentenceCheck.Failure(EMPTY_SECTION, key));
      }
    }
    for (String key : List.of("good", "shortfall", "next")) {
      if (multiSentence(sections.get(key))) {
        return new Result(null, new SentenceCheck.Failure(MULTI_SENTENCE, key));
      }
    }
    return new Result(sections, null);
  }

  /**
   * 종결 부호({@code .}·{@code !}·{@code ?}·{@code 。}·{@code …})나 줄바꿈 뒤에 글자·숫자가 더 있으면 두 문장 이상이다. 숫자 사이
   * 소수점({@code 12.4km})은 종결 부호로 보지 않는다.
   */
  static boolean multiSentence(String text) {
    int[] cps = text.codePoints().toArray();
    for (int i = 0; i < cps.length; i++) {
      if (!isTerminator(cps, i)) {
        continue;
      }
      for (int j = i + 1; j < cps.length; j++) {
        if (Character.isLetterOrDigit(cps[j])) {
          return true;
        }
      }
      return false;
    }
    return false;
  }

  private static boolean isTerminator(int[] cps, int i) {
    int c = cps[i];
    if (c == '.') {
      boolean decimal =
          i > 0
              && i + 1 < cps.length
              && Character.isDigit(cps[i - 1])
              && Character.isDigit(cps[i + 1]);
      return !decimal;
    }
    return c == '!' || c == '?' || c == '。' || c == '…' || c == '\n';
  }

  private static String normalize(String value) {
    return Normalizer.normalize(value, Normalizer.Form.NFC).strip();
  }

  /** 둘 중 하나만 있다. */
  record Result(
      @Nullable ReportOutputValidator.Sections sections, @Nullable SentenceCheck.Failure failure) {}
}
