package com.learnrun.feedback.weekly.application;

import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.PLAN;
import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.TRENDS;
import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.seoul;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.consent.ConsentKind;
import com.learnrun.consent.ConsentService;
import com.learnrun.consent.ConsentWithdraw;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.feedback.application.InputItemsPendingConsentGuard;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderRequest;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.feedback.weekly.WeeklyReportProperties;
import com.learnrun.feedback.weekly.input.WeeklyInputItemsFile;
import com.learnrun.feedback.weekly.input.WeeklyPlanReader;
import com.learnrun.feedback.weekly.input.WeeklyReportInputAssembler;
import com.learnrun.feedback.weekly.schedule.WeeklyReportScheduler;
import com.learnrun.feedback.weekly.schedule.WeeklyTargetQuery;
import com.learnrun.feedback.weekly.validation.WeeklyOutputValidator;
import com.learnrun.run.RunSyncService;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.shared.sync.ChangeLogService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * T077: 주간 리포트 동의 시나리오(spec US5, FR-014, quickstart C1~C3·C6). 현재 동의가 현재 문구 버전이 아니면 리포트 행을 만들지 않고,
 * 대상 run 중 하나라도 동의가 없던 주는 수치·카드만 만들고 외부로 보내지 않는다. 요청을 만든 뒤 철회하면 호출 직전과 저장 직전에 막는다. 탈퇴 대기 계정은 만들지
 * 않는다. 대상 주는 2026-10-19(월) 주, 동의는 화요일(10-20) 09:00(서울)에 했다.
 */
class WeeklyConsentIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final Instant MONDAY_0305 = seoul("2026-10-26T03:05");

  @Autowired RunSyncService runSync;
  @Autowired WeeklyReportScheduler scheduler;
  @Autowired WeeklyReportWorker worker;
  @Autowired FeedbackProvider provider;
  @Autowired ConsentService consents;
  @Autowired ApplicationContext context;

  private WeeklyReportFixture fixture;
  private FakeFeedbackProvider fake;

  @BeforeEach
  void setUp() {
    fixture = new WeeklyReportFixture(new FeedbackRunFixture(runSync, objectMapper, jdbc), jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
  }

  @Test
  void 수요일에_철회하고_월요일까지_그대로면_리포트_행이_없고_외부_호출도_없다() {
    TestAccount account = createAccount();
    UUID consent = fixture.consent(account);
    fixture.run(account, consent, seoul("2026-10-21T07:00"));
    withdraw(account, consent, seoul("2026-10-21T12:00"));
    fixture.run(account, null, seoul("2026-10-23T07:00"));

    assertEquals(0, scheduler.runTick(MONDAY_0305));

    assertEquals(0, fixture.count("weekly_reports", account));
    assertEquals(0, fixture.count("weekly_report_requests", account));
    assertFalse(worker.runOnce());
    assertEquals(0, fake.received().size());
  }

  @Test
  void 화요일에_철회하고_목요일에_재동의하면_수요일_run_때문에_수치와_카드만_만들고_NO_CONSENT다() {
    TestAccount account = createAccount();
    UUID first = fixture.consent(account);
    withdraw(account, first, seoul("2026-10-20T12:00"));
    fixture.run(account, null, seoul("2026-10-21T07:00"));
    UUID renewed = consent(account, "1.1.0", seoul("2026-10-22T06:00"));
    fixture.run(account, renewed, seoul("2026-10-24T07:00"));

    assertEquals(1, scheduler.runTick(MONDAY_0305));

    Map<String, Object> report = fixture.report(account);
    assertEquals("NO_CONSENT", report.get("ai_status"));
    assertNull(report.get("ai_sections"));
    assertEquals(2, json(report.get("summary")).get("runCount").asInt());
    assertEquals(2, json(report.get("picks")).size());
    Map<String, Object> request = fixture.request(account, 0);
    assertEquals("NO_CONSENT", request.get("status"));
    assertEquals(renewed, request.get("consent_id"));
    assertNull(request.get("input_summary"));
    assertFalse(worker.runOnce());
    assertEquals(0, fake.received().size());
  }

  @Test
  void 문구_버전이_바뀐_뒤_재동의하기_전이면_리포트_행이_없다() {
    TestAccount account = createAccount();
    UUID old = consent(account, "1.0.0", FeedbackRunFixture.AGREED_AT);
    fixture.run(account, old, seoul("2026-10-21T07:00"));
    fixture.run(account, old, seoul("2026-10-22T07:00"));

    assertEquals(0, scheduler.runTick(MONDAY_0305));

    assertEquals(0, fixture.count("weekly_reports", account));
    assertFalse(worker.runOnce());
    assertEquals(0, fake.received().size());
  }

  @Test
  void 리포트를_만든_뒤_호출_직전에_철회하면_외부로_보내지_않고_NO_CONSENT다() {
    TestAccount account = createAccount();
    fixture.threeRuns(account);
    scheduler.runTick(MONDAY_0305);
    assertEquals("PENDING", fixture.report(account).get("ai_status"));

    withdraw(account, currentConsent(account), seoul("2026-10-26T03:06"));
    assertTrue(worker.runOnce());

    Map<String, Object> request = fixture.request(account, 0);
    assertEquals("NO_CONSENT", request.get("status"));
    assertEquals(WeeklyConsentGate.NOT_GRANTED, request.get("failure_reason"));
    assertEquals(0, request.get("attempts"));
    Map<String, Object> report = fixture.report(account);
    assertEquals("NO_CONSENT", report.get("ai_status"));
    assertEquals(3, json(report.get("summary")).get("runCount").asInt());
    assertEquals(0, fake.received().size());
  }

  @Test
  void 호출하는_사이_철회하면_응답이_와도_원문_검사_결과_AI_글을_저장하지_않는다() {
    TestAccount account = createAccount();
    fixture.threeRuns(account);
    scheduler.runTick(MONDAY_0305);
    UUID consent = currentConsent(account);
    fake.enqueue(
        FakeScript.weekly(
            List.of("지난주에도 꾸준히 달렸어요."),
            List.of("가장 길게 달린 러닝이었어요."),
            List.of("페이스가 조금 흔들렸어요."),
            TRENDS,
            PLAN));
    FeedbackProvider withdrawing =
        new FeedbackProvider() {
          @Override
          public String name() {
            return fake.name();
          }

          @Override
          public ProviderOutcome generate(ProviderRequest request) {
            withdraw(account, consent, seoul("2026-10-26T03:06"));
            return fake.generate(request);
          }
        };

    assertTrue(workerWith(withdrawing).runOnce());

    Map<String, Object> request = fixture.request(account, 0);
    assertEquals("NO_CONSENT", request.get("status"));
    assertEquals(1, request.get("attempts"));
    assertNull(request.get("raw_response"));
    assertNull(request.get("validation"));
    Map<String, Object> report = fixture.report(account);
    assertEquals("NO_CONSENT", report.get("ai_status"));
    assertNull(report.get("ai_sections"));
    assertEquals(1, fake.received().size());
  }

  @Test
  void 탈퇴_대기_계정은_리포트_행을_만들지_않는다() {
    TestAccount account = createAccount();
    fixture.threeRuns(account);
    deletionPending(account);

    assertEquals(0, scheduler.runTick(MONDAY_0305));

    assertEquals(0, fixture.count("weekly_reports", account));
    assertEquals(0, fake.received().size());
  }

  @Test
  void 리포트를_만든_뒤_탈퇴를_요청하면_외부로_보내지_않는다() {
    TestAccount account = createAccount();
    fixture.threeRuns(account);
    scheduler.runTick(MONDAY_0305);
    deletionPending(account);

    assertTrue(worker.runOnce());

    Map<String, Object> request = fixture.request(account, 0);
    assertEquals("NO_CONSENT", request.get("status"));
    assertEquals(WeeklyConsentGate.DELETION_PENDING, request.get("failure_reason"));
    assertNull(request.get("input_summary"));
    assertEquals(0, fake.received().size());
  }

  private void withdraw(TestAccount account, UUID consent, Instant observedAt) {
    consents.withdraw(
        account.userId(), consent, new ConsentWithdraw(UUID.randomUUID(), observedAt));
  }

  private UUID consent(TestAccount account, String version, Instant agreedAt) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO consent_records
            (id, user_id, kind, text_version, agreed_at, withdrawn_at, withdrawal_observed_at, server_received_at)
        VALUES (?, ?, ?, ?, ?, NULL, NULL, ?)""",
        id,
        account.userId(),
        ConsentKind.AI_FEEDBACK.name(),
        version,
        agreedAt.atOffset(ZoneOffset.UTC),
        agreedAt.atOffset(ZoneOffset.UTC));
    return id;
  }

  private UUID currentConsent(TestAccount account) {
    return jdbc.queryForObject(
        "SELECT id FROM consent_records WHERE user_id = ? AND withdrawn_at IS NULL",
        UUID.class,
        account.userId());
  }

  private void deletionPending(TestAccount account) {
    jdbc.update(
        """
        UPDATE users SET status = 'DELETION_PENDING', deletion_requested_at = now(),
            purge_at = now() + interval '30 days'
        WHERE id = ?""",
        account.userId());
  }

  private JsonNode json(Object value) {
    try {
      return objectMapper.readTree(value.toString());
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  // provider만 바꾼 worker. 나머지는 context bean을 그대로 쓴다.
  private WeeklyReportWorker workerWith(FeedbackProvider calling) {
    return new WeeklyReportWorker(
        context.getBean(WeeklyReportProperties.class),
        context.getBean(JdbcTemplate.class),
        context.getBean(TransactionTemplate.class),
        context.getBean(ObjectMapper.class),
        context.getBean(WeeklyConsentGate.class),
        context.getBean(WeeklyGenerationSettings.class),
        context.getBean(InputItemsPendingConsentGuard.class),
        context.getBean(WeeklyTargetQuery.class),
        context.getBean(WeeklyPlanReader.class),
        context.getBean(WeeklyReportInputAssembler.class),
        context.getBean(PromptTemplateRegistry.class),
        calling,
        context.getBean(WeeklyOutputValidator.class),
        context.getBean(WeeklyInputItemsFile.class),
        context.getBean(CoachRules.class),
        context.getBean(ChangeLogService.class),
        context.getBean(Clock.class));
  }
}
