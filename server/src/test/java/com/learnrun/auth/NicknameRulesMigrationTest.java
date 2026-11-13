package com.learnrun.auth;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.EmbeddedPostgresSupport;
import java.text.Normalizer;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * V52 닉네임 규칙(019 FR-002, research R3). V51까지 쌓인 닉네임에서 허용 밖 글자를 지우고, 2자 미만은 {@code 러너}, 겹치는 값은 늦게
 * 가입한 계정부터 숫자를 붙인 뒤 글자 CHECK와 대소문자 무시 유일 제약을 건다.
 */
class NicknameRulesMigrationTest {
  private static final OffsetDateTime BASE =
      OffsetDateTime.of(2026, 10, 1, 0, 0, 0, 0, ZoneOffset.UTC);

  @Test
  void 기존_닉네임을_정리하고_유일_제약을_건다() {
    DataSource db = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(db, "51").migrate();
    JdbcTemplate jdbc = new JdbcTemplate(db);
    UUID spaced = insertUser(jdbc, "달리는 러너!", 0);
    UUID emoji = insertUser(jdbc, "😀a", 1);
    UUID first = insertUser(jdbc, "Runner", 2);
    UUID upper = insertUser(jdbc, "RUNNER", 3);
    UUID lower = insertUser(jdbc, "runner", 4);
    UUID taken = insertUser(jdbc, "runner2", 5);
    UUID longName = insertUser(jdbc, "가나다라마바사아자차카타", 6);
    UUID longDup = insertUser(jdbc, "가나다라마바사아자차카타", 7);
    UUID decomposed = insertUser(jdbc, Normalizer.normalize("한글", Normalizer.Form.NFD), 8);
    UUID jamo = insertUser(jdbc, "ㅋㅋ", 9);

    var result = EmbeddedPostgresSupport.flyway(db).migrate();

    assertTrue(result.migrations.stream().anyMatch(it -> it.version.equals("52")));
    assertEquals("달리는러너", nickname(jdbc, spaced));
    // 한 글자만 남으면 기본 닉네임이 된다. 홑자모만 있던 닉네임도 같다. 겹치는 두 번째부터 숫자가 붙는다.
    assertEquals("러너", nickname(jdbc, emoji));
    assertEquals("러너2", nickname(jdbc, jamo));
    // 대소문자만 다른 값은 겹친다. 먼저 가입한 계정이 그대로 쓰고, 이미 있는 runner2는 건너뛴다.
    assertEquals("Runner", nickname(jdbc, first));
    assertEquals("RUNNER3", nickname(jdbc, upper));
    assertEquals("runner4", nickname(jdbc, lower));
    assertEquals("runner2", nickname(jdbc, taken));
    // 12자를 넘으면 앞부분을 자른다.
    assertEquals("가나다라마바사아자차카타", nickname(jdbc, longName));
    assertEquals("가나다라마바사아자차카2", nickname(jdbc, longDup));
    assertEquals("한글", nickname(jdbc, decomposed));
    assertEquals(
        "runner4",
        jdbc.queryForObject("SELECT nickname_key FROM users WHERE id = ?", String.class, lower));

    // 바뀐 닉네임만 이전 값과 함께 백업 표에 남는다.
    assertEquals(
        7,
        jdbc.queryForObject("SELECT count(*) FROM nickname_migration_v52_backup", Integer.class));
    assertEquals(
        "달리는 러너!",
        jdbc.queryForObject(
            "SELECT old_nickname FROM nickname_migration_v52_backup WHERE user_id = ?",
            String.class,
            spaced));
    assertEquals(
        "RUNNER3",
        jdbc.queryForObject(
            "SELECT new_nickname FROM nickname_migration_v52_backup WHERE user_id = ?",
            String.class,
            upper));
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM nickname_migration_v52_backup WHERE user_id IN (?, ?, ?)",
            Integer.class,
            first,
            taken,
            longName));
    // 임시 인덱스는 남지 않는다.
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM pg_indexes WHERE indexname = 'users_nickname_lower_v52_tmp'",
            Integer.class));

    // 대소문자만 다른 새 닉네임은 유일 제약에 걸린다.
    assertThrows(DuplicateKeyException.class, () -> insertUser(jdbc, "rUnNeR", 10));
    // 허용 밖 글자는 CHECK에 걸린다.
    assertThrows(DataIntegrityViolationException.class, () -> insertUser(jdbc, "러너 01", 11));
    assertThrows(DataIntegrityViolationException.class, () -> insertUser(jdbc, "러ㄴ", 12));
    assertDoesNotThrow(() -> insertUser(jdbc, "새러너01", 13));
  }

  private static String nickname(JdbcTemplate jdbc, UUID id) {
    return jdbc.queryForObject("SELECT nickname FROM users WHERE id = ?", String.class, id);
  }

  private static UUID insertUser(JdbcTemplate jdbc, String nickname, int order) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status,
            age_verified_at, age_verified_on, account_hint)
        VALUES (?, 'GOOGLE', ?, ?, ?, 'ACTIVE', now(), CURRENT_DATE, '0123456789abcdef')
        """,
        id,
        "nickname-rules-" + id,
        nickname,
        BASE.plusMinutes(order));
    return id;
  }
}
