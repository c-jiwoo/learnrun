package com.learnrun.feedback.weekly.application;

import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.PLAN;
import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.TRENDS;
import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.seoul;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

/**
 * T062 리뷰 반영: 앞 회차를 부르는 사이 늦은 run으로 다음 회차가 생기면 앞 회차는 다시 대기로 돌아가지 않고 외부 호출 없이 {@code SUPERSEDED}로
 * 닫힌다. 시도별 timeout을 2초로 줄여 fake가 실제로 그만큼 기다리는 동안 다시 만든다.
 */
@Import(AuthTestConfig.class)
@TestPropertySource(properties = "learnrun.feedback.weekly.gms-timeout=2s")
class WeeklyReportSupersededTest extends EmbeddedPostgresIntegrationTest {
  private static final Instant MONDAY_0305 = seoul("2026-10-26T03:05");
  private static final Instant MONDAY_0310 = seoul("2026-10-26T03:10");

  @Autowired RunSyncService runSync;
  @Autowired WeeklyReportScheduler scheduler;
  @Autowired WeeklyReportWorker worker;
  @Autowired FeedbackProvider provider;
  @Autowired MutableClock clock;

  private WeeklyReportFixture fixture;
  private FakeFeedbackProvider fake;
  private TestAccount account;
  private ExecutorService executor;

  @BeforeEach
  void setUp() {
    fixture = new WeeklyReportFixture(new FeedbackRunFixture(runSync, objectMapper, jdbc), jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
    account = createAccount();
    fixture.threeRuns(account);
    clock.setNow(MONDAY_0305);
    assertEquals(1, scheduler.runTick(MONDAY_0305));
    executor = Executors.newSingleThreadExecutor();
  }

  @AfterEach
  void tearDown() {
    executor.shutdownNow();
  }

  @Test
  void 부르는_중에_다음_회차가_생기면_실패해도_대기로_돌아가지_않고_SUPERSEDED로_닫는다() throws Exception {
    clock.setNow(MONDAY_0310);
    // 시도별 timeout(2초)보다 길어 TIMEOUT으로 끝난다. 다음 예정 03:11은 마감 09:00 안이라 원래는 다시 부른다.
    fake.enqueue(FakeScript.slow(Duration.ofSeconds(10)), weekly());
    Future<Boolean> first = executor.submit(worker::runOnce);
    awaitRequesting();

    regenerate();
    assertTrue(first.get(30, TimeUnit.SECONDS));

    Map<String, Object> previous = fixture.request(account, 0);
    assertEquals("FAILED", previous.get("status"));
    assertEquals("SUPERSEDED", previous.get("failure_reason"));
    assertNull(previous.get("next_attempt_at"));
    assertEquals(1, previous.get("attempts"));
    assertEquals("PENDING", fixture.report(account).get("ai_status"));

    // 다음 회차만 부른다.
    assertTrue(worker.runOnce());
    assertFalse(worker.runOnce());
    assertEquals(2, fake.received().size());
    assertEquals("GENERATED", fixture.request(account, 1).get("status"));
    assertEquals("GENERATED", fixture.report(account).get("ai_status"));
    assertEquals(1, fixture.request(account, 0).get("attempts"));
  }

  @Test
  void 다음_회차가_있는_앞_회차는_집혀도_외부로_보내지_않고_닫는다() {
    // 앞 서버가 첫 시도를 부르다 멈춘 사이 다시 만들었다. 다시 만들기는 부르는 중인 요청을 닫지 않는다.
    jdbc.update(
        """
        UPDATE weekly_report_requests
        SET status = 'REQUESTING', attempts = 1, first_sent_at = ?, last_sent_at = ?, lease_until = ?
        WHERE user_id = ?""",
        MONDAY_0305.atOffset(ZoneOffset.UTC),
        MONDAY_0305.atOffset(ZoneOffset.UTC),
        MONDAY_0305.plus(Duration.ofMinutes(2)).atOffset(ZoneOffset.UTC),
        account.userId());
    clock.setNow(MONDAY_0310);
    regenerate();
    fake.enqueue(weekly(), weekly());

    // lease가 지난 앞 회차를 먼저 집는다.
    assertTrue(worker.runOnce());
    Map<String, Object> previous = fixture.request(account, 0);
    assertEquals("FAILED", previous.get("status"));
    assertEquals("SUPERSEDED", previous.get("failure_reason"));
    assertEquals(1, previous.get("attempts"));
    assertEquals(0, fake.received().size());
    assertEquals("PENDING", fixture.report(account).get("ai_status"));

    assertTrue(worker.runOnce());
    assertEquals(1, fake.received().size());
    assertEquals("GENERATED", fixture.request(account, 1).get("status"));
  }

  // 같은 날 다시 확인하도록 확인 날짜를 전날로 돌리고 늦은 run을 넣어 다시 만든다.
  private void regenerate() {
    UUID consent =
        jdbc.queryForObject(
            "SELECT id FROM consent_records WHERE user_id = ? LIMIT 1",
            UUID.class,
            account.userId());
    fixture.run(account, consent, seoul("2026-10-25T07:00"));
    jdbc.update(
        "UPDATE weekly_reports SET last_checked_on = DATE '2026-10-25' WHERE user_id = ?",
        account.userId());
    assertEquals(1, scheduler.runTick(clock.instant()));
    assertEquals(1, fixture.report(account).get("regenerated_count"));
    assertEquals("PENDING", fixture.request(account, 1).get("status"));
  }

  private void awaitRequesting() throws InterruptedException {
    for (int i = 0; i < 100; i++) {
      if ("REQUESTING".equals(fixture.request(account, 0).get("status"))
          && fake.received().size() == 1) {
        return;
      }
      Thread.sleep(20);
    }
    throw new AssertionError("앞 회차가 외부 호출을 시작하지 않았다");
  }

  private static FakeScript weekly() {
    return FakeScript.weekly(
        List.of("지난주에도 꾸준히 달렸어요."),
        List.of("가장 길게 달린 러닝이었어요."),
        List.of("페이스가 조금 흔들렸어요."),
        TRENDS,
        PLAN);
  }
}
