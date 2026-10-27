package com.learnrun.auth;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.proc.BadJOSEException;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Google ID token의 서명(RS256)·issuer·audience·expiry를 검사한다(research 4절, Google 서버 검증 지침). challenge
 * nonce 대조는 {@link AuthChallengeService}가 한다. 여기서는 nonce가 있는지만 본다.
 */
@Component
public class GoogleIdTokenVerifier {
  public static final Set<String> ISSUERS =
      Set.of("accounts.google.com", "https://accounts.google.com");
  private static final Duration CLOCK_SKEW = Duration.ofSeconds(30);

  private final GoogleProperties properties;
  private final Clock clock;
  private final DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();

  public GoogleIdTokenVerifier(GoogleKeySource keys, GoogleProperties properties, Clock clock) {
    this.properties = properties;
    this.clock = clock;
    processor.setJWSKeySelector(
        new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, keys.jwkSource()));
    // exp는 주입한 Clock으로 직접 검사한다.
    processor.setJWTClaimsSetVerifier((claims, context) -> {});
  }

  public GoogleIdentity verify(String idToken) {
    JWTClaimsSet claims;
    try {
      claims = processor.process(idToken, null);
    } catch (ParseException | BadJOSEException | JOSEException e) {
      throw new GoogleTokenInvalidException();
    }
    Instant now = clock.instant();
    Date expirationTime = claims.getExpirationTime();
    if (expirationTime == null) {
      throw new GoogleTokenInvalidException();
    }
    Instant expiresAt = expirationTime.toInstant();
    Date issueTime = claims.getIssueTime();
    boolean valid =
        claims.getIssuer() != null
            && ISSUERS.contains(claims.getIssuer())
            && hasAllowedAudience(claims.getAudience())
            && now.isBefore(expiresAt.plus(CLOCK_SKEW))
            && (issueTime == null || !issueTime.toInstant().isAfter(now.plus(CLOCK_SKEW)));
    String subject = claims.getSubject();
    String nonce = claims.getClaim("nonce") instanceof String text ? text : null;
    if (!valid || subject == null || subject.isBlank() || nonce == null || nonce.isEmpty()) {
      throw new GoogleTokenInvalidException();
    }
    String email = claims.getClaim("email") instanceof String text && !text.isBlank() ? text : null;
    return new GoogleIdentity(subject, nonce, email);
  }

  private boolean hasAllowedAudience(List<String> audience) {
    if (audience == null) {
      return false;
    }
    return audience.stream().anyMatch(aud -> aud != null && properties.clientIds().contains(aud));
  }
}
