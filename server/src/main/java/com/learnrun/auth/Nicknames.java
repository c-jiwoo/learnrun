package com.learnrun.auth;

import com.learnrun.shared.error.ValidationException;
import java.text.Normalizer;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 닉네임 규칙(001 FR-002, 019 FR-002): 양끝 공백을 지우고 NFC로 맞춘 뒤 한글(완성형)·영문·숫자 2~12자. 겹침은 소문자로 바꾼 값({@code
 * users.nickname_key})으로 판단한다.
 */
public final class Nicknames {
  public static final int MIN_LENGTH = 2;
  public static final int MAX_LENGTH = 12;
  private static final Pattern ALLOWED = Pattern.compile("[가-힣A-Za-z0-9]+");

  private Nicknames() {}

  /** 규칙에 맞는 닉네임을 돌려준다. 맞지 않으면 {@link ValidationException}(field=nickname). */
  public static String normalize(String raw) {
    String normalized = Normalizer.normalize(trim(raw), Normalizer.Form.NFC);
    int length = normalized.codePointCount(0, normalized.length());
    if (length < MIN_LENGTH || length > MAX_LENGTH) {
      throw new ValidationException("닉네임은 2~12자로 입력해 주세요.", Map.of("field", "nickname"));
    }
    if (!ALLOWED.matcher(normalized).matches()) {
      throw new ValidationException("닉네임은 한글·영문·숫자만 쓸 수 있어요.", Map.of("field", "nickname"));
    }
    return normalized;
  }

  // Character.isWhitespace·isSpaceChar 문자를 양끝에서 지운다. String.trim()과 달리 NBSP도 지운다.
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
