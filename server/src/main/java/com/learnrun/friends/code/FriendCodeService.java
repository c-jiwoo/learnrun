package com.learnrun.friends.code;

import com.learnrun.friends.FriendsProperties;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 친구 코드 발급·재발급·조회(data-model 2절, research R4). 처음 친구 화면을 볼 때 발급하고, 재발급하면 이전 코드에 {@code revoked_at}을
 * 찍는다. 무효가 된 코드 행은 지우지 않아 다른 사용자에게 다시 발급되지 않는다(PK).
 */
@Service
@RequiredArgsConstructor
public class FriendCodeService {
  // 무작위 코드가 이미 쓰인 코드와 겹칠 때 다시 뽑는 횟수. 31^8 공간이라 사실상 한 번에 끝난다.
  private static final int MAX_ATTEMPTS = 5;

  private final JdbcTemplate jdbc;
  private final FriendCodeGenerator generator;
  private final FriendsProperties properties;
  private final Clock clock;

  /** 화면에 보여 줄 내 코드. */
  public record FriendCode(String code, String shareUrl, Instant issuedAt) {}

  /** 유효한 코드가 없으면 발급한다. 첫 조회가 동시에 와도 사용자당 하나만 남는다. */
  @Transactional
  public FriendCode currentOrIssue(UUID userId) {
    Optional<FriendCode> current = current(userId);
    if (current.isPresent()) {
      return current.get();
    }
    return issue(userId);
  }

  /** 이전 코드를 무효로 하고 새 코드를 발급한다. 친구·요청은 그대로다. */
  @Transactional
  public FriendCode reissue(UUID userId) {
    jdbc.update(
        "UPDATE friend_codes SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL",
        clock.instant().atOffset(ZoneOffset.UTC),
        userId);
    return issue(userId);
  }

  /** 정규화한 코드의 주인. 무효가 된 코드와 ACTIVE가 아닌 계정의 코드는 없는 것과 같다. */
  @Transactional(readOnly = true)
  public Optional<UUID> findOwner(String code) {
    return jdbc
        .queryForList(
            """
            SELECT c.user_id FROM friend_codes c JOIN users u ON u.id = c.user_id
            WHERE c.code = ? AND c.revoked_at IS NULL AND u.status = 'ACTIVE'""",
            UUID.class,
            code)
        .stream()
        .findFirst();
  }

  private FriendCode issue(UUID userId) {
    for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
      // 같은 사용자의 유효 코드(partial unique)나 다른 사람이 쓴 코드(PK)와 겹치면 넣지 않고 다시 본다.
      jdbc.update(
          """
          INSERT INTO friend_codes (code, user_id, issued_at) VALUES (?, ?, ?)
          ON CONFLICT DO NOTHING""",
          generator.next(),
          userId,
          clock.instant().atOffset(ZoneOffset.UTC));
      Optional<FriendCode> current = current(userId);
      if (current.isPresent()) {
        return current.get();
      }
    }
    throw new IllegalStateException("친구 코드를 발급하지 못했다");
  }

  private Optional<FriendCode> current(UUID userId) {
    List<FriendCode> codes =
        jdbc.query(
            "SELECT code, issued_at FROM friend_codes WHERE user_id = ? AND revoked_at IS NULL",
            (rs, rowNum) -> {
              String code = rs.getString("code");
              Timestamp issuedAt = rs.getTimestamp("issued_at");
              return new FriendCode(code, properties.shareUrl(code), issuedAt.toInstant());
            },
            userId);
    return codes.stream().findFirst();
  }
}
