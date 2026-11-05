package com.learnrun.feedback.weekly.notify;

import com.learnrun.feedback.weekly.WeeklyReportProperties;
import com.learnrun.feedback.weekly.application.WeeklyNotifyState;
import com.learnrun.friends.push.PushDeviceService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 주간 리포트 알림(FR-030·FR-031, research R12). notify-tick(5분)마다 {@code notify_state='WAITING'}인 리포트를
 * 보고, 행의 zone 기준으로 처음 만든 날 {@code notify-at}(09:00) 전에 만들었으면 그 시각부터, 뒤에 만들었으면 바로 보낸다. 그날 {@code
 * notify-until}(21:00)이 지났으면 보내지 않고 {@code SKIPPED_LATE}로 둔다.
 *
 * <p>보낼 차례가 된 행만 잠그고 그때 토글({@code weekly_report_notification_receive})과 기기를 본다. 상태를 바꾼 트랜잭션이 커밋된
 * 뒤에만 publisher를 부르므로 notifier가 겹쳐 돌거나 두 번 돌아도 한 주에 한 번이다. 다시 만들기는 {@code notify_state}를 건드리지 않으므로
 * 다시 보내지 않는다. AI 글 상태와 관계없이 리포트가 있으면 보낸다.
 */
@Slf4j
@Component
public class WeeklyReportNotifier {
  /** 한 tick에 보는 최대 행 수. 나머지는 다음 tick에 본다. */
  static final int BATCH = 500;

  private final WeeklyReportProperties properties;
  private final JdbcTemplate jdbc;
  private final TransactionTemplate transaction;
  private final PushDeviceService devices;
  private final WeeklyReportPushPublisher publisher;
  private final Clock clock;

  public WeeklyReportNotifier(
      WeeklyReportProperties properties,
      JdbcTemplate jdbc,
      TransactionTemplate transaction,
      PushDeviceService devices,
      WeeklyReportPushPublisher publisher,
      Clock clock) {
    this.properties = properties;
    this.jdbc = jdbc;
    this.transaction = transaction;
    this.devices = devices;
    this.publisher = publisher;
    this.clock = clock;
  }

  @Scheduled(fixedDelayString = "${learnrun.feedback.weekly.notify-tick:5m}")
  public void tick() {
    if (properties.enabled()) {
      runTick(clock.instant());
    }
  }

  /**
   * 대기 중인 리포트마다 보낼지 정한다. 한 행이 실패해도 다음 행은 처리한다.
   *
   * @return 보낸 알림 수
   */
  public int runTick(Instant now) {
    List<Waiting> waiting =
        jdbc.query(
            """
            SELECT user_id, week_start FROM weekly_reports
            WHERE notify_state = 'WAITING'
            ORDER BY first_generated_at, user_id
            LIMIT ?""",
            (rs, rowNum) ->
                new Waiting(
                    rs.getObject("user_id", UUID.class),
                    rs.getObject("week_start", LocalDate.class)),
            BATCH);
    int sent = 0;
    for (Waiting report : waiting) {
      try {
        Optional<WeeklyReportPushMessage> message =
            transaction.execute(status -> decide(report, now));
        if (message != null && message.isPresent()) {
          publisher.publish(message.get());
          sent++;
        }
      } catch (RuntimeException e) {
        log.warn("주간 리포트 알림 판정 실패: {}", e.getClass().getSimpleName());
      }
    }
    return sent;
  }

  /** 행을 잠그고 상태를 정한다. 보낼 때만 메시지를 돌려준다. 아직 보낼 시각이 아니면 아무것도 바꾸지 않는다. */
  private Optional<WeeklyReportPushMessage> decide(Waiting report, Instant now) {
    List<Candidate> rows =
        jdbc.query(
            """
            SELECT r.zone_id, r.first_generated_at, u.account_hint, u.status,
                   p.weekly_report_notification_receive AS receive
            FROM weekly_reports r
            JOIN users u ON u.id = r.user_id
            LEFT JOIN user_profiles p ON p.user_id = r.user_id
            WHERE r.user_id = ? AND r.week_start = ? AND r.notify_state = 'WAITING'
            FOR UPDATE OF r SKIP LOCKED""",
            (rs, rowNum) ->
                new Candidate(
                    ZoneId.of(rs.getString("zone_id")),
                    rs.getTimestamp("first_generated_at").toInstant(),
                    rs.getString("account_hint"),
                    "ACTIVE".equals(rs.getString("status")),
                    // 프로필 행이 없으면 기본값(켜짐)이다.
                    rs.getObject("receive") == null || rs.getBoolean("receive")),
            report.userId(),
            report.weekStart());
    if (rows.isEmpty()) {
      return Optional.empty();
    }
    Candidate row = rows.get(0);
    ZonedDateTime created = row.firstGeneratedAt().atZone(row.zone());
    Instant opensAt =
        created.toLocalDate().atTime(properties.notifyAt()).atZone(row.zone()).toInstant();
    Instant closesAt =
        created.toLocalDate().atTime(properties.notifyUntil()).atZone(row.zone()).toInstant();
    Instant sendAt = row.firstGeneratedAt().isBefore(opensAt) ? opensAt : row.firstGeneratedAt();
    if (now.isBefore(sendAt)) {
      return Optional.empty();
    }
    if (!now.isBefore(closesAt)) {
      mark(report, WeeklyNotifyState.SKIPPED_LATE, null);
      return Optional.empty();
    }
    if (!row.receive() || !row.active()) {
      mark(report, WeeklyNotifyState.SKIPPED_OFF, null);
      return Optional.empty();
    }
    if (row.accountHint() == null || devices.devicesOf(report.userId()).isEmpty()) {
      mark(report, WeeklyNotifyState.SKIPPED_NO_DEVICE, null);
      return Optional.empty();
    }
    mark(report, WeeklyNotifyState.SENT, now);
    return Optional.of(
        new WeeklyReportPushMessage(report.userId(), row.accountHint(), report.weekStart()));
  }

  // 알림 상태는 앱에 내려가지 않는 값이라 revision·change_seq를 올리지 않는다.
  private void mark(Waiting report, WeeklyNotifyState state, @Nullable Instant notifiedAt) {
    jdbc.update(
        """
        UPDATE weekly_reports SET notify_state = ?, notified_at = ?
        WHERE user_id = ? AND week_start = ? AND notify_state = 'WAITING'""",
        state.name(),
        notifiedAt == null ? null : notifiedAt.atOffset(ZoneOffset.UTC),
        report.userId(),
        report.weekStart());
    log.info("주간 리포트 알림 {} weekStart={}", state, report.weekStart());
  }

  private record Waiting(UUID userId, LocalDate weekStart) {}

  private record Candidate(
      ZoneId zone, Instant firstGeneratedAt, String accountHint, boolean active, boolean receive) {}
}
