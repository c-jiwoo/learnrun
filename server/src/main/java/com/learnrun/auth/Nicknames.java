package com.learnrun.auth;

import com.learnrun.shared.error.ValidationException;
import java.text.Normalizer;
import java.util.Map;
import java.util.regex.Pattern;

/** 닉네임 규칙(data-model 1절, FR-002): 공백 정리·NFC 정규화 뒤 Unicode 문자 2~12자. */
public final class Nicknames {
  public static final int MIN_LENGTH = 2;
  public static final int MAX_LENGTH = 12;
  private static final Pattern WHITESPACE = Pattern.compile("\\s+");

  private Nicknames() {}

  public static String normalize(String raw) {
    String normalized =
        Normalizer.normalize(WHITESPACE.matcher(trim(raw)).replaceAll(" "), Normalizer.Form.NFC);
    int length = normalized.codePointCount(0, normalized.length());
    if (length < MIN_LENGTH || length > MAX_LENGTH) {
      throw new ValidationException("닉네임은 2~12자로 입력해 주세요.", Map.of("field", "nickname"));
    }
    return normalized;
  }

  // Kotlin String.trim()과 같게 Character.isWhitespace·isSpaceChar 문자를 양끝에서 지운다(NBSP 포함).
  private static String trim(String value) {
    int start = 0;
    int end = value.length();
    while (start < end && isBlankChar(value.charAt(start))) {
      start++;
    }
    while (end > start && isBlankChar(value.charAt(end - 1))) {
      end--;
    }
    return value.substring(start, end);
  }

  private static boolean isBlankChar(char c) {
    return Character.isWhitespace(c) || Character.isSpaceChar(c);
  }
}
