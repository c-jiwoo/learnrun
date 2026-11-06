package com.learnrun.milestone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.PostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;

class DistanceMilestoneMigrationTest extends PostgresIntegrationTest {
  @Autowired private DataSource dataSource;

  @Test
  void V30_preservesExistingRunsAndAddsOwnerAndUniqueConstraints() {
    TestAccount account = createAccount();
    TestAccount other = createAccount();
    UUID run = insertRun(account.userId());
    String before =
        jdbc.queryForObject(
            "SELECT row_to_json(r)::text FROM runs r WHERE id=?", String.class, run);
    String schema = "milestone_upgrade_" + UUID.randomUUID().toString().replace("-", "");
    try {
      Flyway.configure()
          .dataSource(dataSource)
          .schemas(schema)
          .defaultSchema(schema)
          .locations("classpath:db/migration")
          .target("29")
          .load()
          .migrate();
      copyFromPublic(schema, "users");
      copyFromPublic(schema, "runs");
      copyFromPublic(schema, "user_profiles");
      jdbc.update(
          "UPDATE "
              + schema
              + ".user_profiles SET friend_notification_public=true,"
              + " friend_notification_receive=false,"
              + " friend_share_prompted_at='2026-10-26T01:02:03Z' WHERE user_id=?",
          account.userId());
      jdbc.update(
          "INSERT INTO "
              + schema
              + ".friendships (user_a,user_b,created_at)"
              + " VALUES (LEAST(?::uuid,?::uuid),GREATEST(?::uuid,?::uuid),'2026-10-26T01:00:00Z')",
          account.userId(),
          other.userId(),
          account.userId(),
          other.userId());
      String friendBefore =
          jdbc.queryForObject(
              "SELECT row_to_json(f)::text FROM " + schema + ".friendships f", String.class);
      String profileBefore =
          jdbc.queryForObject(
              "SELECT row_to_json(p)::text FROM " + schema + ".user_profiles p WHERE user_id=?",
              String.class,
              account.userId());
      Flyway.configure()
          .dataSource(dataSource)
          .schemas(schema)
          .defaultSchema(schema)
          .locations("classpath:db/migration")
          .target("30")
          .load()
          .migrate();
      assertEquals(
          friendBefore,
          jdbc.queryForObject(
              "SELECT row_to_json(f)::text FROM " + schema + ".friendships f", String.class));
      assertEquals(
          profileBefore,
          jdbc.queryForObject(
              "SELECT row_to_json(p)::text FROM " + schema + ".user_profiles p WHERE user_id=?",
              String.class,
              account.userId()));
      assertEquals(
          before,
          jdbc.queryForObject(
              "SELECT row_to_json(r)::text FROM " + schema + ".runs r WHERE id=?",
              String.class,
              run));
      String sql =
          "INSERT INTO "
              + schema
              + ".distance_milestones"
              + " (id,user_id,target_key,catalog_version,run_id,cumulative_before_meters,cumulative_after_meters,reached_at,revision,updated_at,change_seq)"
              + " VALUES (?,?,'EIFFEL_TOWER','draft-2026-10-19',?,0,500,now(),1,now(),1)";
      jdbc.update(sql, UUID.randomUUID(), account.userId(), run);
      assertThrows(
          DataAccessException.class,
          () -> jdbc.update(sql, UUID.randomUUID(), account.userId(), run));
      assertThrows(
          DataAccessException.class,
          () -> jdbc.update(sql, UUID.randomUUID(), other.userId(), run));
      assertEquals(
          1,
          jdbc.queryForObject(
              "SELECT count(*) FROM " + schema + ".distance_milestones", Integer.class));
      jdbc.update("DELETE FROM " + schema + ".users WHERE id=?", account.userId());
      assertEquals(
          0,
          jdbc.queryForObject(
              "SELECT count(*) FROM " + schema + ".distance_milestones", Integer.class));
      assertTrue(
          jdbc.queryForObject("SELECT count(*) FROM " + schema + ".runs", Integer.class) == 0);
    } finally {
      jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }
  }

  /**
   * V29까지 적용한 schema에 지금 public 행을 옮긴다. 뒤 migration이 더한 열(예: V39 users.data_reset_at)은 V29 표에 없고, 뒤
   * migration이 지운 열(예: V44 user_profiles.auto_pause)은 public에 없으므로 두 표에 모두 있는 열만 이름으로 골라 복사한다.
   */
  private void copyFromPublic(String schema, String table) {
    String columns =
        String.join(
            ",",
            jdbc.queryForList(
                "SELECT c.column_name FROM information_schema.columns c"
                    + " WHERE c.table_schema = ? AND c.table_name = ?"
                    + " AND EXISTS (SELECT 1 FROM information_schema.columns p WHERE p.table_schema = 'public'"
                    + " AND p.table_name = c.table_name AND p.column_name = c.column_name)"
                    + " ORDER BY c.ordinal_position",
                String.class,
                schema,
                table));
    jdbc.execute(
        "INSERT INTO "
            + schema
            + "."
            + table
            + " ("
            + columns
            + ") SELECT "
            + columns
            + " FROM public."
            + table);
  }
}
