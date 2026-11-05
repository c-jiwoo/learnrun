package com.learnrun.feedback.weekly.application;

import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.PLAN;
import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.TRENDS;
import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.seoul;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome.FailureKind;
import com.learnrun.feedback.weekly.schedule.WeeklyReportScheduler;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.AuthTestConfig;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.MutableClock;
import com.learnrun.support.TestAccount;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * T058: 주간 worker 재시도(FR-026, research R10, quickstart W10). timeout·네트워크·5xx·429만 처음 포함 3회까지 1분·5분
 * 간격으로 부르고, 다음 시도 예정이 요청 {@code deadline_at}을 넘으면 마지막 실패로 끝낸다. 시각은 {@link MutableClock}으로 옮긴다.
 */
@Import(AuthTestConfig.class)
class WeeklyReportWorkerRetryTest extends EmbeddedPostgresIntegrationTest {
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
    fixture.threeRuns(account);
  }

  @Test
  void 서버_오류가_세_번이면_1분_5분_간격으로_시도하고_FAILED와_attempts_3을_남긴다() {
    create(MONDAY_0305);
    fake.enqueue(
        error(FailureKind.HTTP_5XX), error(FailureKind.HTTP_5XX), error(FailureKind.HTTP_5XX));

    assertTrue(worker.runOnce());
    assertEquals("PENDING", request().get("status"));
    assertEquals(
        MONDAY_0305.plus(Duration.ofMinutes(1)), instant(request().get("next_attempt_at")));
    assertEquals("PENDING", fixture.report(account).get("ai_status"));
    // 예정 시각 전에는 집지 않는다.
    assertFalse(worker.runOnce());

    clock.advance(Duration.ofMinutes(1));
    assertTrue(worker.runOnce());
    assertEquals(
        MONDAY_0305.plus(Duration.ofMinutes(6)), instant(request().get("next_attempt_at")));
    clock.advance(Duration.ofMinutes(4));
    assertFalse(worker.runOnce());

    clock.advance(Duration.ofMinutes(1));
    assertTrue(worker.runOnce());

    Map<String, Object> request = request();
    assertEquals("FAILED", request.get("status"));
    assertEquals(3, request.get("attempts"));
    assertEquals("HTTP_5XX", request.get("failure_reason"));
    assertNotNull(request.get("completed_at"));
    assertEquals(3, fake.received().size());
    Map<String, Object> report = fixture.report(account);
    assertEquals("FAILED", report.get("ai_status"));
    assertNull(report.get("ai_sections"));
    assertEquals(3, json(report.get("summary")));
    assertFalse(worker.runOnce());
  }

  @Test
  void 세_번_모두_timeout이면_TIMED_OUT이다() {
    create(MONDAY_0305);
    fake.enqueue(
        error(FailureKind.TIMEOUT), error(FailureKind.TIMEOUT), error(FailureKind.TIMEOUT));

    drainOverMinutes(10);

    assertEquals("TIMED_OUT", request().get("status"));
    assertEquals("TIMEOUT", request().get("failure_reason"));
    assertEquals(3, request().get("attempts"));
    assertEquals("TIMED_OUT", fixture.report(account).get("ai_status"));
  }

  @Test
  void 중간에_다른_실패가_섞이면_마지막이_timeout이어도_FAILED다() {
    create(MONDAY_0305);
    fake.enqueue(
        error(FailureKind.TIMEOUT), error(FailureKind.NETWORK), error(FailureKind.TIMEOUT));

    drainOverMinutes(10);

    assertEquals("FAILED", request().get("status"));
    assertEquals("TIMEOUT", request().get("failure_reason"));
    assertEquals(3, request().get("attempts"));
  }

  @Test
  void 서버_오류_뒤_정상이면_GENERATED다() {
    create(MONDAY_0305);
    fake.enqueue(error(FailureKind.HTTP_5XX), weekly());

    drainOverMinutes(10);

    assertEquals("GENERATED", request().get("status"));
    assertEquals(2, request().get("attempts"));
    assertEquals("GENERATED", fixture.report(account).get("ai_status"));
    assertNotNull(fixture.report(account).get("ai_sections"));
    assertEquals(2, fake.received().size());
  }

  @Test
  void 요청_오류는_다시_시도하지_않는다() {
    create(MONDAY_0305);
    fake.enqueue(error(FailureKind.HTTP_4XX), weekly());

    drainOverMinutes(10);

    assertEquals("FAILED", request().get("status"));
    assertEquals("HTTP_4XX", request().get("failure_reason"));
    assertEquals(1, request().get("attempts"));
    assertEquals(1, fake.received().size());
  }

  @Test
  void 검사에서_탈락하면_다시_시도하지_않는다() {
    create(MONDAY_0305);
    fake.enqueue(
        FakeScript.weekly(
            List.of("지난주 13km를 달렸어요."),
            List.of("가장 길게 달린 러닝이었어요."),
            List.of("페이스가 조금 흔들렸어요."),
            TRENDS,
            PLAN),
        weekly());

    drainOverMinutes(10);

    assertEquals("REJECTED", request().get("status"));
    assertEquals(1, request().get("attempts"));
    assertEquals(1, fake.received().size());
  }

  @Test
  void 요청_한도_초과는_Retry_After가_정한_간격보다_길면_그만큼_기다린다() {
    create(MONDAY_0305);
    fake.enqueue(new FakeScript.Error(FailureKind.HTTP_429, Duration.ofMinutes(3)), weekly());

    assertTrue(worker.runOnce());
    assertEquals(
        MONDAY_0305.plus(Duration.ofMinutes(3)), instant(request().get("next_attempt_at")));
    assertEquals("HTTP_429", request().get("failure_reason"));

    clock.advance(Duration.ofMinutes(2));
    assertFalse(worker.runOnce());
    clock.advance(Duration.ofMinutes(1));
    assertTrue(worker.runOnce());
    assertEquals("GENERATED", request().get("status"));
  }

  @Test
  void 요청_한도_초과의_Retry_After가_0이거나_짧으면_정한_간격을_하한으로_쓴다() {
    create(MONDAY_0305);
    fake.enqueue(
        new FakeScript.Error(FailureKind.HTTP_429, Duration.ZERO),
        new FakeScript.Error(FailureKind.HTTP_429, Duration.ofSeconds(10)),
        weekly());

    assertTrue(worker.runOnce());
    assertEquals(
        MONDAY_0305.plus(Duration.ofMinutes(1)), instant(request().get("next_attempt_at")));
    assertFalse(worker.runOnce());

    clock.advance(Duration.ofMinutes(1));
    assertTrue(worker.runOnce());
    assertEquals(
        MONDAY_0305.plus(Duration.ofMinutes(6)), instant(request().get("next_attempt_at")));
    assertEquals(2, fake.received().size());
  }

  @Test
  void 다음_시도_예정이_마감을_넘으면_시도하지_않고_마지막_실패로_끝낸다() {
    create(MONDAY_0305);
    // 03:05에 만든 요청의 마감은 09:00이다. 처음 시도가 08:58에야 시작됐다.
    clock.setNow(seoul("2026-10-26T08:58"));
    fake.enqueue(error(FailureKind.HTTP_5XX), error(FailureKind.HTTP_5XX), weekly());

    assertTrue(worker.runOnce());
    assertEquals("PENDING", request().get("status"));
    clock.setNow(seoul("2026-10-26T08:59"));
    // 두 번째 실패 뒤 다음 예정은 09:04라 마감 09:00을 넘는다.
    assertTrue(worker.runOnce());

    Map<String, Object> request = request();
    assertEquals("FAILED", request.get("status"));
    assertEquals(2, request.get("attempts"));
    assertEquals("HTTP_5XX", request.get("failure_reason"));
    clock.setNow(seoul("2026-10-26T09:10"));
    assertFalse(worker.runOnce());
    assertEquals(2, fake.received().size());
  }

  @Test
  void 재시도_예정보다_늦게_집혀_마감이_지났으면_부르지_않고_앞_실패로_닫는다() {
    create(MONDAY_0305);
    fake.enqueue(error(FailureKind.TIMEOUT), weekly());
    assertTrue(worker.runOnce());

    clock.setNow(seoul("2026-10-26T09:01"));
    assertTrue(worker.runOnce());

    assertEquals("TIMED_OUT", request().get("status"));
    assertEquals("TIMEOUT", request().get("failure_reason"));
    assertEquals(1, request().get("attempts"));
    assertEquals(1, fake.received().size());
  }

  @Test
  void 월요일_03시05분에_만든_요청은_마감이_09시_화요일_10시에_만든_요청은_10시30분이다() {
    create(MONDAY_0305);
    assertEquals(seoul("2026-10-26T09:00"), instant(request().get("deadline_at")));

    TestAccount late = createAccount();
    fixture.threeRuns(late);
    Instant tuesday1000 = seoul("2026-10-27T10:00");
    clock.setNow(tuesday1000);
    scheduler.runTick(tuesday1000);
    assertEquals(
        seoul("2026-10-27T10:30"),
        instant(
            jdbc.queryForObject(
                "SELECT deadline_at FROM weekly_report_requests WHERE user_id = ?",
                Timestamp.class,
                late.userId())));
  }

  @Test
  void lease가_지난_행은_그_시도를_실패_1회로_세고_남은_횟수만큼_다시_부른다() {
    create(MONDAY_0305);
    crashedWhileRequesting(1);
    clock.advance(Duration.ofMinutes(3));
    fake.enqueue(weekly());

    assertTrue(worker.runOnce());

    Map<String, Object> request = request();
    assertEquals("GENERATED", request.get("status"));
    assertEquals(2, request.get("attempts"));
    assertEquals(1, fake.received().size());
  }

  @Test
  void 마지막_시도_중에_lease가_지나면_더_부르지_않고_FAILED다() {
    create(MONDAY_0305);
    crashedWhileRequesting(3);
    clock.advance(Duration.ofMinutes(3));
    fake.enqueue(weekly());

    assertTrue(worker.runOnce());

    Map<String, Object> request = request();
    assertEquals("FAILED", request.get("status"));
    assertEquals("LEASE_EXPIRED", request.get("failure_reason"));
    assertEquals(3, request.get("attempts"));
    assertEquals(0, fake.received().size());
    assertEquals("FAILED", fixture.report(account).get("ai_status"));
  }

  @Test
  void lease가_남은_행은_다른_worker가_집지_않는다() {
    create(MONDAY_0305);
    crashedWhileRequesting(1);

    assertFalse(worker.runOnce());
    assertEquals("REQUESTING", request().get("status"));
  }

  // ---- 도우미

  private void create(Instant at) {
    clock.setNow(at);
    assertEquals(1, scheduler.runTick(at));
    assertEquals("PENDING", request().get("status"));
  }

  // provider를 부르던 worker가 죽었다. lease는 2분이다.
  private void crashedWhileRequesting(int attempts) {
    Instant now = clock.instant();
    jdbc.update(
        """
        UPDATE weekly_report_requests
        SET status = 'REQUESTING', attempts = ?, first_sent_at = ?, last_sent_at = ?, lease_until = ?
        WHERE user_id = ?""",
        attempts,
        now.atOffset(ZoneOffset.UTC),
        now.atOffset(ZoneOffset.UTC),
        now.plus(Duration.ofMinutes(2)).atOffset(ZoneOffset.UTC),
        account.userId());
  }

  // 1분씩 옮기며 집을 수 있는 요청을 모두 처리한다.
  private void drainOverMinutes(int minutes) {
    for (int i = 0; i <= minutes; i++) {
      while (worker.runOnce()) {
        // 지금 집을 수 있는 것을 모두 처리한다.
      }
      clock.advance(Duration.ofMinutes(1));
    }
  }

  private Map<String, Object> request() {
    return fixture.request(account, 0);
  }

  private int json(Object summary) {
    try {
      return objectMapper.readTree(summary.toString()).get("runCount").asInt();
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  private static FakeScript error(FailureKind kind) {
    return FakeScript.error(kind);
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
