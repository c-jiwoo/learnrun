package com.learnrun.feedback.weekly.application;

import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.PLAN;
import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.TRENDS;
import static com.learnrun.feedback.weekly.application.WeeklyReportFixture.seoul;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

/**
 * T060: 동시 실행(FR-012, quickstart W13). scheduler 두 인스턴스가 같은 tick에 같은 사용자를 처리해도 리포트·요청은 사용자·주·회차마다 한
 * 행이고, worker 둘이 같은 요청을 함께 집지 않으며, 서버를 다시 띄워 lease가 남은 행이 있어도 외부 호출이 겹치지 않는다.
 */
@Import(AuthTestConfig.class)
class WeeklyReportConcurrencyIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final Instant MONDAY_0305 = seoul("2026-10-26T03:05");
  private static final int INSTANCES = 4;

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
    executor = Executors.newFixedThreadPool(INSTANCES);
  }

  @AfterEach
  void tearDown() {
    executor.shutdownNow();
  }

  @Test
  void scheduler_여럿이_같은_tick을_돌려도_리포트와_요청은_하나다() throws Exception {
    clock.setNow(MONDAY_0305);

    List<Integer> created = together(() -> scheduler.runTick(MONDAY_0305));

    assertEquals(1, created.stream().mapToInt(Integer::intValue).sum());
    assertEquals(1, fixture.count("weekly_reports", account));
    assertEquals(1, fixture.count("weekly_report_requests", account));
  }

  @Test
  void scheduler_여럿이_같은_날_늦은_run을_확인해도_한_번만_다시_만든다() throws Exception {
    clock.setNow(MONDAY_0305);
    scheduler.runTick(MONDAY_0305);
    Instant arrived = seoul("2026-10-26T12:00");
    clock.setNow(arrived);
    UUID consent =
        jdbc.queryForObject(
            "SELECT id FROM consent_records WHERE user_id = ? LIMIT 1",
            UUID.class,
            account.userId());
    fixture.run(account, consent, seoul("2026-10-25T07:00"));
    Instant tuesday = seoul("2026-10-27T03:05");
    clock.setNow(tuesday);

    List<Integer> changed = together(() -> scheduler.runTick(tuesday));

    assertEquals(1, changed.stream().mapToInt(Integer::intValue).sum());
    assertEquals(1, fixture.count("weekly_reports", account));
    assertEquals(1, fixture.report(account).get("regenerated_count"));
    assertEquals(2, fixture.count("weekly_report_requests", account));
  }

  @Test
  void worker_여럿이_같은_요청을_함께_집지_않는다() throws Exception {
    clock.setNow(MONDAY_0305);
    scheduler.runTick(MONDAY_0305);
    for (int i = 0; i < INSTANCES; i++) {
      fake.enqueue(weekly());
    }

    List<Boolean> claimed = together(() -> worker.runOnce());

    assertEquals(1, claimed.stream().filter(Boolean::booleanValue).count());
    assertEquals(1, fake.received().size());
    assertEquals(1, fixture.request(account, 0).get("attempts"));
    assertEquals("GENERATED", fixture.request(account, 0).get("status"));
  }

  @Test
  void 서버를_다시_띄워_lease가_남은_행이_있어도_호출과_행이_겹치지_않는다() {
    clock.setNow(MONDAY_0305);
    scheduler.runTick(MONDAY_0305);
    // 앞 서버가 첫 시도를 부르다 멈췄다.
    jdbc.update(
        """
        UPDATE weekly_report_requests
        SET status = 'REQUESTING', attempts = 1, first_sent_at = ?, last_sent_at = ?, lease_until = ?
        WHERE user_id = ?""",
        MONDAY_0305.atOffset(ZoneOffset.UTC),
        MONDAY_0305.atOffset(ZoneOffset.UTC),
        MONDAY_0305.plus(Duration.ofMinutes(2)).atOffset(ZoneOffset.UTC),
        account.userId());
    fake.enqueue(weekly(), weekly());

    // 다시 뜬 서버의 tick과 worker. lease가 남아 있는 동안은 집지 않는다.
    Instant restarted = MONDAY_0305.plusSeconds(60);
    clock.setNow(restarted);
    assertEquals(0, scheduler.runTick(restarted));
    assertFalse(worker.runOnce());

    clock.setNow(MONDAY_0305.plus(Duration.ofMinutes(3)));
    assertTrue(worker.runOnce());
    assertFalse(worker.runOnce());
    assertEquals(0, scheduler.runTick(clock.instant()));

    assertEquals(1, fake.received().size());
    assertEquals(2, fixture.request(account, 0).get("attempts"));
    assertEquals("GENERATED", fixture.request(account, 0).get("status"));
    assertEquals(1, fixture.count("weekly_reports", account));
    assertEquals(1, fixture.count("weekly_report_requests", account));
  }

  // 같은 작업을 INSTANCES개 쓰레드에서 한꺼번에 시작한다.
  private <T> List<T> together(Callable<T> task) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    List<Future<T>> futures = new ArrayList<>();
    for (int i = 0; i < INSTANCES; i++) {
      futures.add(
          executor.submit(
              () -> {
                start.await();
                return task.call();
              }));
    }
    start.countDown();
    List<T> results = new ArrayList<>();
    for (Future<T> future : futures) {
      results.add(future.get(30, TimeUnit.SECONDS));
    }
    return results;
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
