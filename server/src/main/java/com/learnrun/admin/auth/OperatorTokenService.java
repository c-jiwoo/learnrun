package com.learnrun.admin.auth;

import com.learnrun.auth.InvalidAccessTokenException;
import com.learnrun.auth.JwtProperties;
import com.learnrun.auth.JwtService;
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
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Service;

/**
 * 운영자 JWT 발급·검증(016 research R2). 앱 JWT와 같은 서명 키·issuer를 쓰고 {@code token_use=operator}로 구분한다. 앱
 * {@link JwtService}는 token_use가 access·refresh가 아니면 거절하고, 여기서는 operator가 아니면 거절해 서로 바꿔 쓸 수 없다.
 */
@Service
public class OperatorTokenService {
  public static final String TOKEN_USE_OPERATOR = "operator";
  private static final Duration CLOCK_SKEW = Duration.ofSeconds(30);

  private final NimbusJwtDecoder decoder;
  private final MACSigner signer;

  public OperatorTokenService(JwtProperties properties, Clock clock) {
    byte[] key = properties.signingKey().getBytes(StandardCharsets.UTF_8);
    signer = newSigner(key);
    decoder =
        NimbusJwtDecoder.withSecretKey(new SecretKeySpec(key, "HmacSHA256"))
            .macAlgorithm(MacAlgorithm.HS256)
            .build();
    JwtTimestampValidator timestamps = new JwtTimestampValidator(CLOCK_SKEW);
    timestamps.setClock(clock);
    decoder.setJwtValidator(
        new DelegatingOAuth2TokenValidator<>(
            timestamps,
            new JwtIssuerValidator(JwtService.ISSUER),
            jwt ->
                TOKEN_USE_OPERATOR.equals(jwt.getClaimAsString(JwtService.TOKEN_USE_CLAIM))
                    ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "unexpected token_use", null))));
  }

  @SneakyThrows(JOSEException.class)
  public String issue(OperatorClaims claims, Instant issuedAt) {
    JWTClaimsSet set =
        new JWTClaimsSet.Builder()
            .issuer(JwtService.ISSUER)
            .subject(claims.subjectHash())
            .jwtID(UUID.randomUUID().toString())
            .issueTime(Date.from(issuedAt))
            .expirationTime(Date.from(claims.expiresAt()))
            .claim(JwtService.SESSION_CLAIM, claims.sessionId().toString())
            .claim(JwtService.TOKEN_USE_CLAIM, TOKEN_USE_OPERATOR)
            .build();
    SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), set);
    jwt.sign(signer);
    return jwt.serialize();
  }

  /** 서명·만료·용도만 본다. 세션 폐기·허용 목록은 {@link OperatorSessionService}가 확인한다. */
  public OperatorClaims verify(String token) {
    Jwt jwt;
    try {
      jwt = decoder.decode(token);
    } catch (JwtException e) {
      throw new InvalidAccessTokenException("invalid operator token");
    }
    String subjectHash = jwt.getSubject();
    String sessionId = jwt.getClaimAsString(JwtService.SESSION_CLAIM);
    if (jwt.getExpiresAt() == null
        || subjectHash == null
        || subjectHash.isBlank()
        || sessionId == null) {
      throw new InvalidAccessTokenException("invalid operator claims");
    }
    try {
      return new OperatorClaims(subjectHash, UUID.fromString(sessionId), jwt.getExpiresAt());
    } catch (IllegalArgumentException e) {
      throw new InvalidAccessTokenException("invalid sid");
    }
  }

  @SneakyThrows(KeyLengthException.class)
  private static MACSigner newSigner(byte[] key) {
    return new MACSigner(key);
  }
}
