package com.learnrun.support;

import com.learnrun.auth.GoogleKeySource;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import lombok.SneakyThrows;
import org.springframework.lang.Nullable;

/** 외부 호출 없이 Google ID token을 흉내 낸다. 직접 만든 RSA 키로 서명하고 그 공개키를 {@link GoogleKeySource}로 준다. */
public final class TestGoogleTokens {
  public static final String CLIENT_ID = "test-client-id.apps.googleusercontent.com";
  public static final String ISSUER = "https://accounts.google.com";

  public static final RSAKey key = generate();
  public static final RSAKey otherKey = generate();

  public static final GoogleKeySource keySource =
      () -> new ImmutableJWKSet<>(new JWKSet(key.toPublicJWK()));

  private TestGoogleTokens() {}

  @SneakyThrows
  private static RSAKey generate() {
    return new RSAKeyGenerator(2048).keyID("test-google-key").generate();
  }

  public static String idToken(String subject, @Nullable String nonce, Instant issuedAt) {
    return idToken(subject, nonce, issuedAt, Duration.ofHours(1), CLIENT_ID, ISSUER, key);
  }

  public static String idToken(
      String subject,
      @Nullable String nonce,
      Instant issuedAt,
      Duration ttl,
      String audience,
      String issuer,
      RSAKey signingKey) {
    return idToken(subject, nonce, issuedAt, ttl, audience, issuer, signingKey, null);
  }

  /** email claim을 넣은 ID token. 016 운영자 로그인 테스트가 쓴다. */
  public static String idTokenWithEmail(
      String subject, @Nullable String nonce, Instant issuedAt, String email) {
    return idToken(subject, nonce, issuedAt, Duration.ofHours(1), CLIENT_ID, ISSUER, key, email);
  }

  @SneakyThrows
  private static String idToken(
      String subject,
      @Nullable String nonce,
      Instant issuedAt,
      Duration ttl,
      String audience,
      String issuer,
      RSAKey signingKey,
      @Nullable String email) {
    JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder()
            .issuer(issuer)
            .subject(subject)
            .audience(audience)
            .issueTime(Date.from(issuedAt))
            .expirationTime(Date.from(issuedAt.plus(ttl)));
    if (nonce != null) {
      claims.claim("nonce", nonce);
    }
    if (email != null) {
      claims.claim("email", email);
    }
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(),
            claims.build());
    jwt.sign(new RSASSASigner(signingKey));
    return jwt.serialize();
  }
}
