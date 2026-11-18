package com.learnrun.shared.logging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;

class AccessLogFilterTest {
  private final AccessLogFilter filter = new AccessLogFilter();
  private final Logger logger = (Logger) LoggerFactory.getLogger("com.learnrun.access");
  private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

  @BeforeEach
  void attach() {
    appender.start();
    logger.addAppender(appender);
  }

  @AfterEach
  void detach() {
    logger.detachAppender(appender);
    MDC.clear();
  }

  private static MockFilterChain handled(String route, int status, String userHash) {
    return new MockFilterChain() {
      @Override
      public void doFilter(ServletRequest req, ServletResponse res) {
        if (route != null) {
          req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, route);
        }
        if (userHash != null) {
          req.setAttribute(AccessLogFilter.USER_HASH_ATTRIBUTE, userHash);
        }
        ((MockHttpServletResponse) res).setStatus(status);
      }
    };
  }

  private static Map<String, Object> fields(ILoggingEvent event) {
    return event.getKeyValuePairs().stream()
        .collect(Collectors.toMap(pair -> pair.key, pair -> pair.value));
  }

  @Test
  @DisplayName("route 틀·상태·처리 시간·userHash를 남기고 원문 경로·query 값은 남기지 않는다")
  void writesRouteTemplateOnly() throws Exception {
    MockHttpServletRequest request =
        new MockHttpServletRequest("GET", "/api/v1/runs/7f1c2a9e-0000-4000-8000-000000000001");
    request.setQueryString("cursor=secret-cursor");
    MDC.put("requestId", "req-1");

    filter.doFilter(
        request,
        new MockHttpServletResponse(),
        handled("/api/v1/runs/{runId}", 200, "0123456789abcdef"));

    assertEquals(1, appender.list.size());
    ILoggingEvent event = appender.list.get(0);
    Map<String, Object> fields = fields(event);
    assertEquals("GET", fields.get("method"));
    assertEquals("/api/v1/runs/{runId}", fields.get("route"));
    assertEquals(200, fields.get("status"));
    assertTrue(fields.get("durationMs") instanceof Long);
    assertEquals("0123456789abcdef", event.getMDCPropertyMap().get("userHash"));
    assertEquals("req-1", event.getMDCPropertyMap().get("requestId"));
    String message = event.getFormattedMessage();
    assertTrue(message.startsWith("GET /api/v1/runs/{runId} 200 "), message);
    assertFalse(message.contains("7f1c2a9e"), message);
    assertFalse(message.contains("secret-cursor"), message);
    assertNull(MDC.get("userHash"), "로그를 남긴 뒤 MDC를 되돌린다");
  }

  @Test
  @DisplayName("매칭된 handler가 없으면(401 등) UNMATCHED로 남고 userHash가 없다")
  void unmatched() throws Exception {
    filter.doFilter(
        new MockHttpServletRequest("POST", "/api/v1/me/profile"),
        new MockHttpServletResponse(),
        handled(null, 401, null));

    ILoggingEvent event = appender.list.get(0);
    assertEquals(AccessLogFilter.UNMATCHED, fields(event).get("route"));
    assertEquals(401, fields(event).get("status"));
    assertNull(event.getMDCPropertyMap().get("userHash"));
  }

  @Test
  @DisplayName("처리 중 예외가 나도 500으로 한 줄 남기고 예외는 그대로 던진다")
  void exception() {
    MockFilterChain failing =
        new MockFilterChain() {
          @Override
          public void doFilter(ServletRequest req, ServletResponse res) {
            throw new IllegalStateException("boom");
          }
        };
    assertThrows(
        IllegalStateException.class,
        () ->
            filter.doFilter(
                new MockHttpServletRequest("GET", "/api/v1/me"),
                new MockHttpServletResponse(),
                failing));
    assertEquals(500, fields(appender.list.get(0)).get("status"));
  }

  @Test
  @DisplayName("/actuator 경로는 남기지 않는다")
  void skipsActuator() throws Exception {
    filter.doFilter(
        new MockHttpServletRequest("GET", "/actuator/prometheus"),
        new MockHttpServletResponse(),
        handled("/actuator/prometheus", 200, null));
    assertTrue(appender.list.isEmpty());
  }
}
