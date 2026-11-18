package com.learnrun.shared.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 요청 하나를 가리키는 ID. 로그 MDC의 {@code requestId}, 응답 헤더 {@code X-Request-Id}, 오류 응답의 {@code traceId}가 모두
 * 이 값이다.
 */
public final class TraceIds {
  public static final String MDC_KEY = "requestId";
  public static final String HEADER = "X-Request-Id";
  private static final String ATTRIBUTE = "com.learnrun.traceId";
  // 밖에서 온 값은 로그에 그대로 찍히므로 줄바꿈·공백·따옴표가 없는 짧은 값만 받는다.
  private static final Pattern ACCEPTED = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

  private TraceIds() {}

  public static String current(HttpServletRequest request) {
    if (request.getAttribute(ATTRIBUTE) instanceof String traceId) {
      return traceId;
    }
    String incoming = request.getHeader(HEADER);
    String traceId = incoming != null && ACCEPTED.matcher(incoming).matches() ? incoming : newId();
    request.setAttribute(ATTRIBUTE, traceId);
    return traceId;
  }

  private static String newId() {
    return UUID.randomUUID().toString().replace("-", "");
  }
}
