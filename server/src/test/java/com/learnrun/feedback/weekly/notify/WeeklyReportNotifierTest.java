package com.learnrun.feedback.weekly.notify;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.feedback.weekly.WeeklyReportProperties;
import com.learnrun.feedback.weekly.application.WeeklyNotifyState;
import com.learnrun.friends.push.FcmSender;
import com.learnrun.friends.push.FcmTransport;
import com.learnrun.friends.push.FcmTransport.FcmRequest;
import com.learnrun.friends.push.PushDeviceService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.MutableClock;
import com.learnrun.support.TestAccount;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * T067: 주간 리포트 알림 발송 규칙(FR-030·FR-031, research R12). embedded PostgreSQL에 리포트 행을 직접 넣고, 실제 {@link
 * FcmSender}에 fake transport를 붙여 시각을 고정한 tick으로 발송 조건·횟수·payload를 본다. 서울 사용자, 소속 주 2026-10-26.
 */
class WeeklyReportNotifierTest extends EmbeddedPostgresIntegrationTest {
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private static final ZoneId LOS_ANGELES = ZoneId.of("America/Los_Angeles");
  private static final ZoneId LONDON = ZoneId.of("Europe/London");
  private static final LocalDate WEEK = LocalDate.parse("2026-10-26");
  private static final Set<String> PAYLOAD_KEYS =
      Set.of("schema", "type", "sentAt", "accountHint", "phraseKey", "weekStart");

  @Autowired WeeklyReportProperties properties;
  @Autowired TransactionTemplate transaction;
  @Autowired PushDeviceService devices;

  private final FakeTransport transport = new FakeTransport();
  private final MutableClock clock = new MutableClock(Instant.parse("2026-11-02T00:00:00Z"));
  private WeeklyReportNotifier notifier;
  private long changeSeq;

  @BeforeEach
  void setUp() {
    FcmSender sender = new FcmSender(devices, transport, clock, duration -> {});
    notifier =
        new WeeklyReportNotifier(
            properties,
            jdbc,
            transaction,
            devices,
            new FcmWeeklyReportPushPublisher(sender, Runnable::run),
            clock);
  }

  @Test
  void 월요일_03시에_만든_리포트는_09시_전에는_보내지_않고_09시에_한_번_보낸다() {
    TestAccount account = accountWithDevice();
    report(account, at("2026-11-02T03:05"), "GENERATED");

    assertEquals(0, tick("2026-11-02T08:59"));
    assertEquals(WeeklyNotifyState.WAITING, state(account));

    assertEquals(1, tick("2026-11-02T09:00"));
    assertEquals(0, tick("2026-11-02T09:05"));
    assertEquals(WeeklyNotifyState.SENT, state(account));
    assertEquals(at("2026-11-02T09:00"), notifiedAt(account));
    assertEquals(1, transport.sent.size());
  }

  @Test
  void 화요일_10시에_처음_만든_리포트는_바로_보낸다() {
    TestAccount account = accountWithDevice();
    report(account, at("2026-11-03T10:00"), "PENDING");

    assertEquals(1, tick("2026-11-03T10:00"));
    assertEquals(WeeklyNotifyState.SENT, state(account));
  }

  @Test
  void 밤_22시에_처음_만든_리포트는_보내지_않는다() {
    TestAccount account = accountWithDevice();
    report(account, at("2026-11-03T22:00"), "PENDING");

    assertEquals(0, tick("2026-11-03T22:05"));
    assertEquals(WeeklyNotifyState.SKIPPED_LATE, state(account));
    assertNull(notifiedAt(account));
    assertEquals(0, transport.sent.size());
  }

  @Test
  void 그날_21시까지_못_보냈으면_다음_tick에서_생략한다() {
    TestAccount account = accountWithDevice();
    report(account, at("2026-11-02T03:05"), "GENERATED");

    assertEquals(0, tick("2026-11-02T21:00"));
    assertEquals(WeeklyNotifyState.SKIPPED_LATE, state(account));
  }

  @Test
  void 토글이_꺼져_있으면_보내지_않는다() {
    TestAccount account = accountWithDevice();
    jdbc.update(
        "UPDATE user_profiles SET weekly_report_notification_receive = false WHERE user_id = ?",
        account.userId());
    report(account, at("2026-11-02T03:05"), "GENERATED");

    assertEquals(0, tick("2026-11-02T09:00"));
    assertEquals(WeeklyNotifyState.SKIPPED_OFF, state(account));
    assertEquals(0, transport.sent.size());
  }

  @Test
  void 보낼_시각_전에_다시_켜면_보낸다() {
    TestAccount account = accountWithDevice();
    jdbc.update(
        "UPDATE user_profiles SET weekly_report_notification_receive = false WHERE user_id = ?",
        account.userId());
    report(account, at("2026-11-02T03:05"), "GENERATED");
    assertEquals(0, tick("2026-11-02T08:00"));
    jdbc.update(
        "UPDATE user_profiles SET weekly_report_notification_receive = true WHERE user_id = ?",
        account.userId());

    assertEquals(1, tick("2026-11-02T09:00"));
  }

  @Test
  void 기기가_없으면_보내지_않는다() {
    TestAccount account = createAccount();
    report(account, at("2026-11-02T03:05"), "GENERATED");

    assertEquals(0, tick("2026-11-02T09:00"));
    assertEquals(WeeklyNotifyState.SKIPPED_NO_DEVICE, state(account));
  }

  @Test
  void AI_글이_실패한_리포트도_보낸다() {
    TestAccount account = accountWithDevice();
    report(account, at("2026-11-02T03:05"), "FAILED");

    assertEquals(1, tick("2026-11-02T09:00"));
    assertEquals(WeeklyNotifyState.SENT, state(account));
  }

  @Test
  void 다시_만든_뒤에는_추가로_보내지_않는다() {
    TestAccount account = accountWithDevice();
    report(account, at("2026-11-02T03:05"), "GENERATED");
    assertEquals(1, tick("2026-11-02T09:00"));

    // 늦은 run으로 다시 만들기(US3)는 notify_state를 건드리지 않는다.
    jdbc.update(
        """
        UPDATE weekly_reports SET regenerated_count = 1, aggregated_at = ?, revision = revision + 1
        WHERE user_id = ?""",
        at("2026-11-04T03:00").atOffset(ZoneOffset.UTC),
        account.userId());

    assertEquals(0, tick("2026-11-04T09:00"));
    assertEquals(1, transport.sent.size());
  }

  @Test
  void notifier를_두_번_돌려도_한_번만_보낸다() {
    TestAccount account = accountWithDevice();
    report(account, at("2026-11-02T03:05"), "GENERATED");

    assertEquals(1, tick("2026-11-02T09:00"));
    assertEquals(0, tick("2026-11-02T09:00"));
    assertEquals(1, transport.sent.size());
  }

  @Test
  void payload에는_정해진_key만_있고_숫자나_건강_정보가_없다() {
    TestAccount account = accountWithDevice();
    report(account, at("2026-11-02T03:05"), "GENERATED");

    tick("2026-11-02T09:00");

    FcmRequest request = transport.sent.getFirst();
    Map<String, String> data = request.data();
    assertEquals(PAYLOAD_KEYS, data.keySet());
    assertEquals("1", data.get("schema"));
    assertEquals("WEEKLY_REPORT_READY", data.get("type"));
    assertEquals("weekly_report.ready", data.get("phraseKey"));
    assertEquals(WEEK.toString(), data.get("weekStart"));
    assertEquals(accountHint(account), data.get("accountHint"));
    assertEquals(at("2026-11-02T09:00").toString(), data.get("sentAt"));
    String all = String.join(" ", data.values());
    assertFalse(all.contains("12345"), all);
    for (String word : List.of("통증", "심박", "피로", "pain", "heart", "fatigue", "distance")) {
      assertFalse(all.toLowerCase().contains(word), word);
    }
    assertEquals("high", request.priority());
    assertEquals(Duration.ofHours(12), request.ttl());
    assertEquals("weekly_report", request.collapseKey());
  }

  @Test
  void 탈퇴_대기_계정에는_보내지_않는다() {
    TestAccount account = accountWithDevice();
    jdbc.update(
        """
        UPDATE users SET status = 'DELETION_PENDING', deletion_requested_at = now(),
            purge_at = now() + interval '7 days'
        WHERE id = ?""",
        account.userId());
    report(account, at("2026-11-02T03:05"), "GENERATED");

    assertEquals(0, tick("2026-11-02T09:00"));
    assertEquals(WeeklyNotifyState.SKIPPED_OFF, state(account));
    assertEquals(0, transport.sent.size());
  }

  @Test
  void 로스앤젤레스_사용자는_그_시간대_09시에_보낸다() {
    TestAccount account = accountWithDevice();
    report(account, at("2026-11-02T03:05", LOS_ANGELES), "GENERATED", LOS_ANGELES.getId());

    // 서울 09:00은 로스앤젤레스 일요일 16:00이라 아직 보낼 때가 아니다.
    assertEquals(0, tick("2026-11-02T09:00"));
    assertEquals(0, tickAt(at("2026-11-02T08:59", LOS_ANGELES)));
    assertEquals(WeeklyNotifyState.WAITING, state(account));

    assertEquals(1, tickAt(at("2026-11-02T09:00", LOS_ANGELES)));
    assertEquals(WeeklyNotifyState.SENT, state(account));
  }

  @Test
  void 로스앤젤레스_사용자는_그_시간대_21시_전까지만_보낸다() {
    TestAccount early = accountWithDevice();
    TestAccount late = accountWithDevice();
    report(early, at("2026-11-03T20:59", LOS_ANGELES), "PENDING", LOS_ANGELES.getId());
    assertEquals(1, tickAt(at("2026-11-03T20:59", LOS_ANGELES)));
    assertEquals(WeeklyNotifyState.SENT, state(early));

    report(late, at("2026-11-03T21:00", LOS_ANGELES), "PENDING", LOS_ANGELES.getId());
    assertEquals(0, tickAt(at("2026-11-03T21:00", LOS_ANGELES)));
    assertEquals(WeeklyNotifyState.SKIPPED_LATE, state(late));
  }

  @Test
  void 아직_보낼_때가_아닌_행이_앞을_차지해도_한_tick에_뒤_행까지_보낸다() {
    WeeklyReportNotifier small =
        new WeeklyReportNotifier(
            properties,
            jdbc,
            transaction,
            devices,
            new FcmWeeklyReportPushPublisher(
                new FcmSender(devices, transport, clock, duration -> {}), Runnable::run),
            clock,
            2);
    // 로스앤젤레스 월요일 03:05(UTC 11:05)에 만든 세 행은 그 시간대 09:00 전이라 기다린다.
    List<TestAccount> waiting = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      TestAccount account = accountWithDevice();
      report(account, at("2026-11-02T03:05", LOS_ANGELES), "GENERATED", LOS_ANGELES.getId());
      waiting.add(account);
    }
    // 런던 월요일 12:00(UTC 12:00)에 만든 두 행은 정렬상 뒤지만 바로 보낼 차례다.
    TestAccount first = accountWithDevice();
    TestAccount second = accountWithDevice();
    report(first, at("2026-11-02T12:00", LONDON), "GENERATED", LONDON.getId());
    report(second, at("2026-11-02T12:00", LONDON), "GENERATED", LONDON.getId());

    Instant now = at("2026-11-02T13:00", LONDON);
    clock.setNow(now);
    assertEquals(2, small.runTick(now));
    assertEquals(WeeklyNotifyState.SENT, state(first));
    assertEquals(WeeklyNotifyState.SENT, state(second));
    for (TestAccount account : waiting) {
      assertEquals(WeeklyNotifyState.WAITING, state(account));
    }
  }

  @Test
  void 판정이_잇달아_실패하는_행은_끝내고_다른_행은_보낸다() {
    TestAccount broken = accountWithDevice();
    TestAccount fine = accountWithDevice();
    report(broken, at("2026-11-02T03:00"), "GENERATED", "Mars/Olympus");
    report(fine, at("2026-11-02T03:05"), "GENERATED");

    assertEquals(1, tick("2026-11-02T09:00"));
    assertEquals(WeeklyNotifyState.SENT, state(fine));
    for (int i = 1; i < WeeklyReportNotifier.MAX_FAILURES; i++) {
      assertEquals(WeeklyNotifyState.WAITING, state(broken));
      tick("2026-11-02T09:05");
    }
    assertEquals(WeeklyNotifyState.SKIPPED_LATE, state(broken));
    assertNull(notifiedAt(broken));
  }

  private int tick(String seoulLocal) {
    return tickAt(at(seoulLocal));
  }

  private int tickAt(Instant now) {
    clock.setNow(now);
    return notifier.runTick(now);
  }

  private TestAccount accountWithDevice() {
    TestAccount account = createAccount();
    devices.register(
        account.userId(), UUID.randomUUID(), "token-" + account.userId(), "ANDROID", "1");
    return account;
  }

  private void report(TestAccount account, Instant firstGeneratedAt, String aiStatus) {
    report(account, firstGeneratedAt, aiStatus, SEOUL.getId());
  }

  private void report(
      TestAccount account, Instant firstGeneratedAt, String aiStatus, String zoneId) {
    boolean generated = aiStatus.equals("GENERATED");
    jdbc.update(
        """
        INSERT INTO weekly_reports (user_id, week_start, zone_id, summary, picks, included_run_ids,
            ai_status, ai_sections, aggregated_at, first_generated_at, notify_state, revision,
            change_seq, updated_at)
        VALUES (?, ?, ?, CAST(? AS jsonb), '[]'::jsonb, '{}'::uuid[], ?, CAST(? AS jsonb), ?, ?,
            'WAITING', 0, ?, ?)""",
        account.userId(),
        WEEK,
        zoneId,
        "{\"runCount\":3,\"distanceMeters\":12345,\"movingMs\":4000000}",
        aiStatus,
        generated ? "{\"summary\":[\"통증 없이 잘 달렸어요.\"]}" : null,
        firstGeneratedAt.atOffset(ZoneOffset.UTC),
        firstGeneratedAt.atOffset(ZoneOffset.UTC),
        ++changeSeq,
        firstGeneratedAt.atOffset(ZoneOffset.UTC));
  }

  private WeeklyNotifyState state(TestAccount account) {
    return WeeklyNotifyState.valueOf(
        jdbc.queryForObject(
            "SELECT notify_state FROM weekly_reports WHERE user_id = ? AND week_start = ?",
            String.class,
            account.userId(),
            WEEK));
  }

  private Instant notifiedAt(TestAccount account) {
    var value =
        jdbc.queryForObject(
            "SELECT notified_at FROM weekly_reports WHERE user_id = ? AND week_start = ?",
            java.time.OffsetDateTime.class,
            account.userId(),
            WEEK);
    return value == null ? null : value.toInstant();
  }

  private String accountHint(TestAccount account) {
    String hint =
        jdbc.queryForObject(
            "SELECT account_hint FROM users WHERE id = ?", String.class, account.userId());
    assertNotNull(hint);
    assertTrue(hint.length() > 0);
    return hint;
  }

  private static Instant at(String seoulLocal) {
    return at(seoulLocal, SEOUL);
  }

  private static Instant at(String local, ZoneId zone) {
    return LocalDateTime.parse(local).atZone(zone).toInstant();
  }

  private static class FakeTransport implements FcmTransport {
    final List<FcmRequest> sent = new ArrayList<>();

    @Override
    public void send(FcmRequest request) {
      sent.add(request);
    }
  }
}
