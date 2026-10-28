package com.learnrun.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.learnrun.support.TestGoogleTokens;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 016 T006: email claim을 읽고, 없으면 null로 둔다. 문자열 표현에는 넣지 않는다. */
class GoogleIdTokenVerifierTest {
  private static final Instant NOW = Instant.parse("2026-11-02T03:00:00Z");

  private final GoogleIdTokenVerifier verifier =
      new GoogleIdTokenVerifier(
          TestGoogleTokens.keySource,
          new GoogleProperties(List.of(TestGoogleTokens.CLIENT_ID)),
          Clock.fixed(NOW, ZoneOffset.UTC));

  @Test
  void email_claim을_읽는다() {
    GoogleIdentity identity =
        verifier.verify(
            TestGoogleTokens.idTokenWithEmail("sub-1", "nonce", NOW, "operator@example.com"));

    assertEquals("sub-1", identity.subject());
    assertEquals("operator@example.com", identity.email());
    assertFalse(identity.toString().contains("operator@example.com"));
  }

  @Test
  void email이_없으면_null이다() {
    GoogleIdentity identity = verifier.verify(TestGoogleTokens.idToken("sub-1", "nonce", NOW));

    assertNull(identity.email());
  }
}
