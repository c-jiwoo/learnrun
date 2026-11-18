package com.learnrun.feedback.weekly.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome.FailureKind;
import com.learnrun.feedback.weekly.schedule.WeeklyReportScheduler;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunStart;
import com.learnrun.run.RunSyncService;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.sql.Array;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.lang.Nullable;

/**
 * T036: 주간 리포트 생성 흐름(FR-010~FR-016·FR-033, embedded PostgreSQL, fake provider, 시각 고정 tick). 대상 주는
 * 2026-10-19(월) 주이고, 서울 사용자는 2026-10-26 03:00(서울)부터, 뉴욕 사용자는 그 zone 월요일 03:00부터 만든다.
 */
class WeeklyReportFlowIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final LocalDate WEEK = LocalDate.parse("2026-10-19");
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
  private static final Instant SEOUL_MONDAY_0255 = at("2026-10-26T02:55", SEOUL);
  private static final Instant SEOUL_MONDAY_0305 = at("2026-10-26T03:05", SEOUL);
  private static final List<String> TRENDS = List.of("페이스가 고르게 유지됐어요.", "몸 상태도 괜찮았어요.");
  private static final List<String> PLAN = List.of("이번 주도 지금처럼 달려요.", "가볍게 시작해요.");

  @Autowired RunSyncService runSync;
  @Autowired WeeklyReportScheduler scheduler;
  @Autowired WeeklyReportWorker worker;
  @Autowired FeedbackProvider provider;
  @Autowired CoachRules coachRules;

  private FeedbackRunFixture fixture;
  private FakeFeedbackProvider fake;

  @BeforeEach
  void setUp() {
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
  }

  @Test
  void 서울_사용자는_월요일_03시_전에는_만들지_않고_03시_뒤_tick에_리포트와_요청을_하나씩_만든다() {
    TestAccount account = createAccount();
    List<UUID> runs = threeRuns(account, SEOUL);
    guide(account, WEEK, 3, runs);

    assertEquals(0, scheduler.runTick(SEOUL_MONDAY_0255));
    assertEquals(0, count("weekly_reports", account));

    assertEquals(1, scheduler.runTick(SEOUL_MONDAY_0305));
    assertEquals(0, scheduler.runTick(SEOUL_MONDAY_0305.plusSeconds(600)));
    assertEquals(1, count("weekly_reports", account));
    assertEquals(1, count("weekly_report_requests", account));

    Map<String, Object> report = report(account);
    assertEquals("Asia/Seoul", report.get("zone_id"));
    assertEquals("PENDING", report.get("ai_status"));
    assertEquals("WAITING", report.get("notify_state"));
    assertNull(report.get("ai_sections"));
    JsonNode summary = json(report.get("summary"));
    assertEquals(3, summary.get("runCount").asInt());
    assertEquals(15_000.0, summary.get("distanceMeters").asDouble());
    assertEquals("ACHIEVED", summary.get("goal").get("status").asText());
    assertEquals(3, summary.get("goal").get("target").asInt());
    assertTrue(summary.get("previous").isNull());
    JsonNode picks = json(report.get("picks"));
    assertEquals(2, picks.size());
    assertEquals("BEST", picks.get(0).get("role").asText());
    assertEquals(runs.get(2).toString(), picks.get(0).get("runId").asText());
    assertEquals("WORST", picks.get(1).get("role").asText());
    assertEquals(List.copyOf(runs), includedRunIds(account));
    assertEquals(SEOUL_MONDAY_0305, ((Timestamp) report.get("first_generated_at")).toInstant());
    assertEquals(
        at("2026-10-26T09:00", SEOUL),
        ((Timestamp) request(account).get("deadline_at")).toInstant());
  }

  @Test
  void 뉴욕_사용자는_그_zone_월요일_03시_전까지_만들지_않는다() {
    TestAccount account = createAccount();
    threeRuns(account, NEW_YORK);

    assertEquals(0, scheduler.runTick(SEOUL_MONDAY_0305));
    assertEquals(0, scheduler.runTick(at("2026-10-26T02:55", NEW_YORK)));
    assertEquals(0, count("weekly_reports", account));

    assertEquals(1, scheduler.runTick(at("2026-10-26T03:05", NEW_YORK)));
    assertEquals("America/New_York", report(account).get("zone_id"));
  }

  @Test
  void 대상_run이_없으면_행을_만들지_않는다() {
    TestAccount account = createAccount();
    fixture.consent(account);
    // 결과(report)가 저장되지 않은 run은 대상이 아니다.
    insertRun(
        account.userId(), "MAINTENANCE", at("2026-10-21T07:00", SEOUL), "PENDING", null, null);

    assertEquals(0, scheduler.runTick(SEOUL_MONDAY_0305));
    assertEquals(0, count("weekly_reports", account));
  }

  @Test
  void 현재_동의가_없으면_수치_요약도_만들지_않는다() {
    TestAccount account = createAccount();
    threeRuns(account, SEOUL);
    jdbc.update(
        "UPDATE consent_records SET withdrawn_at = ?, withdrawal_observed_at = ? WHERE user_id = ?",
        at("2026-10-25T12:00", SEOUL).atOffset(ZoneOffset.UTC),
        at("2026-10-25T12:00", SEOUL).atOffset(ZoneOffset.UTC),
        account.userId());

    assertEquals(0, scheduler.runTick(SEOUL_MONDAY_0305));
    assertEquals(0, count("weekly_reports", account));
  }

  @Test
  void 대상_run_하나라도_동의가_없으면_수치와_카드만_만들고_외부로_보내지_않는다() {
    TestAccount account = createAccount();
    UUID consent = fixture.consent(account);
    syncRun(account, consent, at("2026-10-21T07:00", SEOUL), SEOUL);
    syncRun(account, null, at("2026-10-22T07:00", SEOUL), SEOUL);

    scheduler.runTick(SEOUL_MONDAY_0305);

    assertEquals("NO_CONSENT", report(account).get("ai_status"));
    Map<String, Object> request = request(account);
    assertEquals("NO_CONSENT", request.get("status"));
    assertNotNull(request.get("completed_at"));
    assertFalse(worker.runOnce());
    assertEquals(0, fake.received().size());
    assertEquals(2, json(report(account).get("summary")).get("runCount").asInt());
  }

  @Test
  void fake_WEEKLY가_정상이면_GENERATED와_AI_글을_저장하고_판정_기준_버전과_지연을_남긴다() {
    TestAccount account = createAccount();
    threeRuns(account, SEOUL);
    scheduler.runTick(SEOUL_MONDAY_0305);
    fake.enqueue(
        FakeScript.weekly(
            List.of("지난주에도 꾸준히 달렸어요."),
            List.of("가장 길게 달린 러닝이었어요."),
            List.of("페이스가 조금 흔들렸어요."),
            TRENDS,
            PLAN));

    assertTrue(worker.runOnce());

    Map<String, Object> report = report(account);
    assertEquals("GENERATED", report.get("ai_status"), String.valueOf(request(account)));
    JsonNode sections = json(report.get("ai_sections"));
    assertEquals("지난주에도 꾸준히 달렸어요.", sections.get("summary").get(0).asText());
    assertEquals("가장 길게 달린 러닝이었어요.", sections.get("picks").get("best").get(0).asText());
    assertEquals("페이스가 조금 흔들렸어요.", sections.get("picks").get("worst").get(0).asText());
    assertEquals(2, sections.get("trends").size());
    assertEquals(1L, report.get("revision"));
    Map<String, Object> request = request(account);
    assertEquals("GENERATED", request.get("status"));
    assertEquals("weekly-v1", request.get("prompt_version"));
    assertEquals("weekly-input-items-v1", request.get("input_items_version"));
    assertEquals("weekly-validator-v1", request.get("validator_version"));
    assertEquals(coachRules.getVersion(), request.get("coach_rules_version"));
    assertEquals(1, request.get("attempts"));
    assertNotNull(request.get("latency_ms"));
    assertNotNull(request.get("input_summary"));
    assertNotNull(request.get("raw_response"));
    assertNotNull(request.get("consent_id"));
    assertEquals("fake", request.get("provider_name"));
    assertEquals(1, fake.received().size());
    assertFalse(worker.runOnce());
  }

  @Test
  void 검사에서_탈락하면_REJECTED이고_수치와_카드는_그대로다() {
    TestAccount account = createAccount();
    threeRuns(account, SEOUL);
    scheduler.runTick(SEOUL_MONDAY_0305);
    String picksBefore = report(account).get("picks").toString();
    fake.enqueue(
        FakeScript.weekly(
            List.of("지난주 13km를 달렸어요."),
            List.of("가장 길게 달린 러닝이었어요."),
            List.of("페이스가 조금 흔들렸어요."),
            TRENDS,
            PLAN));

    worker.runOnce();

    Map<String, Object> report = report(account);
    assertEquals("REJECTED", report.get("ai_status"));
    assertNull(report.get("ai_sections"));
    assertEquals(picksBefore, report.get("picks").toString());
    assertEquals(3, json(report.get("summary")).get("runCount").asInt());
    Map<String, Object> request = request(account);
    assertEquals("REJECTED", request.get("status"));
    assertEquals("NUMBER_MISMATCH", request.get("failure_reason"));
    assertNotNull(request.get("latency_ms"));
  }

  @Test
  void 외부_호출이_실패하면_FAILED이고_AI_글이_없다() {
    TestAccount account = createAccount();
    threeRuns(account, SEOUL);
    scheduler.runTick(SEOUL_MONDAY_0305);
    fake.enqueue(FakeScript.error(FailureKind.HTTP_4XX));

    worker.runOnce();

    assertEquals("FAILED", report(account).get("ai_status"));
    assertEquals("HTTP_4XX", request(account).get("failure_reason"));
  }

  // ---- 표본

  // 수(10-21)·목(10-22)·토(10-24) 07:00에 달린 기록 유지 통과 run 셋. 마지막 run이 가장 좋았던 run이다.
  private List<UUID> threeRuns(TestAccount account, ZoneId zone) {
    UUID consent = fixture.consent(account);
    return List.of(
        syncRun(account, consent, at("2026-10-21T07:00", zone), zone),
        syncRun(account, consent, at("2026-10-22T07:00", zone), zone),
        syncRun(account, consent, at("2026-10-24T07:00", zone), zone));
  }

  private UUID syncRun(
      TestAccount account, @Nullable UUID consent, Instant startedAt, ZoneId zone) {
    UUID runId = UUID.randomUUID();
    LocalDate local = startedAt.atZone(zone).toLocalDate();
    RunStart start =
        RunSamples.start(startedAt, consent, null)
            .withZoneId(zone.getId())
            .withLocalDate(local)
            .withBelongingWeek(local.with(DayOfWeek.MONDAY));
    fixture.sync(
        account,
        fixture.item(runId, "start", start, 0),
        fixture.item(runId, "tracking", RunSamples.tracking(startedAt.plusSeconds(1800), true), 0),
        fixture.item(runId, "report", RunSamples.report(), 0));
    jdbc.update("UPDATE runs SET judgement_status = 'PASSED' WHERE id = ?", runId);
    return runId;
  }

  private void guide(TestAccount account, LocalDate week, int frequency, List<UUID> recognized) {
    jdbc.update(
        """
        INSERT INTO weekly_run_guides (user_id, week_start, zone_id, weekly_frequency, axis, slot_kinds,
            recognized_run_ids, created_at, updated_at)
        VALUES (?, ?, 'Asia/Seoul', ?, 'RECORD', ?, ?, now(), now())""",
        account.userId(),
        week,
        frequency,
        jdbc.execute(
            (ConnectionCallback<Array>)
                connection ->
                    connection.createArrayOf(
                        "text", new String[] {"MAINTENANCE", "MAINTENANCE", "CHALLENGE"})),
        jdbc.execute(
            (ConnectionCallback<Array>)
                connection -> connection.createArrayOf("uuid", recognized.toArray(UUID[]::new))));
  }

  private int count(String table, TestAccount account) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM " + table + " WHERE user_id = ?", Integer.class, account.userId());
  }

  private Map<String, Object> report(TestAccount account) {
    return jdbc.queryForMap(
        "SELECT * FROM weekly_reports WHERE user_id = ? AND week_start = ?",
        account.userId(),
        WEEK);
  }

  private Map<String, Object> request(TestAccount account) {
    return jdbc.queryForMap(
        "SELECT * FROM weekly_report_requests WHERE user_id = ? AND week_start = ?",
        account.userId(),
        WEEK);
  }

  private List<UUID> includedRunIds(TestAccount account) {
    return jdbc.queryForObject(
        "SELECT included_run_ids FROM weekly_reports WHERE user_id = ?",
        (rs, rowNum) -> List.of((UUID[]) rs.getArray(1).getArray()),
        account.userId());
  }

  private JsonNode json(Object value) {
    try {
      return objectMapper.readTree(value.toString());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static Instant at(String localDateTime, ZoneId zone) {
    return LocalDateTime.parse(localDateTime).atZone(zone).toInstant();
  }
}
