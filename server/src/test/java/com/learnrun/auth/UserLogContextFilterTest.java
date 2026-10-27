package com.learnrun.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.shared.logging.UserIdHasher;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class UserLogContextFilterTest {
  private static final String SALT = "test-log-salt-0123456789";
  private final UserLogContextFilter filter = new UserLogContextFilter(new UserIdHasher(SALT));

  @AfterEach
  void clear() {
    SecurityContextHolder.clearContext();
    MDC.clear();
  }

  private String seenDuringChain() throws Exception {
    AtomicReference<String> seen = new AtomicReference<>();
    MockFilterChain chain =
        new MockFilterChain() {
          @Override
          public void doFilter(
              jakarta.servlet.ServletRequest req, jakarta.servlet.ServletResponse res) {
            seen.set(MDC.get(UserLogContextFilter.MDC_KEY));
          }
        };
    filter.doFilter(
        new MockHttpServletRequest("GET", "/api/v1/me/profile"),
        new MockHttpServletResponse(),
        chain);
    return seen.get();
  }

  private static String hmac16(String salt, String value) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(salt.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    return HexFormat.of()
        .formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)))
        .substring(0, 16);
  }

  @Test
  @DisplayName("인증된 요청은 userId 원문 대신 salt를 쓴 HMAC-SHA256 앞 16자를 userHash로 넣는다")
  void putsHashedUserId() throws Exception {
    UUID userId = UUID.randomUUID();
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                new AuthenticatedUser(userId, UUID.randomUUID()), null, List.of()));

    String seen = seenDuringChain();

    assertEquals("userHash", UserLogContextFilter.MDC_KEY);
    assertEquals(hmac16(SALT, userId.toString()), seen);
    assertTrue(seen.matches("^[0-9a-f]{16}$"), seen);
    assertFalse(userId.toString().contains(seen));
    assertNull(MDC.get(UserLogContextFilter.MDC_KEY), "요청이 끝나면 MDC를 비운다");
  }

  @Test
  @DisplayName("인증되지 않은 요청은 userHash를 넣지 않는다")
  void skipsAnonymous() throws Exception {
    assertNull(seenDuringChain());
  }

  @Test
  @DisplayName("salt가 다르면 같은 userId도 다른 해시가 된다")
  void saltChangesHash() {
    UUID userId = UUID.randomUUID();
    assertNotEquals(
        new UserIdHasher("salt-a-0123456789").hash(userId),
        new UserIdHasher("salt-b-0123456789").hash(userId));
    assertEquals(
        new UserIdHasher("salt-a-0123456789").hash(userId),
        new UserIdHasher("salt-a-0123456789").hash(userId));
  }

  @Test
  @DisplayName("salt가 비면 기동마다 바뀌는 임의 salt를 쓴다(원문 SHA-256으로 떨어지지 않게)")
  void blankSaltFallsBackToRandom() {
    UUID userId = UUID.randomUUID();
    assertNotEquals(new UserIdHasher("").hash(userId), new UserIdHasher("").hash(userId));
  }
}
