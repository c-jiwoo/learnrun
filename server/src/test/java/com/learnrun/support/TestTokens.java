package com.learnrun.support;

import com.learnrun.auth.JwtService;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import lombok.SneakyThrows;
import org.springframework.lang.Nullable;

/** 테스트용 access JWT. 발급(US1 T090)이 생기기 전까지 JwtService 형식대로 직접 서명한다. */
public final class TestTokens {
  public static final String SIGNING_KEY = "test-signing-key-0123456789abcdef-0123456789abcdef";

  private TestTokens() {}

  public static String access(UUID userId, UUID sessionId) {
    return access(userId, sessionId, Instant.now());
  }

  public static String access(UUID userId, UUID sessionId, Instant issuedAt) {
    return access(
        userId,
        sessionId,
        issuedAt,
        Duration.ofMinutes(15),
        SIGNING_KEY,
        JwtService.TOKEN_USE_ACCESS,
        JwtService.ISSUER,
        true);
  }

  @SneakyThrows
  public static String access(
      UUID userId,
      UUID sessionId,
      Instant issuedAt,
      Duration ttl,
      String key,
      @Nullable String tokenUse,
      String issuer,
      boolean includeSession) {
    JWTClaimsSet.Builder builder =
        new JWTClaimsSet.Builder()
            .issuer(issuer)
            .subject(userId.toString())
            .issueTime(Date.from(issuedAt))
            .expirationTime(Date.from(issuedAt.plus(ttl)));
    if (includeSession) {
      builder.claim(JwtService.SESSION_CLAIM, sessionId.toString());
    }
    if (tokenUse != null) {
      builder.claim(JwtService.TOKEN_USE_CLAIM, tokenUse);
    }
    SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), builder.build());
    jwt.sign(new MACSigner(key.getBytes(StandardCharsets.UTF_8)));
    return jwt.serialize();
  }
}
