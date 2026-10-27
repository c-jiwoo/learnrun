package com.learnrun.feedback.admin;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.shared.error.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 검증된 앱 계정을 Google 허용 목록과 연결한다. 운영 기록에는 subject 원문 대신 SHA-256만 남긴다. */
@Component
@RequiredArgsConstructor
public class OperatorIdentity {
  private final JdbcTemplate jdbc;
  private final OperatorProperties properties;

  public Optional<String> subject(AuthenticatedUser user) {
    return jdbc
        .queryForList(
            "SELECT provider_subject FROM users WHERE id = ? AND provider = 'GOOGLE' AND status = 'ACTIVE'",
            String.class,
            user.userId())
        .stream()
        .filter(properties.subjects()::contains)
        .findFirst();
  }

  public String hash(AuthenticatedUser user) {
    String subject =
        subject(user)
            .orElseThrow(
                () -> new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "운영자 권한이 필요해요."));
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256")
                  .digest(subject.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256을 사용할 수 없다", e);
    }
  }
}
