package com.learnrun.friends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.friends.relation.FriendPair;
import com.learnrun.support.EmbeddedPostgresSupport;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/** V29 친구 표(014 data-model). 새 DB와 V28에서 올리는 DB 모두에 적용되고, 쌍·상태 제약과 계정 삭제 cascade를 지킨다. */
class FriendsMigrationEmbeddedPostgresTest {
  private static final List<String> TABLES =
      List.of(
          "friend_blocks",
          "friend_codes",
          "friend_requests",
          "friend_run_checks",
          "friend_run_daily",
          "friendships");

  @Test
  void 새_DB와_V28_DB_모두에_적용되고_프로필_두_열의_기본값이_들어간다() {
    DataSource fresh = EmbeddedPostgresSupport.newDatabase();
    var result = EmbeddedPostgresSupport.flyway(fresh).migrate();
    assertTrue(result.migrations.stream().anyMatch(it -> it.version.equals("29")));
    assertFriendTables(new JdbcTemplate(fresh));

    DataSource upgrade = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(upgrade, "28").migrate();
    JdbcTemplate jdbc = new JdbcTemplate(upgrade);
    UUID existing = insertUser(jdbc);
    insertProfile(jdbc, existing);

    var upgraded = EmbeddedPostgresSupport.flyway(upgrade).migrate();

    assertTrue(upgraded.migrations.stream().anyMatch(it -> it.version.equals("29")));
    assertFriendTables(jdbc);
    assertEquals(
        Boolean.TRUE,
        jdbc.queryForObject(
            "SELECT friend_notification_receive FROM user_profiles WHERE user_id = ?",
            Boolean.class,
            existing));
    assertNull(
        jdbc.queryForObject(
            "SELECT friend_share_prompted_at FROM user_profiles WHERE user_id = ?",
            Object.class,
            existing));
  }

  @Test
  void 친구_관계는_작은_id가_앞이고_쌍당_한_행이다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID one = insertUser(jdbc);
    UUID two = insertUser(jdbc);
    FriendPair pair = FriendPair.of(one, two);
    UUID low = pair.low();
    UUID high = pair.high();

    insertFriendship(jdbc, low, high);

    assertThrows(DataAccessException.class, () -> insertFriendship(jdbc, low, high));
    assertThrows(DataAccessException.class, () -> insertFriendship(jdbc, high, low));
    assertThrows(DataAccessException.class, () -> insertFriendship(jdbc, low, low));
  }

  @Test
  void 같은_방향의_살아_있는_요청은_하나이고_끝난_요청은_다시_만들_수_있다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID requester = insertUser(jdbc);
    UUID addressee = insertUser(jdbc);

    UUID first = insertRequest(jdbc, requester, addressee, "PENDING");
    assertThrows(
        DataAccessException.class, () -> insertRequest(jdbc, requester, addressee, "PENDING"));
    // 반대 방향은 별개다(맞요청은 서비스가 수락으로 처리한다).
    insertRequest(jdbc, addressee, requester, "PENDING");

    jdbc.update(
        "UPDATE friend_requests SET status = 'REJECTED', responded_at = now() WHERE id = ?", first);
    // 거절된 요청도 만료 전까지 살아 있는 요청이다(research R8).
    assertThrows(
        DataAccessException.class, () -> insertRequest(jdbc, requester, addressee, "PENDING"));

    jdbc.update("UPDATE friend_requests SET status = 'EXPIRED' WHERE id = ?", first);
    insertRequest(jdbc, requester, addressee, "PENDING");

    assertThrows(
        DataAccessException.class, () -> insertRequest(jdbc, requester, requester, "PENDING"));
    assertThrows(
        DataAccessException.class, () -> insertRequest(jdbc, requester, addressee, "UNKNOWN"));
    // 수락·거절·취소는 응답 시각이 있어야 한다.
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "UPDATE friend_requests SET status = 'ACCEPTED' WHERE requester_id = ? AND status = 'PENDING'",
                addressee));
  }

  @Test
  void 사용자당_유효한_코드는_하나이고_형식이_틀린_코드는_거절한다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID user = insertUser(jdbc);

    insertCode(jdbc, "ABCD2345", user);
    assertThrows(DataAccessException.class, () -> insertCode(jdbc, "WXYZ6789", user));

    jdbc.update("UPDATE friend_codes SET revoked_at = now() WHERE code = 'ABCD2345'");
    insertCode(jdbc, "WXYZ6789", user);

    // 무효가 된 코드도 행이 남아 다시 발급할 수 없다.
    assertThrows(DataAccessException.class, () -> insertCode(jdbc, "ABCD2345", insertUser(jdbc)));
    // 0 O 1 I L과 소문자는 쓰지 않는다.
    for (String invalid :
        List.of(
            "ABCD0345", "ABCDO345", "ABCD1345", "ABCDI345", "ABCDL345", "abcd2345", "ABC2345")) {
      assertThrows(
          DataAccessException.class, () -> insertCode(jdbc, invalid, insertUser(jdbc)), invalid);
    }
  }

  @Test
  void 판정_기록과_묶음은_run당_날짜당_하나이고_다른_계정_run은_거절한다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID runner = insertUser(jdbc);
    UUID other = insertUser(jdbc);
    UUID run = insertRun(jdbc, runner);

    insertCheck(jdbc, run, runner, "SENT");
    insertDaily(jdbc, runner, run);

    assertThrows(DataAccessException.class, () -> insertCheck(jdbc, run, runner, "SENT"));
    assertThrows(
        DataAccessException.class, () -> insertDaily(jdbc, runner, insertRun(jdbc, runner)));
    assertThrows(
        DataAccessException.class,
        () -> insertCheck(jdbc, insertRun(jdbc, runner), runner, "SKIPPED_OTHER"));
    assertThrows(
        DataAccessException.class, () -> insertCheck(jdbc, insertRun(jdbc, runner), other, "SENT"));
  }

  @Test
  void 계정을_지우면_그_사용자의_친구_행이_모두_지워지고_다른_계정은_그대로다() {
    JdbcTemplate jdbc = new JdbcTemplate(EmbeddedPostgresSupport.migratedDatabase());
    UUID owner = insertUser(jdbc);
    UUID friend = insertUser(jdbc);
    UUID stranger = insertUser(jdbc);
    UUID run = insertRun(jdbc, owner);
    UUID friendRun = insertRun(jdbc, friend);

    insertCode(jdbc, "ABCD2345", owner);
    insertCode(jdbc, "WXYZ6789", friend);
    UUID request = insertRequest(jdbc, owner, friend, "PENDING");
    insertRequest(jdbc, stranger, friend, "PENDING");
    FriendPair pair = FriendPair.of(owner, friend);
    insertFriendship(jdbc, pair.low(), pair.high());
    jdbc.update(
        "INSERT INTO friend_blocks (blocker_id, blocked_id, created_at) VALUES (?, ?, now())",
        stranger,
        owner);
    insertCheck(jdbc, run, owner, "SENT");
    insertDaily(jdbc, owner, run);
    insertCheck(jdbc, friendRun, friend, "SKIPPED_SHORT");

    jdbc.update("DELETE FROM users WHERE id = ?", owner);

    assertEquals(0, count(jdbc, "friend_codes WHERE user_id = ?", owner));
    assertEquals(0, count(jdbc, "friend_requests WHERE id = ?", request));
    assertEquals(0, count(jdbc, "friendships WHERE user_a = ? OR user_b = ?", owner, owner));
    assertEquals(0, count(jdbc, "friend_blocks WHERE blocked_id = ?", owner));
    assertEquals(0, count(jdbc, "friend_run_checks WHERE user_id = ?", owner));
    assertEquals(0, count(jdbc, "friend_run_daily WHERE user_id = ?", owner));
    assertEquals(1, count(jdbc, "friend_codes WHERE user_id = ?", friend));
    assertEquals(1, count(jdbc, "friend_requests WHERE requester_id = ?", stranger));
    assertEquals(1, count(jdbc, "friend_run_checks WHERE user_id = ?", friend));
  }

  private static void assertFriendTables(JdbcTemplate jdbc) {
    List<String> tables =
        jdbc.queryForList(
            "SELECT table_name FROM information_schema.tables"
                + " WHERE table_schema = 'public' AND (table_name LIKE 'friend%')"
                + " ORDER BY table_name",
            String.class);
    assertEquals(TABLES, tables);
    assertEquals(
        2,
        count(
            jdbc,
            "information_schema.columns WHERE table_name = 'user_profiles'"
                + " AND column_name IN ('friend_notification_receive', 'friend_share_prompted_at')"));
  }

  private static int count(JdbcTemplate jdbc, String fromWhere, Object... args) {
    Integer value = jdbc.queryForObject("SELECT count(*) FROM " + fromWhere, Integer.class, args);
    return value == null ? 0 : value;
  }

  private static void insertCode(JdbcTemplate jdbc, String code, UUID user) {
    jdbc.update(
        "INSERT INTO friend_codes (code, user_id, issued_at) VALUES (?, ?, now())", code, user);
  }

  private static UUID insertRequest(
      JdbcTemplate jdbc, UUID requester, UUID addressee, String status) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO friend_requests (id, requester_id, addressee_id, status, created_at, expires_at)
        VALUES (?, ?, ?, ?, now(), now() + interval '30 days')
        """,
        id,
        requester,
        addressee,
        status);
    return id;
  }

  private static void insertFriendship(JdbcTemplate jdbc, UUID a, UUID b) {
    jdbc.update("INSERT INTO friendships (user_a, user_b, created_at) VALUES (?, ?, now())", a, b);
  }

  private static void insertCheck(JdbcTemplate jdbc, UUID run, UUID user, String outcome) {
    jdbc.update(
        """
        INSERT INTO friend_run_checks (run_id, user_id, local_date, outcome, checked_at, ended_at, moving_ms)
        VALUES (?, ?, DATE '2026-10-19', ?, now(), now(), 1920000)
        """,
        run,
        user,
        outcome);
  }

  private static void insertDaily(JdbcTemplate jdbc, UUID user, UUID run) {
    jdbc.update(
        """
        INSERT INTO friend_run_daily (user_id, local_date, run_id, sent_at, recipient_count, today)
        VALUES (?, DATE '2026-10-19', ?, now(), 2, true)
        """,
        user,
        run);
  }

  private static void insertProfile(JdbcTemplate jdbc, UUID user) {
    jdbc.update(
        """
        INSERT INTO user_profiles (user_id, default_phone_position, updated_at)
        VALUES (?, 'POCKET', now())
        """,
        user);
  }

  private static UUID insertUser(JdbcTemplate jdbc) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status,
            age_verified_at, age_verified_on, account_hint)
        VALUES (?, 'GOOGLE', ?, '러너' || left(md5(random()::text), 8), now(), 'ACTIVE', now(), CURRENT_DATE, '0123456789abcdef')
        """,
        id,
        "friends-" + id);
    return id;
  }

  private static UUID insertRun(JdbcTemplate jdbc, UUID owner) {
    UUID run = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id,
            local_date, belonging_week, start_snapshot, updated_at)
        VALUES (?, ?, '1.1.0', 'MAINTENANCE', 'PHONE', now(), 'Asia/Seoul', DATE '2026-10-19',
            DATE '2026-10-19', '{}', now())
        """,
        run,
        owner);
    return run;
  }
}
