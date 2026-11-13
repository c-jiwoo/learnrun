package com.learnrun.admin.users;

import com.learnrun.feedback.weekly.WeeklyClockConfig;
import com.learnrun.feedback.weekly.application.WeeklyReportService;
import com.learnrun.feedback.weekly.notify.WeeklyReportNotifier;
import com.learnrun.feedback.weekly.notify.WeeklyReportPushMessage;
import com.learnrun.feedback.weekly.notify.WeeklyReportPushPublisher;
import com.learnrun.feedback.weekly.schedule.UserZoneResolver;
import com.learnrun.push.PushDeviceService;
import com.learnrun.push.PushIds;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 운영자 푸시 조작(019 US8, FR-026·FR-027, research R17). 감사 기록과 대상 유저 잠금은 {@link AdminUserActionService}가
 * 하고, 여기서는 판정과 발송만 한다. 호출한 트랜잭션 안에서 돌고, 실제 발송은 그 트랜잭션이 커밋된 뒤에만 한다. 감사 로그를 못 남겨 롤백되면 아무것도 나가지 않는다.
 *
 * <p>서버 push provider가 로그 구현이면 검사는 똑같이 다 하고 로그 publisher로 넘긴 뒤 결과만 {@code PUSH_DISABLED}로 돌려준다.
 * 운영자가 "서버에서 푸시가 꺼져 있다"는 걸 바로 알게 하려는 것이다.
 */
@Slf4j
@Component
public class AdminPushSender {
  /** 시간대를 알 수 없는 유저(run 없음)의 테스트 주간 리포트 알림 기준 시간대. */
  static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Seoul");

  private final JdbcTemplate jdbc;
  private final WeeklyReportService reports;
  private final WeeklyReportNotifier notifier;
  private final WeeklyReportPushPublisher weeklyPublisher;
  private final UserZoneResolver zones;
  private final PushDeviceService devices;
  private final Clock clock;

  public AdminPushSender(
      JdbcTemplate jdbc,
      WeeklyReportService reports,
      WeeklyReportNotifier notifier,
      WeeklyReportPushPublisher weeklyPublisher,
      UserZoneResolver zones,
      PushDeviceService devices,
      @Qualifier(WeeklyClockConfig.WEEKLY_CLOCK) Clock clock) {
    this.jdbc = jdbc;
    this.reports = reports;
    this.notifier = notifier;
    this.weeklyPublisher = weeklyPublisher;
    this.zones = zones;
    this.devices = devices;
    this.clock = clock;
  }

  /**
   * 유저 시간대 기준 지난주(월~일) 리포트를 없으면 만들고 바로 알림을 보낸다. 018 알림 시간대(09:00~21:00)는 건너뛰지만 수신 설정·계정 상태·기기는 지킨다.
   * 보내면 리포트 알림 상태를 {@code SENT}로 바꿔 notifier가 다시 보내지 않는다.
   */
  public ActionRequests.WeeklyReportResult sendWeeklyReport(UUID userId) {
    Recipient recipient = recipient(userId);
    Optional<ZoneId> zone = zones.resolve(userId);
    if (zone.isEmpty()) {
      return weekly(recipient.active() ? ActionRequests.PushResult.NO_RUNS : notActive(), null);
    }
    Instant now = clock.instant();
    LocalDate weekStart = lastWeek(now, zone.get());
    if (!recipient.active()) {
      return weekly(notActive(), weekStart);
    }
    switch (reports.createIfAbsent(userId, weekStart, zone.get(), now)) {
      case NO_CONSENT -> {
        return weekly(ActionRequests.PushResult.NO_CONSENT, weekStart);
      }
      case NO_RUNS -> {
        return weekly(ActionRequests.PushResult.NO_RUNS, weekStart);
      }
      case CREATED, EXISTS -> {
        // 아래에서 보낸다.
      }
    }
    WeeklyReportNotifier.Immediate immediate = notifier.sendNow(userId, weekStart, now);
    ActionRequests.PushResult result =
        switch (immediate.result()) {
          case READY -> {
            WeeklyReportPushMessage message = immediate.message();
            afterCommit(() -> weeklyPublisher.publish(message));
            yield delivered(weeklyPublisher.delivers());
          }
          // createIfAbsent가 만들었거나 있다고 했으니 생기지 않는다. 생기면 지난주 run이 없는 것과 같다.
          case NO_REPORT -> ActionRequests.PushResult.NO_RUNS;
          case NOT_ACTIVE -> notActive();
          case RECEIVE_OFF -> ActionRequests.PushResult.RECEIVE_OFF;
          case NO_DEVICE -> ActionRequests.PushResult.NO_DEVICE;
        };
    return weekly(result, weekStart);
  }

  /**
   * 고른 종류의 테스트 알림을 보낸다. 리포트 같은 데이터는 만들거나 바꾸지 않고, 수신 설정은 지킨다. 지금 종류는 주간 리포트 하나다(친구 알림은 014를 지우면서
   * 뺐다).
   */
  public ActionRequests.TestPushResult sendTestPush(UUID userId, ActionRequests.TestPushType type) {
    Recipient recipient = recipient(userId);
    if (!recipient.active()) {
      return new ActionRequests.TestPushResult(notActive());
    }
    boolean receive =
        switch (type) {
          case WEEKLY_REPORT_READY -> recipient.weeklyReceive();
        };
    if (!receive) {
      return new ActionRequests.TestPushResult(ActionRequests.PushResult.RECEIVE_OFF);
    }
    if (recipient.accountHint() == null || devices.devicesOf(userId).isEmpty()) {
      return new ActionRequests.TestPushResult(ActionRequests.PushResult.NO_DEVICE);
    }
    String hint = recipient.accountHint();
    WeeklyReportPushMessage message = new WeeklyReportPushMessage(userId, hint, testWeek(userId));
    afterCommit(() -> weeklyPublisher.publish(message));
    log.info("운영자 테스트 알림 type={} recipient={}", type, PushIds.shortHash(userId));
    return new ActionRequests.TestPushResult(delivered(weeklyPublisher.delivers()));
  }

  /** 가장 최근 리포트의 주. 리포트가 없으면 유저 시간대(모르면 서울) 기준 지난주다. 앱이 그 주 상세를 연다. */
  private LocalDate testWeek(UUID userId) {
    LocalDate latest =
        jdbc.queryForObject(
            "SELECT max(week_start) FROM weekly_reports WHERE user_id = ?",
            LocalDate.class,
            userId);
    if (latest != null) {
      return latest;
    }
    return lastWeek(clock.instant(), zones.resolve(userId).orElse(DEFAULT_ZONE));
  }

  static LocalDate lastWeek(Instant now, ZoneId zone) {
    return now.atZone(zone)
        .toLocalDate()
        .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        .minusWeeks(1);
  }

  private Recipient recipient(UUID userId) {
    List<Recipient> found =
        jdbc.query(
            """
            SELECT u.account_hint, u.status, p.weekly_report_notification_receive AS weekly
            FROM users u LEFT JOIN user_profiles p ON p.user_id = u.id
            WHERE u.id = ?""",
            (rs, i) ->
                new Recipient(
                    rs.getString("account_hint"),
                    "ACTIVE".equals(rs.getString("status")),
                    // 프로필 행이 없으면 기본값(켜짐)이다.
                    rs.getObject("weekly") == null || rs.getBoolean("weekly")),
            userId);
    // AdminUserActionService.target이 먼저 잠그고 없으면 404로 끝내므로 비어 있지 않다.
    return found.getFirst();
  }

  private static void afterCommit(Runnable send) {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            try {
              send.run();
            } catch (RuntimeException e) {
              // push는 best-effort라 결과와 감사 기록은 그대로 둔다. 운영자 수동 경로라 자동 재시도는 하지 않고,
              // 주간 리포트도 notify_state가 이미 SENT라 정기 notifier가 다시 보내지 않는다. 운영자가 다시 누르면 된다.
              log.warn("운영자 알림 발송 실패, 운영자가 다시 보내야 한다 error={}", e.getClass().getSimpleName());
            }
          }
        });
  }

  private static ActionRequests.WeeklyReportResult weekly(
      ActionRequests.PushResult result, @Nullable LocalDate weekStart) {
    return new ActionRequests.WeeklyReportResult(result, weekStart);
  }

  private static ActionRequests.PushResult delivered(boolean delivers) {
    return delivers ? ActionRequests.PushResult.SENT : ActionRequests.PushResult.PUSH_DISABLED;
  }

  private static ActionRequests.PushResult notActive() {
    return ActionRequests.PushResult.NOT_ACTIVE;
  }

  private record Recipient(@Nullable String accountHint, boolean active, boolean weeklyReceive) {}
}
