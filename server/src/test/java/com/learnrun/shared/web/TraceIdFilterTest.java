package com.learnrun.shared.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class TraceIdFilterTest {
  private final TraceIdFilter filter = new TraceIdFilter();

  private record Seen(String mdc, String current) {}

  private Seen run(MockHttpServletRequest request, MockHttpServletResponse response)
      throws Exception {
    AtomicReference<Seen> seen = new AtomicReference<>();
    MockFilterChain chain =
        new MockFilterChain() {
          @Override
          public void doFilter(
              jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
            seen.set(
                new Seen(
                    MDC.get(TraceIds.MDC_KEY),
                    TraceIds.current((jakarta.servlet.http.HttpServletRequest) req)));
          }
        };
    filter.doFilter(request, response, chain);
    return seen.get();
  }

  @Test
  @DisplayName("X-Request-Id가 오면 그 값을 requestId로 쓰고 응답 헤더로 돌려준다")
  void usesIncomingRequestId() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/me/profile");
    request.addHeader(TraceIds.HEADER, "app-7f3a.42_b");
    MockHttpServletResponse response = new MockHttpServletResponse();

    Seen seen = run(request, response);

    assertEquals("requestId", TraceIds.MDC_KEY);
    assertEquals("app-7f3a.42_b", seen.mdc());
    assertEquals("app-7f3a.42_b", seen.current(), "오류 응답 traceId도 같은 값이어야 한다");
    assertEquals("app-7f3a.42_b", response.getHeader(TraceIds.HEADER));
    assertNull(MDC.get(TraceIds.MDC_KEY), "요청이 끝나면 MDC를 비운다");
  }

  @Test
  @DisplayName("X-Request-Id가 없으면 새로 만든다")
  void generatesWhenMissing() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/me/profile");
    MockHttpServletResponse response = new MockHttpServletResponse();

    Seen seen = run(request, response);

    assertTrue(seen.mdc().matches("^[0-9a-f]{32}$"), seen.mdc());
    assertEquals(seen.mdc(), seen.current());
    assertEquals(seen.mdc(), response.getHeader(TraceIds.HEADER));
  }

  @Test
  @DisplayName("형식이 맞지 않는 X-Request-Id(줄바꿈·너무 긴 값·민감 값)는 버리고 새로 만든다")
  void replacesInvalidIncomingId() throws Exception {
    for (String bad :
        new String[] {
          "abc\n{\"level\":\"ERROR\"}",
          "x".repeat(65),
          "",
          "Bearer eyJabc.def.ghi",
          "37.5665,126.978"
        }) {
      MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/me/profile");
      request.addHeader(TraceIds.HEADER, bad);
      MockHttpServletResponse response = new MockHttpServletResponse();

      Seen seen = run(request, response);

      assertNotEquals(bad, seen.mdc());
      assertTrue(seen.mdc().matches("^[0-9a-f]{32}$"), seen.mdc());
      assertEquals(seen.mdc(), response.getHeader(TraceIds.HEADER));
    }
  }
}
