package com.learnrun.shared.logging;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 로그 문자열에서 token·생년월일·좌표·경로·심박·체중을 지운다(research 7절, openapi info). 로그 출력 단계에서 거르므로 코드가 실수로 값을 넘겨도
 * 파일·콘솔·Loki에 남지 않는다. 규칙 목록은 infra/observability/README.md의 "마스킹 규칙"과 맞춘다.
 */
public final class LogRedactor {
  public static final String MASK = "[REDACTED]";

  private static final String SECRET_KEYS =
      "accessToken|refreshToken|idToken|id_token|access_token|refresh_token|confirmationToken|nonce|password|signingKey|signing-key";
  private static final String BIRTH_KEYS = "birthDate|birth_date|dateOfBirth";
  private static final String COORD_KEYS = "latitude|longitude|lat|lng|lon";
  // 심박·체중: heartRate, maxHeartRate, targetHeartRateMin, bpm, hrLimitBpm, weightKg, currentWeightKg
  // 등.
  private static final String HEALTH_KEYS = "[A-Za-z_]*(?:heart_?rate|bpm|weight)[A-Za-z_]*";
  // 배열·객체로 오는 경로 묶음. 안의 값은 하나하나 보지 않고 통째로 지운다.
  private static final String PATH_KEYS =
      "tracking|routePoints|route|points|trackPoints|polyline|encodedPolyline";

  private static final String SCALAR_KEYS = SECRET_KEYS + "|" + BIRTH_KEYS + "|" + HEALTH_KEYS;

  private static final Pattern SENSITIVE_KEY =
      Pattern.compile(
          "(?i)^(?:"
              + SECRET_KEYS
              + "|"
              + BIRTH_KEYS
              + "|"
              + COORD_KEYS
              + "|"
              + HEALTH_KEYS
              + "|"
              + PATH_KEYS
              + ")$");

  // "routePoints": [ ... ], routePoints=[ ... ] 처럼 값이 [ 또는 { 로 시작하는 경우.
  private static final Pattern NESTED_VALUE =
      Pattern.compile(
          "(?i)(?:\"(?:"
              + PATH_KEYS
              + "|"
              + HEALTH_KEYS
              + ")\"\\s*:\\s*|\\b(?:"
              + PATH_KEYS
              + "|"
              + HEALTH_KEYS
              + ")\\s*[=:]\\s*)(?=[\\[{])");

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
              "(?i)(\"(?:" + SCALAR_KEYS + ")\"\\s*:\\s*)\"(?:[^\"\\\\]|\\\\.)*\"",
              "$1\"" + MASK + "\""),
          // key=value, key: value
          // 앞 규칙이 이미 가린 값([REDACTED])은 다시 건드리지 않는다.
          new Rule(
              "(?i)\\b((?:" + SCALAR_KEYS + ")\\s*[=:]\\s*)(?!\\[REDACTED])[^\\s,;&}\\]]+",
              "$1" + MASK),
          // 좌표·심박·체중 숫자: "latitude": 37.5, "heartRate": 163
          new Rule(
              "(?i)(\"(?:"
                  + COORD_KEYS
                  + "|"
                  + HEALTH_KEYS
                  + ")\"\\s*:\\s*)-?\\d+(?:\\.\\d+)?(?:[eE][+-]?\\d+)?",
              "$1\"" + MASK + "\""),
          new Rule("(?i)\\b((?:" + COORD_KEYS + ")\\s*[=:]\\s*)-?\\d+(?:\\.\\d+)?", "$1" + MASK),
          // 이름 없는 좌표 쌍: 37.566535, 126.977969 / 37.5665, 126.978. 소수 3자리(약 100m)부터 위치가 드러난다.
          new Rule("(?<![\\d.])-?\\d{1,3}\\.\\d{3,}\\s*,\\s*-?\\d{1,3}\\.\\d{3,}(?![\\d.])", MASK));

  private LogRedactor() {}

  public static String redact(String text) {
    if (text == null || text.isEmpty()) {
      return text == null ? "" : text;
    }
    String result = redactNested(text);
    for (Rule rule : RULES) {
      result = rule.pattern().matcher(result).replaceAll(rule.replacement());
    }
    return result;
  }

  /** JSON 로그 필드 이름이 지워야 할 값인지. 구조화 로그의 MDC·key-value 필드에 쓴다. */
  public static boolean isSensitiveKey(String key) {
    return key != null && SENSITIVE_KEY.matcher(key).matches();
  }

  /** 경로·심박 샘플처럼 배열·객체로 오는 값을 짝이 맞는 괄호까지 지운다. 닫히지 않았으면(잘린 로그) 끝까지 지운다. */
  private static String redactNested(String text) {
    Matcher matcher = NESTED_VALUE.matcher(text);
    if (!matcher.find()) {
      return text;
    }
    StringBuilder out = new StringBuilder(text.length());
    int last = 0;
    do {
      int start = matcher.end();
      out.append(text, last, start).append('"').append(MASK).append('"');
      last = skipBalanced(text, start);
    } while (last < text.length() && matcher.find(last));
    out.append(text, last, text.length());
    return out.toString();
  }

  /** {@code start}의 [ 또는 { 와 짝이 맞는 닫는 괄호 바로 뒤 위치. 문자열 안의 괄호는 세지 않는다. */
  private static int skipBalanced(String text, int start) {
    int depth = 0;
    boolean inString = false;
    for (int i = start; i < text.length(); i++) {
      char c = text.charAt(i);
      if (inString) {
        if (c == '\\') {
          i++;
        } else if (c == '"') {
          inString = false;
        }
      } else if (c == '"') {
        inString = true;
      } else if (c == '[' || c == '{') {
        depth++;
      } else if (c == ']' || c == '}') {
        depth--;
        if (depth == 0) {
          return i + 1;
        }
      }
    }
    return text.length();
  }
}
