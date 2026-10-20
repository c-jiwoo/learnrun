package com.learnrun.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.KeyLengthException;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import lombok.SneakyThrows;
import org.springframework.lang.Nullable;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Service;

/**
 * 자체 JWT 발급·검증(research 4절). 형식: HS256, iss={@link #ISSUER}, sub=userId, {@link
 * #SESSION_CLAIM}=auth_sessions.id, {@link #TOKEN_USE_CLAIM}=access|refresh, exp 필수. token_use가 달라
 * refresh JWT를 access 자리에, access JWT를 refresh 자리에 쓸 수 없다.
 */
@Service
public class JwtService {
  public static final String ISSUER = "learnrun";
  public static final String SESSION_CLAIM = "sid";
  public static final String TOKEN_USE_CLAIM = "token_use";
  public static final String TOKEN_USE_ACCESS = "access";
  public static final String TOKEN_USE_REFRESH = "refresh";
  public static final int MIN_KEY_BYTES = 32;
  private static final Duration CLOCK_SKEW = Duration.ofSeconds(30);

  private final NimbusJwtDecoder accessDecoder;
  private final NimbusJwtDecoder refreshDecoder;
  private final MACSigner signer;

  public JwtService(JwtProperties properties, Clock clock) {
    byte[] key = properties.signingKey().getBytes(StandardCharsets.UTF_8);
    if (key.length < MIN_KEY_BYTES) {
      throw new IllegalArgumentException(
          "learnrun.jwt.signing-key must be at least " + MIN_KEY_BYTES + " bytes");
    }
    signer = newSigner(key);
    accessDecoder = decoder(key, clock, TOKEN_USE_ACCESS);
    refreshDecoder = decoder(key, clock, TOKEN_USE_REFRESH);
  }

  public AccessTokenClaims verify(String token) {
    return decode(accessDecoder, token);
  }

  /** refresh JWT 서명·만료·용도만 본다. session 폐기·재사용 여부는 SessionService가 DB에서 확인한다. */
  public AccessTokenClaims verifyRefresh(String token) {
    return decode(refreshDecoder, token);
  }

  @SneakyThrows(JOSEException.class)
  public String issue(AccessTokenClaims claims, String tokenUse, Instant issuedAt, Duration ttl) {
    JWTClaimsSet set =
        new JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .subject(claims.userId().toString())
            .jwtID(UUID.randomUUID().toString())
            .issueTime(Date.from(issuedAt))
            .expirationTime(Date.from(issuedAt.plus(ttl)))
            .claim(SESSION_CLAIM, claims.sessionId().toString())
            .claim(TOKEN_USE_CLAIM, tokenUse)
            .build();
    SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), set);
    jwt.sign(signer);
    return jwt.serialize();
  }

  private AccessTokenClaims decode(NimbusJwtDecoder decoder, String token) {
    Jwt jwt;
    try {
      jwt = decoder.decode(token);
    } catch (JwtException e) {
      throw new InvalidAccessTokenException("invalid token");
    }
    if (jwt.getExpiresAt() == null) {
      throw new InvalidAccessTokenException("missing exp");
    }
    UUID userId = toUuidOrNull(jwt.getSubject());
    if (userId == null) {
      throw new InvalidAccessTokenException("invalid sub");
    }
    UUID sessionId = toUuidOrNull(jwt.getClaimAsString(SESSION_CLAIM));
    if (sessionId == null) {
      throw new InvalidAccessTokenException("invalid sid");
    }
    return new AccessTokenClaims(userId, sessionId);
  }

  private static NimbusJwtDecoder decoder(byte[] key, Clock clock, String tokenUse) {
    NimbusJwtDecoder decoder =
        NimbusJwtDecoder.withSecretKey(new SecretKeySpec(key, "HmacSHA256"))
            .macAlgorithm(MacAlgorithm.HS256)
            .build();
    JwtTimestampValidator timestamps = new JwtTimestampValidator(CLOCK_SKEW);
    timestamps.setClock(clock);
    decoder.setJwtValidator(
        new DelegatingOAuth2TokenValidator<>(
            timestamps, new JwtIssuerValidator(ISSUER), requireTokenUse(tokenUse)));
    return decoder;
  }

  private static OAuth2TokenValidator<Jwt> requireTokenUse(String expected) {
    return jwt ->
        expected.equals(jwt.getClaimAsString(TOKEN_USE_CLAIM))
            ? OAuth2TokenValidatorResult.success()
            : OAuth2TokenValidatorResult.failure(
                new OAuth2Error("invalid_token", "unexpected token_use", null));
  }

  @SneakyThrows(KeyLengthException.class)
  private static MACSigner newSigner(byte[] key) {
    return new MACSigner(key);
  }

  @Nullable
  private static UUID toUuidOrNull(@Nullable String value) {
    if (value == null) {
      return null;
    }
    try {
      return UUID.fromString(value);
    } catch (RuntimeException e) {
      return null;
    }
  }
}
