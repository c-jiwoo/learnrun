package com.learnrun.feedback.validation;

import com.learnrun.feedback.input.FeedbackInput;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.lang.Nullable;

/**
 * 글자 중 한글 비율이 0.6(초안 값) 이상이어야 한다(FR-013, research R6 4단계). 숫자·공백·문장부호는 세지 않고, 허용 라틴 토큰 {@code km},
 * {@code bpm}, {@code GAP}은 빼고 센다. 글자가 하나도 없으면 한국어 문장이 아니다.
 */
final class LanguageCheck implements SentenceCheck {
  static final String NOT_KOREAN = "NOT_KOREAN";
  static final double MIN_HANGUL_RATIO = 0.6;
  private static final Pattern ALLOWED_LATIN = Pattern.compile("km|bpm|GAP");

  @Override
  public String name() {
    return "language";
  }

  @Nullable
  @Override
  public Failure check(List<String> sentences, @Nullable String nextAction, FeedbackInput input) {
    for (String sentence : sentences) {
      String text = ALLOWED_LATIN.matcher(sentence).replaceAll(" ");
      long hangul = 0;
      long letters = 0;
      for (int cp : text.codePoints().toArray()) {
        if (!Character.isLetter(cp)) {
          continue;
        }
        letters++;
        if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.HANGUL) {
          hangul++;
        }
      }
      if (letters == 0 || (double) hangul / letters < MIN_HANGUL_RATIO) {
        return new Failure(NOT_KOREAN, "한글 " + hangul + "/" + letters);
      }
    }
    return null;
  }
}
