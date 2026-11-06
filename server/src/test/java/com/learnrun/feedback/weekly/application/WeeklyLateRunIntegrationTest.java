package com.learnrun.feedback.weekly.application;

import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.PLAN;
import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.TRENDS;
import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.seoul;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.weekly.schedule.WeeklyReportScheduler;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.AuthTestConfig;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.MutableClock;
import com.learnrun.support.TestAccount;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * T059: 늦은 run(FR-013, research R4·R5, quickstart W11·W12). 대상 주는 2026-10-19(월) 주이고 주가 끝난 뒤 7일 창은
 * 서울 2026-10-26 03:00 ~ 11-02 03:00이다. 이미 있는 리포트는 매일 03:00 뒤 한 번만 확인해 7일 안에 한 번만 다시 만들고, 리포트가 없던 주는
 * 다음 tick에 처음 만든다.
 */
@Import(AuthTestConfig.class)
class WeeklyLateRunIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final Instant MONDAY_0305 = seoul("2026-10-26T03:05");

  @Autowired RunSyncService runSync;
  @Autowired WeeklyReportScheduler scheduler;
  @Autowired WeeklyReportWorker worker;
  @Autowired FeedbackProvider provider;
  @Autowired MutableClock clock;

  private WeeklyReportFixture fixture;
  private FakeFeedbackProvider fake;
  private TestAccount account;

  @BeforeEach
  void setUp() {
    fixture = new WeeklyReportFixture(new FeedbackRunFixture(runSync, objectMapper, jdbc), jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
    account = createAccount();
  }

  @Test
  void 수요일에_들어온_run은_목요일_03시_확인에서_한_번_다시_만들고_알림_상태는_그대로다() {
    List<UUID> runs = fixture.threeRuns(account);
    tick(MONDAY_0305);
    generate();
    jdbc.update(
        "UPDATE weekly_reports SET notify_state = 'SENT', notified_at = ? WHERE user_id = ?",
        seoul("2026-10-26T09:00").atOffset(ZoneOffset.UTC),
        account.userId());
    tick(seoul("2026-10-27T03:05"));
    tick(seoul("2026-10-28T03:05"));
    UUID late = lateRun(seoul("2026-10-28T12:00"));
    // 수요일 확인은 이미 했다.
    assertEquals(0, tick(seoul("2026-10-28T12:10")));
    assertEquals(0, regeneratedCount());

    Instant thursday = seoul("2026-10-29T03:05");
    assertEquals(1, tick(thursday));

    Map<String, Object> report = fixture.report(account);
    assertEquals(1, report.get("regenerated_count"));
    assertEquals(
        LocalDate.parse("2026-10-29"), ((Date) report.get("last_checked_on")).toLocalDate());
    assertEquals(thursday, instant(report.get("aggregated_at")));
    assertEquals(MONDAY_0305, instant(report.get("first_generated_at")));
    assertEquals("SENT", report.get("notify_state"));
    assertEquals("PENDING", report.get("ai_status"));
    assertNull(report.get("ai_sections"));
    JsonNode summary = json(report.get("summary"));
    assertEquals(4, summary.get("runCount").asInt());
    assertEquals(20_000.0, summary.get("distanceMeters").asDouble());
    List<UUID> included = fixture.includedRunIds(account);
    assertEquals(4, included.size());
    assertTrue(included.containsAll(runs));
    assertTrue(included.contains(late));

    assertEquals("GENERATED", fixture.request(account, 0).get("status"));
    Map<String, Object> regenerated = fixture.request(account, 1);
    assertEquals("PENDING", regenerated.get("status"));
    assertEquals(0, regenerated.get("attempts"));
    assertEquals(seoul("2026-10-29T09:00"), instant(regenerated.get("deadline_at")));
    assertEquals(2, fixture.count("weekly_report_requests", account));

    // 다시 만든 회차도 worker가 처리한다.
    clock.setNow(thursday);
    fake.enqueue(weekly());
    assertTrue(worker.runOnce());
    assertEquals("GENERATED", fixture.request(account, 1).get("status"));
    assertEquals("GENERATED", fixture.report(account).get("ai_status"));
    assertEquals("SENT", fixture.report(account).get("notify_state"));
  }

  @Test
  void 다시_만든_뒤_들어온_run은_다시_만들지_않는다() {
    fixture.threeRuns(account);
    tick(MONDAY_0305);
    lateRun(seoul("2026-10-26T12:00"));
    assertEquals(1, tick(seoul("2026-10-27T03:05")));

    lateRun(seoul("2026-10-27T12:00"));
    assertEquals(0, tick(seoul("2026-10-28T03:05")));
    assertEquals(0, tick(seoul("2026-10-29T03:05")));

    assertEquals(1, regeneratedCount());
    assertEquals(4, runCount());
    assertEquals(2, fixture.count("weekly_report_requests", account));
  }

  @Test
  void 주가_끝나고_8일_뒤_들어온_run은_다시_만들지_않는다() {
    fixture.threeRuns(account);
    tick(MONDAY_0305);
    tick(seoul("2026-11-01T03:05"));

    lateRun(seoul("2026-11-02T10:00"));
    assertEquals(0, tick(seoul("2026-11-02T10:10")));
    assertEquals(0, tick(seoul("2026-11-03T03:05")));

    assertEquals(0, regeneratedCount());
    assertEquals(3, runCount());
    assertEquals(1, fixture.count("weekly_report_requests", account));
  }

  @Test
  void 리포트가_없던_주에_화요일_run이_들어오면_03시를_기다리지_않고_다음_tick에_처음_만든다() {
    UUID consent = fixture.consent(account);
    assertEquals(0, tick(MONDAY_0305));

    clock.setNow(seoul("2026-10-27T14:00"));
    fixture.run(account, consent, seoul("2026-10-22T07:00"));
    Instant next = seoul("2026-10-27T14:10");
    assertEquals(1, tick(next));

    Map<String, Object> report = fixture.report(account);
    assertEquals(next, instant(report.get("first_generated_at")));
    assertEquals(0, report.get("regenerated_count"));
    assertEquals(
        LocalDate.parse("2026-10-27"), ((Date) report.get("last_checked_on")).toLocalDate());
    Map<String, Object> request = fixture.request(account, 0);
    assertEquals("PENDING", request.get("status"));
    assertEquals(seoul("2026-10-27T14:40"), instant(request.get("deadline_at")));
  }

  @Test
  void 동의를_철회했으면_다시_만들지_않는다() {
    fixture.threeRuns(account);
    tick(MONDAY_0305);
    lateRun(seoul("2026-10-26T12:00"));
    Instant withdrawn = seoul("2026-10-26T13:00");
    jdbc.update(
        "UPDATE consent_records SET withdrawn_at = ?, withdrawal_observed_at = ? WHERE user_id = ?",
        withdrawn.atOffset(ZoneOffset.UTC),
        withdrawn.atOffset(ZoneOffset.UTC),
        account.userId());

    assertEquals(0, tick(seoul("2026-10-27T03:05")));

    assertEquals(0, regeneratedCount());
    assertEquals(3, runCount());
    assertEquals(
        LocalDate.parse("2026-10-27"),
        ((Date) fixture.report(account).get("last_checked_on")).toLocalDate());
  }

  @Test
  void 감춘_리포트는_다시_만들지_않는다() {
    fixture.threeRuns(account);
    tick(MONDAY_0305);
    jdbc.update(
        "UPDATE weekly_reports SET ai_status = 'HIDDEN', hidden_at = ? WHERE user_id = ?",
        seoul("2026-10-26T10:00").atOffset(ZoneOffset.UTC),
        account.userId());
    lateRun(seoul("2026-10-26T12:00"));

    assertEquals(0, tick(seoul("2026-10-27T03:05")));

    assertEquals(0, regeneratedCount());
    assertEquals(3, runCount());
    assertEquals("HIDDEN", fixture.report(account).get("ai_status"));
  }

  @Test
  void 같은_날_두_번째_tick은_확인하지_않고_다음_날_03시에_다시_만든다() {
    fixture.threeRuns(account);
    tick(MONDAY_0305);
    assertEquals(0, tick(seoul("2026-10-27T03:05")));

    lateRun(seoul("2026-10-27T12:00"));
    assertEquals(0, tick(seoul("2026-10-27T12:10")));
    assertEquals(0, tick(seoul("2026-10-28T02:55")));
    assertEquals(0, regeneratedCount());

    assertEquals(1, tick(seoul("2026-10-28T03:05")));
    assertEquals(1, regeneratedCount());
  }

  @Test
  void 처음_만든_날에는_늦은_run을_확인하지_않는다() {
    fixture.threeRuns(account);
    tick(MONDAY_0305);
    lateRun(seoul("2026-10-26T12:00"));

    assertEquals(0, tick(seoul("2026-10-26T12:10")));
    assertEquals(0, regeneratedCount());
    assertNotNull(fixture.report(account).get("last_checked_on"));
  }

  // ---- 도우미

  private int tick(Instant at) {
    clock.setNow(at);
    return scheduler.runTick(at);
  }

  // 처음 회차를 정상으로 끝낸다.
  private void generate() {
    fake.enqueue(weekly());
    assertTrue(worker.runOnce());
    assertEquals("GENERATED", fixture.report(account).get("ai_status"));
  }

  // 지난주 일요일(10-25) 07:00에 달렸고 {@code arrivedAt}에 서버에 들어온 run.
  private UUID lateRun(Instant arrivedAt) {
    clock.setNow(arrivedAt);
    UUID consent =
        jdbc.queryForObject(
            "SELECT id FROM consent_records WHERE user_id = ? ORDER BY agreed_at LIMIT 1",
            UUID.class,
            account.userId());
    return fixture.run(account, consent, seoul("2026-10-25T07:00"));
  }

  private int regeneratedCount() {
    return (Integer) fixture.report(account).get("regenerated_count");
  }

  private int runCount() {
    return json(fixture.report(account).get("summary")).get("runCount").asInt();
  }

  private JsonNode json(Object value) {
    try {
      return objectMapper.readTree(value.toString());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static FakeScript weekly() {
    return FakeScript.weekly(
        List.of("지난주에도 꾸준히 달렸어요."),
        List.of("가장 길게 달린 러닝이었어요."),
        List.of("페이스가 조금 흔들렸어요."),
        TRENDS,
        PLAN);
  }

  private static Instant instant(Object value) {
    return ((Timestamp) value).toInstant();
  }
}
