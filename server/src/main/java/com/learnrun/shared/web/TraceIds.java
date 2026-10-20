package com.learnrun.shared.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;

public final class TraceIds {
  public static final String MDC_KEY = "traceId";
  private static final String ATTRIBUTE = "com.learnrun.traceId";

  private TraceIds() {}

  public static String current(HttpServletRequest request) {
    if (request.getAttribute(ATTRIBUTE) instanceof String traceId) {
      return traceId;
    }
    String traceId = newId();
    request.setAttribute(ATTRIBUTE, traceId);
    return traceId;
  }

  private static String newId() {
    return UUID.randomUUID().toString().replace("-", "");
  }
}
