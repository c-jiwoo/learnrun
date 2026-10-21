package com.learnrun.shared.logging;

import java.util.List;
import java.util.regex.Pattern;

/**
 * 로그 문자열에서 token·생년월일·좌표를 지운다(research 7절, openapi info). 로그 출력 단계에서 거르므로 코드가 실수로 값을 넘겨도 파일·콘솔에 남지
 * 않는다.
 */
public final class LogRedactor {
  public static final String MASK = "[REDACTED]";

  private static final String SECRET_KEYS =
      "accessToken|refreshToken|idToken|id_token|access_token|refresh_token|confirmationToken|nonce|password|signingKey|signing-key";
  private static final String BIRTH_KEYS = "birthDate|birth_date|dateOfBirth";
  private static final String COORD_KEYS = "latitude|longitude|lat|lng|lon";

  private record Rule(Pattern pattern, String replacement) {
    Rule(String regex, String replacement) {
      this(Pattern.compile(regex), replacement);
    }
  }

  private static final List<Rule> RULES =
      List.of(
          // JWT(header.payload.signature)
          new Rule("eyJ[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]*", MASK),
          new Rule("(?i)\\b(Bearer)\\s+[A-Za-z0-9._~+/=-]+", "$1 " + MASK),
          new Rule("(?i)(X-Deletion-Confirmation\\s*[:=]\\s*)\\S+", "$1" + MASK),
          // JSON 문자열 값: "key": "value"
          new Rule(
              "(?i)(\"(?:"
                  + SECRET_KEYS
                  + "|"
                  + BIRTH_KEYS
                  + ")\"\\s*:\\s*)\"(?:[^\"\\\\]|\\\\.)*\"",
              "$1\"" + MASK + "\""),
          // key=value, key: value
          // 앞 규칙이 이미 가린 값([REDACTED])은 다시 건드리지 않는다.
          new Rule(
              "(?i)\\b((?:"
                  + SECRET_KEYS
                  + "|"
                  + BIRTH_KEYS
                  + ")\\s*[=:]\\s*)(?!\\[REDACTED])[^\\s,;&}\\]]+",
              "$1" + MASK),
          // 좌표: "latitude": 37.5, latitude=37.5
          new Rule(
              "(?i)(\"(?:" + COORD_KEYS + ")\"\\s*:\\s*)-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?",
              "$1\"" + MASK + "\""),
          new Rule("(?i)\\b((?:" + COORD_KEYS + ")\\s*[=:]\\s*)-?\\d+(?:\\.\\d+)?", "$1" + MASK),
          // 이름 없는 좌표 쌍: 37.566535, 126.977969 / 37.5665, 126.978. 소수 3자리(약 100m)부터 위치가 드러난다.
          new Rule("(?<![\\d.])-?\\d{1,3}\\.\\d{3,}\\s*,\\s*-?\\d{1,3}\\.\\d{3,}(?![\\d.])", MASK));

  private LogRedactor() {}

  public static String redact(String text) {
    if (text == null || text.isEmpty()) {
      return text == null ? "" : text;
    }
    String result = text;
    for (Rule rule : RULES) {
      result = rule.pattern().matcher(result).replaceAll(rule.replacement());
    }
    return result;
  }
}
