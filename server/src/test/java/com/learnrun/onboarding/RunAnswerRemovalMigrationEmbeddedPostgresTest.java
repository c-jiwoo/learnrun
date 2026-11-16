package com.learnrun.onboarding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.EmbeddedPostgresSupport;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/** V55 온보딩 맞춤 질문 제거(S15P31E104-622). 맞춤 질문 답 열을 지우고, 맞춤 질문 단계까지 저장한 진행 상태는 경험 단계로 바꾼다. */
class RunAnswerRemovalMigrationEmbeddedPostgresTest {
  @Test
  void V54까지의_맞춤_질문_답은_빠지고_진행_상태는_경험_단계로_남는다() throws Exception {
    DataSource db = EmbeddedPostgresSupport.newDatabase();
    EmbeddedPostgresSupport.flyway(db, "54").migrate();
    JdbcTemplate jdbc = new JdbcTemplate(db);
    UUID user = insertUser(jdbc);
    jdbc.update(
        """
        INSERT INTO user_profiles (user_id, default_phone_position, experience, continuous_run_answer_minutes, updated_at)
        VALUES (?, 'POCKET', 'NEW', 5, now())
        """,
        user);
    jdbc.update(
        """
        INSERT INTO onboarding_progress (user_id, last_saved_step, started_at, last_saved_at,
            run_answer_choice, updated_at, revision)
        VALUES (?, 'RUN_ANSWER', now(), now(), 'FROM_5_TO_10', now(), 2)
        """,
        user);
    var result = EmbeddedPostgresSupport.flyway(db).migrate();

    assertTrue(result.migrations.stream().anyMatch(it -> it.version.equals("55")));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.queryForObject(
                "SELECT continuous_run_answer_minutes FROM user_profiles", Integer.class));
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.queryForObject("SELECT run_answer_choice FROM onboarding_progress", String.class));
    assertEquals(
        "NEW",
        jdbc.queryForObject(
            "SELECT experience FROM user_profiles WHERE user_id = ?", String.class, user));
    assertEquals(
        "EXPERIENCE",
        jdbc.queryForObject(
            "SELECT last_saved_step FROM onboarding_progress WHERE user_id = ?",
            String.class,
            user));
    // 없어진 단계는 다시 넣을 수 없다.
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "UPDATE onboarding_progress SET last_saved_step = 'RUN_ANSWER' WHERE user_id = ?",
                user));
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
        "run-answer-removal-" + id);
    return id;
  }
}
