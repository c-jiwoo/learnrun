package com.learnrun.auth;

import com.learnrun.shared.error.ConflictException;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * 닉네임 겹침 확인(019 FR-002·FR-003). 탈퇴 대기 계정도 실제 삭제 전까지 닉네임을 잡고 있다. 미리 확인해도 동시에 저장하면 유일 제약 {@code
 * users_nickname_key_key}에 걸리므로 그 위반도 409 {@code NICKNAME_TAKEN}으로 바꾼다.
 */
@Component
@RequiredArgsConstructor
public class NicknameRegistry {
  static final String UNIQUE_CONSTRAINT = "users_nickname_key_key";

  private final JdbcTemplate jdbc;

  /** [nickname]은 {@link Nicknames#normalize}를 거친 값이다. [owner]가 이미 쓰는 닉네임이면 겹친다고 보지 않는다. */
  public boolean isTaken(String nickname, @Nullable UUID owner) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            """
            SELECT EXISTS (
                SELECT 1 FROM users WHERE nickname_key = lower(?) AND id IS DISTINCT FROM ?)
            """,
            Boolean.class,
            nickname,
            owner));
  }

  /** 겹치면 409 {@code NICKNAME_TAKEN}. */
  public void requireAvailable(String nickname, @Nullable UUID owner) {
    if (isTaken(nickname, owner)) {
      throw taken();
    }
  }

  /** [write] 중 닉네임 유일 제약 위반을 409 {@code NICKNAME_TAKEN}으로 바꾼다. 트랜잭션은 그대로 롤백된다. */
  public <T> T guard(Supplier<T> write) {
    try {
      return write.get();
    } catch (DuplicateKeyException e) {
      if (String.valueOf(e.getMessage()).contains(UNIQUE_CONSTRAINT)) {
        throw taken();
      }
      throw e;
    }
  }

  private static ConflictException taken() {
    return new ConflictException(
        AuthErrorCodes.NICKNAME_TAKEN, "이미 쓰는 닉네임이에요.", Map.of("field", "nickname"));
  }
}
