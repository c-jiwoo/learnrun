package com.learnrun.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresSpringTest;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T195(001 US7, SC-011): 기록 초기화가 계정 열이 있는 모든 표에서 남김 목록 밖 행을 지우고, 계정·닉네임·나이 확인·동의·감사 기록과 요청한
 * session은 남기는지 실제 PostgreSQL(embedded)에서 확인한다.
 *
 * <p>표 목록은 고정하지 않고 information_schema에서 계정 열을 가진 표를 모두 찾는다. 새 사용자 소유 표가 생기면 {@link #seed}에서 행을 넣지
 * 않았다는 실패가 나므로, 이 테스트·{@link AccountResetService}·data-model 18절 표를 같이 고친다.
 */
class AccountResetIntegrationTest extends EmbeddedPostgresSpringTest {
  /** 사용자를 가리키는 열 이름. 친구 표는 양쪽 계정을 다른 이름으로 가진다. */
  private static final List<String> ACCOUNT_COLUMNS =
      List.of(
          "user_id",
          "requester_id",
          "addressee_id",
          "user_a",
          "user_b",
          "blocker_id",
          "blocked_id",
          "target_user_id");

  /** 초기화 뒤에도 남는 표(spec FR-031 "남김"). user_profiles는 기본값 행 하나로 다시 만든다. */
  private static final Set<String> KEPT =
      Set.of(
          "public.consent_records",
          "public.auth_sessions",
          "public.deletion_challenges",
          "public.admin_audit_log",
          // 019 FR-021: 프로필 사진은 닉네임처럼 남긴다.
          "public.user_avatars",
          "public.user_profiles");

  private static final Instant AT = START.minus(Duration.ofHours(2));

  @AfterEach
  void cleanUnlinkedRows() {
    // 계정 FK가 없어 EmbeddedPostgresSpringTest의 users 삭제로 지워지지 않는 표.
    jdbc.update("DELETE FROM admin_audit_log");
    jdbc.update("DELETE FROM feedback_review_samples");
    jdbc.update("DELETE FROM training.training_records");
    jdbc.update("DELETE FROM training_link.training_jobs");
    jdbc.update("DELETE FROM training_link.pseudonym_links");
  }

  @Test
  @DisplayName("초기화하면 남김 목록 밖 계정 데이터가 모두 지워지고 계정·동의·감사 기록·현재 session은 남는다")
  void resetDeletesEverythingButAccount() {
    String subject = "google-reset-owner";
    JsonNode phone = signedUp(subject, signup());
    JsonNode tablet = json(signIn(subject, null));
    JsonNode otherPair = signedUp("google-reset-friend", signup());
    UUID owner = UUID.fromString(phone.get("userId").asText());
    UUID other = UUID.fromString(otherPair.get("userId").asText());
    seed(owner, other, "ABCDEFGH");
    UUID otherRun = run(other);
    UUID otherJourney = journey(other, UUID.randomUUID());
    fixedTimeDistance(otherRun);
    Map<String, Object> userBefore = userRow(owner);
    int consentsBefore = count("consent_records", owner);
    List<String> tables = accountTables();
    for (String table : tables) {
      if (!KEPT.contains(table) && rows(table, owner) == 0) {
        fail(table + "에 넣은 행이 없다. 새 사용자 소유 표면 seed·AccountResetService·data-model 18절에 더한다.");
      }
    }

    clock.advance(Duration.ofMinutes(1));
    String access = phone.get("accessToken").asText();
    MvcResult reset = resetData(access, resetToken(access));

    assertEquals(200, reset.getResponse().getStatus(), contentOf(reset));
    Instant resetAt = Instant.parse(json(reset).get("resetAt").asText());
    assertEquals(clock.instant(), resetAt);
    List<String> leftovers = new ArrayList<>();
    for (String table : tables) {
      if (!KEPT.contains(table) && rows(table, owner) > 0) {
        leftovers.add(table);
      }
    }
    assertEquals(List.of(), leftovers, "초기화 뒤 남은 계정 데이터");
    assertEquals(
        0, jdbc.queryForObject("SELECT count(*) FROM training.training_records", Integer.class));
    assertEquals(
        0, jdbc.queryForObject("SELECT count(*) FROM feedback_review_items", Integer.class));
    assertEquals(
        0, jdbc.queryForObject("SELECT count(*) FROM weekly_report_review_links", Integer.class));
    // 계약 1.6.0: 고정 시간 거리 실측은 계정 열이 없어 위 목록에 안 잡힌다. runs cascade로 이 계정 것만 지워진다.
    assertEquals(
        List.of(otherRun),
        jdbc.queryForList("SELECT run_id FROM run_fixed_time_distance_measurements", UUID.class));

    // 계정·닉네임·나이 확인·계정 확인값은 그대로이고 초기화 시각만 더해진다.
    Map<String, Object> userAfter = userRow(owner);
    for (String column :
        List.of(
            "nickname", "provider_subject", "age_verified_at", "age_verified_on", "account_hint")) {
      assertEquals(userBefore.get(column), userAfter.get(column), column);
    }
    assertEquals(
        resetAt,
        ((OffsetDateTime)
                Objects.requireNonNull(
                    jdbc.queryForObject(
                        "SELECT data_reset_at FROM users WHERE id = ?",
                        OffsetDateTime.class,
                        owner)))
            .toInstant());
    assertEquals(consentsBefore, count("consent_records", owner));
    assertEquals(1, count("user_avatars", owner));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM admin_audit_log WHERE target_user_id = ?", Integer.class, owner));
    // 프로필은 가입 직후 기본값이다.
    Map<String, Object> profile =
        jdbc.queryForMap("SELECT * FROM user_profiles WHERE user_id = ?", owner);
    for (String column :
        List.of(
            "experience",
            "axis",
            "goal",
            "target_distance_meters",
            "weekly_frequency",
            "current_weight_kg",
            "birth_year",
            "notification_time")) {
      assertNull(profile.get(column), column);
    }
    assertEquals(0L, ((Number) profile.get("revision")).longValue());
    // 018 주간 리포트 알림은 가입 때 기본값(켜짐)으로 돌아간다(018 FR-035).
    assertEquals(true, profile.get("weekly_report_notification_receive"));

    // 요청한 기기는 그대로 쓰고 다른 기기는 다시 로그인해야 한다.
    assertEquals(200, profile(access).getResponse().getStatus());
    assertEquals(401, profile(tablet.get("accessToken").asText()).getResponse().getStatus());
    assertEquals(401, refresh(tablet.get("refreshToken").asText()).getResponse().getStatus());
    assertEquals(200, refresh(phone.get("refreshToken").asText()).getResponse().getStatus());

    // 친구 상대 계정의 다른 데이터는 남고, 둘 사이 관계·요청·차단은 지워진다.
    assertEquals(1, count("runs", other));
    assertEquals(1, count("friend_codes", other));
    assertEquals(
        otherJourney,
        jdbc.queryForObject("SELECT id FROM journeys WHERE user_id = ?", UUID.class, other));
    assertEquals(
        otherRun, jdbc.queryForObject("SELECT id FROM runs WHERE user_id = ?", UUID.class, other));

    // 다시 로그인하면 초기화 시각을 받는다.
    JsonNode login = json(signIn(subject, null));
    assertEquals(resetAt, Instant.parse(login.get("dataResetAt").asText()));
    assertTrue(otherPair.get("dataResetAt").isNull());
  }

  @Test
  @DisplayName("stage_ladders를 가리키는 여정이 있는 계정도 FK 오류 없이 여정·스테이지가 0건이 된다")
  void resetDeletesJourneyPointingAtLadder() {
    JsonNode pair = signedUp("google-reset-journey", signup());
    String access = pair.get("accessToken").asText();
    UUID owner = UUID.fromString(pair.get("userId").asText());
    UUID runId = run(owner);
    UUID measurement = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms, distance_meters,
            end_reason, perceived_exertion, valid, measured_at, axis, revision, updated_at)
        VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 600000, 1500, 'USER', 3, true, ?, 'DURATION', 0, ?)
        """,
        measurement,
        owner,
        runId,
        at(),
        at());
    UUID reservation = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO ladder_reservations (id, user_id, measurement_id, axis, recommended_first_goal, reason,
            recommended_pace, boundary, status, revision, updated_at)
        VALUES (?, ?, ?, 'DURATION', '{}'::jsonb, 'r', '{}'::jsonb, 'INITIAL_SELECTION', 'AWAITING_SELECTION', 0, ?)
        """,
        reservation,
        owner,
        measurement,
        at());
    UUID ladder = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO stage_ladders (id, user_id, axis, source, ladder_reservation_id, basis_measurement_id,
            first_stage_number, first_stage_goal, first_pace_range, max_stage_number, rule_version, created_at,
            applied_at, updated_at)
        VALUES (?, ?, 'DURATION', 'FIRST_ASSESSMENT', ?, ?, 1, '{"axis":"DURATION","durationMs":600000}'::jsonb,
            '{"fastSecPerKm":300,"slowSecPerKm":400}'::jsonb, 10, 'v1', ?, ?, ?)
        """,
        ladder,
        owner,
        reservation,
        measurement,
        at(),
        at(),
        at());
    UUID journey = journey(owner, ladder);
    jdbc.update(
        "UPDATE ladder_reservations SET applied_journey_id = ?, journey_kind = 'EXTEND' WHERE id = ?",
        journey,
        reservation);
    jdbc.update(
        """
        INSERT INTO stage_states (user_id, current_stage_number, reached_at, axis, maintenance_goal, target_pace,
            ladder_id, first_stage_number, first_stage_goal, assessment_id, weekly_completed_runs, belonging_week,
            revision, updated_at, journey_id, journey_kind)
        VALUES (?, 1, ?, 'DURATION', '{}'::jsonb, '{}'::jsonb, ?, 1, '{}'::jsonb, ?, 0, DATE '2026-11-02', 0, ?,
            ?, 'EXTEND')
        """,
        owner,
        at(),
        ladder,
        measurement,
        at(),
        journey);
    fixedTimeDistance(runId);

    clock.advance(Duration.ofMinutes(1));
    MvcResult reset = resetData(access, resetToken(access));

    assertEquals(200, reset.getResponse().getStatus(), contentOf(reset));
    for (String table :
        List.of(
            "journeys",
            "stage_states",
            "stage_ladders",
            "ladder_reservations",
            "measurement_results",
            "runs")) {
      assertEquals(0, count(table, owner), table);
    }
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM run_fixed_time_distance_measurements WHERE run_id = ?",
            Integer.class,
            runId));
  }

  @Test
  @DisplayName("삭제 token으로 초기화하거나 초기화 token으로 삭제할 수 없다")
  void challengePurposesAreSeparated() {
    JsonNode pair = signedUp("google-reset-purpose", signup());
    String access = pair.get("accessToken").asText();
    UUID owner = UUID.fromString(pair.get("userId").asText());
    run(owner);

    MvcResult withDeletionToken = resetData(access, deletionToken(access));
    MvcResult deleteWithResetToken =
        call(
            delete(API + "/me").header("X-Deletion-Confirmation", resetToken(access)),
            null,
            access,
            true);

    assertEquals(422, withDeletionToken.getResponse().getStatus());
    assertEquals("DATA_RESET_CONFIRMATION_INVALID", errorCode(withDeletionToken));
    assertEquals(422, deleteWithResetToken.getResponse().getStatus());
    assertEquals("DELETION_CONFIRMATION_INVALID", errorCode(deleteWithResetToken));
    assertEquals(1, count("runs", owner));
    assertEquals(
        "ACTIVE",
        jdbc.queryForObject("SELECT status FROM users WHERE id = ?", String.class, owner));
  }

  @Test
  @DisplayName("만료·이미 쓴 초기화 token은 422이고 아무것도 지우지 않는다")
  void expiredOrUsedTokenKeepsData() {
    JsonNode pair = signedUp("google-reset-expired", signup());
    String access = pair.get("accessToken").asText();
    UUID owner = UUID.fromString(pair.get("userId").asText());
    String expired = resetToken(access);
    clock.advance(AccountDeletionService.CHALLENGE_TTL.plusSeconds(1));
    String used = resetToken(access);
    assertEquals(200, resetData(access, used).getResponse().getStatus());
    run(owner);

    MvcResult expiredResult = resetData(access, expired);
    MvcResult usedResult = resetData(access, used);

    assertEquals(422, expiredResult.getResponse().getStatus());
    assertEquals("DATA_RESET_CONFIRMATION_INVALID", errorCode(expiredResult));
    assertEquals(422, usedResult.getResponse().getStatus());
    assertEquals(1, count("runs", owner));
  }

  private MvcResult profile(String accessToken) {
    return call(get(API + "/me/profile"), null, accessToken, true);
  }

  private String resetToken(String accessToken) {
    MvcResult result = call(post(API + "/me/data-reset-challenges"), null, accessToken, true);
    assertEquals(201, result.getResponse().getStatus());
    return json(result).get("confirmationToken").asText();
  }

  private String deletionToken(String accessToken) {
    return json(call(post(API + "/me/deletion-challenges"), null, accessToken, true))
        .get("confirmationToken")
        .asText();
  }

  private MvcResult resetData(String accessToken, String token) {
    return call(
        post(API + "/me/data-reset").header("X-Reset-Confirmation", token),
        null,
        accessToken,
        true);
  }

  private String contentOf(MvcResult result) {
    try {
      return result.getResponse().getContentAsString();
    } catch (java.io.UnsupportedEncodingException e) {
      throw new IllegalStateException(e);
    }
  }

  private Map<String, Object> userRow(UUID userId) {
    return jdbc.queryForMap("SELECT * FROM users WHERE id = ?", userId);
  }

  /** 계정 열을 가진 모든 기본 표(schema.table). users는 계정 자체라 뺀다. */
  private List<String> accountTables() {
    return jdbc.queryForList(
        """
        SELECT DISTINCT c.table_schema || '.' || c.table_name
        FROM information_schema.columns c
        JOIN information_schema.tables t
          ON t.table_schema = c.table_schema AND t.table_name = c.table_name
        WHERE t.table_type = 'BASE TABLE'
          AND c.table_schema IN ('public', 'training', 'training_link')
          AND c.column_name::text = ANY (?::text[])
          AND NOT (c.table_schema = 'public' AND c.table_name = 'users')
        ORDER BY 1
        """,
        String.class,
        (Object) ACCOUNT_COLUMNS.toArray(String[]::new));
  }

  /** [table]에서 계정 열 중 하나라도 [userId]인 행 수. */
  private int rows(String table, UUID userId) {
    List<String> columns =
        jdbc.queryForList(
            """
            SELECT column_name FROM information_schema.columns
            WHERE table_schema || '.' || table_name = ? AND column_name::text = ANY (?::text[])
            """,
            String.class,
            table,
            (Object) ACCOUNT_COLUMNS.toArray(String[]::new));
    String where = String.join(" OR ", columns.stream().map(it -> it + " = ?").toList());
    return Objects.requireNonNull(
        jdbc.queryForObject(
            "SELECT count(*) FROM " + table + " WHERE " + where,
            Integer.class,
            columns.stream().map(it -> (Object) userId).toArray()));
  }

  private OffsetDateTime at() {
    return AT.atOffset(ZoneOffset.UTC);
  }

  private UUID run(UUID userId) {
    UUID runId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id, local_date,
            belonging_week, start_snapshot, updated_at)
        VALUES (?, ?, '1.1.0', 'MAINTENANCE', 'PHONE', ?, 'Asia/Seoul', DATE '2026-11-02',
            DATE '2026-11-02', '{}'::jsonb, ?)
        """,
        runId,
        userId,
        at(),
        at());
    return runId;
  }

  /** [ladderId]를 가리키는 진행 중 여정(계약 1.6.0). stage_ladders에 FK는 없다. */
  private UUID journey(UUID userId, UUID ladderId) {
    UUID journeyId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO journeys (id, user_id, kind, axis, fixed_goal, final_goal, ladder_id, stage_count,
            start_basis, started_at, revision, updated_at)
        VALUES (?, ?, 'EXTEND', 'DURATION', '{"axis":"DURATION","durationMs":600000}'::jsonb,
            '{"axis":"DURATION","durationMs":1800000}'::jsonb, ?, 10, 'MEASUREMENT', ?, 0, ?)
        """,
        journeyId,
        userId,
        ladderId,
        at(),
        at());
    return journeyId;
  }

  /** [runId]의 고정 시간 거리 실측(계약 1.6.0). 계정 열 없이 runs를 cascade로 따른다. */
  private void fixedTimeDistance(UUID runId) {
    jdbc.update(
        """
        INSERT INTO run_fixed_time_distance_measurements (run_id, fixed_duration_ms, distance_meters,
            reached_at, calculated_at, rule_version)
        VALUES (?, 600000, 1500, ?, ?, 'v1')
        """,
        runId,
        at(),
        at());
  }

  /** 계정 열이 있는 모든 표에 [owner] 행을 넣는다. 친구 표는 [friend]와의 관계로 넣는다. */
  private void seed(UUID owner, UUID friend, String friendCode) {
    OffsetDateTime at = at();
    UUID runId = run(owner);
    jdbc.update(
        "INSERT INTO onboarding_progress (user_id, last_saved_step, started_at, updated_at) VALUES (?, 'GOAL', ?, ?)",
        owner,
        at,
        at);
    jdbc.update(
        "INSERT INTO user_avatars (user_id, content_type, bytes, etag, updated_at) VALUES (?, 'image/jpeg', ?, '0123456789abcdef', ?)",
        owner,
        new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF},
        at);
    jdbc.update(
        "UPDATE user_profiles SET experience = 'NEW', axis = 'DURATION', weekly_frequency = 3, current_weight_kg = 60, birth_year = 1990, weekly_report_notification_receive = false, revision = 4 WHERE user_id = ?",
        owner);

    // 측정·스테이지
    UUID measurement = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms, distance_meters,
            end_reason, perceived_exertion, valid, measured_at, axis, revision, updated_at)
        VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 600000, 1500, 'USER', 3, true, ?, 'DURATION', 0, ?)
        """,
        measurement,
        owner,
        runId,
        at,
        at);
    UUID reservation = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO ladder_reservations (id, user_id, measurement_id, axis, recommended_first_goal, reason,
            recommended_pace, boundary, status, revision, updated_at)
        VALUES (?, ?, ?, 'DURATION', '{}'::jsonb, 'r', '{}'::jsonb, 'INITIAL_SELECTION', 'AWAITING_SELECTION', 0, ?)
        """,
        reservation,
        owner,
        measurement,
        at);
    UUID goalChange = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO goal_change_reservations (id, user_id, field, previous_value, new_value, changed_at,
            effective_on, zone_id, status, revision, updated_at)
        VALUES (?, ?, 'WEEKLY_FREQUENCY', '3'::jsonb, '4'::jsonb, ?, DATE '2026-11-09', 'Asia/Seoul', 'PENDING', 0, ?)
        """,
        goalChange,
        owner,
        at,
        at);
    UUID ladder = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO stage_ladders (id, user_id, axis, source, ladder_reservation_id, basis_measurement_id,
            first_stage_number, first_stage_goal, first_pace_range, max_stage_number, rule_version, created_at,
            applied_at, updated_at)
        VALUES (?, ?, 'DURATION', 'FIRST_ASSESSMENT', ?, ?, 1, '{"axis":"DURATION","durationMs":600000}'::jsonb,
            '{"fastSecPerKm":300,"slowSecPerKm":400}'::jsonb, 30, 'v1', ?, ?, ?)
        """,
        ladder,
        owner,
        reservation,
        measurement,
        at,
        at,
        at);
    journey(owner, ladder);
    fixedTimeDistance(runId);
    jdbc.update(
        """
        INSERT INTO stage_states (user_id, current_stage_number, reached_at, axis, maintenance_goal, target_pace,
            ladder_id, first_stage_number, first_stage_goal, assessment_id, weekly_completed_runs, belonging_week,
            revision, updated_at)
        VALUES (?, 1, ?, 'DURATION', '{}'::jsonb, '{}'::jsonb, ?, 1, '{}'::jsonb, ?, 0, DATE '2026-11-02', 0, ?)
        """,
        owner,
        at,
        ladder,
        measurement,
        at);
    jdbc.update(
        """
        INSERT INTO ladder_replacement_history (id, user_id, previous_ladder_id, new_ladder_id, reason,
            goal_change_reservation_id, selected_at, applied_at, applied_week, previous_last_stage_number,
            new_start_stage_number, new_axis, new_goal, revision, updated_at)
        VALUES (?, ?, ?, ?, 'GOAL_CHANGE', ?, ?, ?, DATE '2026-11-02', 1, 2, 'DURATION', '{}'::jsonb, 0, ?)
        """,
        UUID.randomUUID(),
        owner,
        ladder,
        UUID.randomUUID(),
        goalChange,
        at,
        at,
        at);
    jdbc.update(
        """
        INSERT INTO weekly_run_guides (user_id, week_start, zone_id, weekly_frequency, axis, slot_kinds,
            created_at, updated_at)
        VALUES (?, DATE '2026-11-02', 'Asia/Seoul', 2, 'DURATION', ARRAY['MAINTENANCE', 'CHALLENGE'], ?, ?)
        """,
        owner,
        at,
        at);

    // 010 AI 피드백과 그 요청에서 뽑은 품질 점검 표본
    UUID request = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_requests (id, run_id, user_id, status, prompt_version, input_items_version,
            validator_version, coach_rules_version, created_at, completed_at, provider_name)
        VALUES (?, ?, ?, 'NO_CONSENT', 'p1', 'i1', 'v1', 'c1', ?, ?, 'fake')
        """,
        request,
        runId,
        owner,
        at,
        at);
    jdbc.update(
        "INSERT INTO feedback_results (run_id, user_id, status, revision, updated_at, change_seq) VALUES (?, ?, 'NO_CONSENT', 0, ?, 1)",
        runId,
        owner,
        at);
    jdbc.update(
        "INSERT INTO feedback_reactions (run_id, user_id, revision, updated_at) VALUES (?, ?, 0, ?)",
        runId,
        owner,
        at);
    UUID sample = UUID.randomUUID();
    UUID item = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO feedback_review_samples (id, drawn_at, reviewer_subject_hash, period_from, period_to, size) VALUES (?, ?, 'h', ?, ?, 1)",
        sample,
        at,
        at,
        at);
    jdbc.update(
        "INSERT INTO feedback_review_items (id, sample_id, sentences, prompt_version, validator_version) VALUES (?, ?, '[]'::jsonb, 'p1', 'v1')",
        item,
        sample);
    jdbc.update(
        "INSERT INTO feedback_review_links (review_item_id, request_id) VALUES (?, ?)",
        item,
        request);

    // 018 주간 리포트와 그 요청, 그 요청에서 뽑은 품질 점검 표본
    UUID weeklyRequest = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO weekly_reports (user_id, week_start, zone_id, summary, picks, included_run_ids,
            ai_status, aggregated_at, first_generated_at, notify_state, revision, change_seq, updated_at)
        VALUES (?, DATE '2026-10-19', 'Asia/Seoul', '{}'::jsonb, '[]'::jsonb, ARRAY[?]::uuid[],
            'NO_CONSENT', ?, ?, 'WAITING', 0, 1, ?)
        """,
        owner,
        runId,
        at,
        at,
        at);
    jdbc.update(
        """
        INSERT INTO weekly_report_requests (id, user_id, week_start, generation, status, prompt_version,
            input_items_version, validator_version, coach_rules_version, created_at, completed_at,
            deadline_at, provider_name)
        VALUES (?, ?, DATE '2026-10-19', 0, 'NO_CONSENT', 'p1', 'i1', 'v1', 'c1', ?, ?, ?, 'fake')
        """,
        weeklyRequest,
        owner,
        at,
        at,
        at);
    UUID weeklyItem = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO feedback_review_items (id, sample_id, kind, sentences, prompt_version, validator_version) VALUES (?, ?, 'WEEKLY_REPORT', '[]'::jsonb, 'p1', 'v1')",
        weeklyItem,
        sample);
    jdbc.update(
        "INSERT INTO weekly_report_review_links (review_item_id, request_id) VALUES (?, ?)",
        weeklyItem,
        weeklyRequest);

    // 012 XP·연속 기록·알림
    jdbc.update(
        """
        INSERT INTO xp_awards (id, user_id, run_id, run_kind, lines, amount, belonging_week, rule_version,
            earned_at, updated_at)
        VALUES (?, ?, ?, 'MAINTENANCE', '[{"reason":"RUN","amount":10}]'::jsonb, 10, DATE '2026-11-02', 'v1', ?, ?)
        """,
        UUID.randomUUID(),
        owner,
        runId,
        at,
        at);
    jdbc.update(
        """
        INSERT INTO streak_weeks (user_id, week_start, weekly_frequency, completed_count, state, zone_id,
            closes_at, updated_at)
        VALUES (?, DATE '2026-11-02', 2, 1, 'OPEN', 'Asia/Seoul', ?, ?)
        """,
        owner,
        at,
        at);
    jdbc.update(
        "INSERT INTO streak_best (user_id, best_streak, updated_at) VALUES (?, 1, ?)", owner, at);
    jdbc.update(
        "INSERT INTO notification_settings (user_id, enabled, updated_at) VALUES (?, false, ?)",
        owner,
        at);
    jdbc.update(
        """
        INSERT INTO reminder_logs (user_id, device_id, local_date, fired_at, scheduled_for, outcome,
            lookback_included, exact, received_at)
        VALUES (?, ?, DATE '2026-11-02', ?, ?, 'SKIPPED_NOT_ACTIVE', false, true, ?)
        """,
        owner,
        UUID.randomUUID(),
        at,
        at,
        at);

    // 011 이정표·체중·학습 데이터
    UUID milestone = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO distance_milestone_streams (user_id, last_change_seq) VALUES (?, 1)", owner);
    jdbc.update(
        """
        INSERT INTO distance_milestones (id, user_id, target_key, catalog_version, run_id,
            cumulative_before_meters, cumulative_after_meters, reached_at, revision, updated_at, change_seq)
        VALUES (?, ?, 'k1', 'v1', ?, 0, 1000, ?, 1, ?, 1)
        """,
        milestone,
        owner,
        runId,
        at,
        at);
    jdbc.update(
        "INSERT INTO distance_milestone_changes (user_id, change_seq, milestone_id, snapshot) VALUES (?, 1, ?, '{}'::jsonb)",
        owner,
        milestone);
    jdbc.update(
        """
        INSERT INTO weight_records (id, user_id, measured_at, measured_at_exact, zone_id, local_date, weight_kg,
            source, entry_point, created_at, updated_at, change_seq)
        VALUES (?, ?, ?, '2026-11-02T01:00:00Z', 'Asia/Seoul', DATE '2026-11-02', 60.5, 'MANUAL', 'RECORDS', ?, ?, 1)
        """,
        UUID.randomUUID(),
        owner,
        at,
        at,
        at);
    UUID link = UUID.randomUUID();
    UUID pseudonym = UUID.randomUUID();
    UUID sourceRef = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO training_link.pseudonym_links (id, user_id, training_consent_id, pseudonym_key, created_at) VALUES (?, ?, ?, ?, ?)",
        link,
        owner,
        UUID.randomUUID(),
        pseudonym,
        at);
    jdbc.update(
        "INSERT INTO training_link.pseudonym_run_links (run_id, pseudonym_link_id, source_ref_key, run_started_at) VALUES (?, ?, ?, ?)",
        runId,
        link,
        sourceRef,
        at);
    jdbc.update(
        "INSERT INTO training_link.training_jobs (id, user_id, run_id, enqueued_at) VALUES (?, ?, ?, ?)",
        UUID.randomUUID(),
        owner,
        runId,
        at);
    jdbc.update(
        """
        INSERT INTO training.training_records (source_ref_key, pseudonym_key, consent_text_version,
            consent_agreed_at, sequence_index, day_of_week, start_hour_local, start_conditions, outcome, signals,
            environment, supplemented_at, created_at, updated_at, expires_at)
        VALUES (?, ?, '1.0.0', ?, 0, 1, 10, '{}'::jsonb, '{}'::jsonb, '{}'::jsonb, '{}'::jsonb, '{}'::jsonb, ?, ?, ?)
        """,
        sourceRef,
        pseudonym,
        at,
        at,
        at,
        at.plusDays(365));

    // 014 친구: 관계·요청·차단은 상대 계정과 양방향으로, 코드·알림 판정·push 기기는 이 계정 것만
    jdbc.update(
        "INSERT INTO friend_codes (code, user_id, issued_at) VALUES (?, ?, ?)",
        friendCode,
        owner,
        at);
    jdbc.update(
        "INSERT INTO friend_codes (code, user_id, issued_at) VALUES ('BCDEFGHJ', ?, ?)",
        friend,
        at);
    jdbc.update(
        """
        INSERT INTO friend_requests (id, requester_id, addressee_id, status, created_at, expires_at)
        VALUES (?, ?, ?, 'PENDING', ?, ?)
        """,
        UUID.randomUUID(),
        owner,
        friend,
        at,
        at.plusDays(7));
    jdbc.update(
        """
        INSERT INTO friend_requests (id, requester_id, addressee_id, status, created_at, expires_at, responded_at)
        VALUES (?, ?, ?, 'CANCELLED', ?, ?, ?)
        """,
        UUID.randomUUID(),
        friend,
        owner,
        at,
        at.plusDays(7),
        at);
    jdbc.update(
        "INSERT INTO friendships (user_a, user_b, created_at) VALUES (LEAST(?::uuid, ?::uuid), GREATEST(?::uuid, ?::uuid), ?)",
        owner,
        friend,
        owner,
        friend,
        at);
    jdbc.update(
        "INSERT INTO friend_blocks (blocker_id, blocked_id, created_at) VALUES (?, ?, ?)",
        friend,
        owner,
        at);
    jdbc.update(
        "INSERT INTO friend_run_daily (user_id, local_date, run_id, sent_at, recipient_count, today) VALUES (?, DATE '2026-11-02', ?, ?, 1, true)",
        owner,
        runId,
        at);
    jdbc.update(
        """
        INSERT INTO friend_run_checks (run_id, user_id, local_date, outcome, checked_at, ended_at, moving_ms)
        VALUES (?, ?, DATE '2026-11-02', 'SENT', ?, ?, 1000)
        """,
        runId,
        owner,
        at,
        at);
    jdbc.update(
        """
        INSERT INTO push_devices (user_id, device_id, platform, fcm_token, app_version, registered_at, last_seen_at)
        VALUES (?, ?, 'ANDROID', 'token-owner', '1.0', ?, ?)
        """,
        owner,
        UUID.randomUUID(),
        at,
        at);

    // 001 동기화 기록과 016 감사 기록
    jdbc.update(
        "INSERT INTO change_log (user_id, change_seq, entity_type, entity_id, revision, created_at) VALUES (?, 1, 'RUN', ?, 0, ?)",
        owner,
        runId,
        at);
    jdbc.update(
        """
        INSERT INTO sync_mutations (user_id, mutation_id, scope, payload_hash, response_status, response_body, created_at)
        VALUES (?, ?, 'runs', repeat('a', 64), 200, '{}'::jsonb, ?)
        """,
        owner,
        UUID.randomUUID(),
        at);
    jdbc.update(
        """
        INSERT INTO admin_audit_log (id, occurred_at, operator_subject_hash, kind, target_user_id, outcome)
        VALUES (?, ?, 'operator', 'VIEW_USER', ?, 'SUCCEEDED')
        """,
        UUID.randomUUID(),
        at,
        owner);
  }
}
