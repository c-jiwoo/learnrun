package com.learnrun.feedback.weekly.notify;

import com.learnrun.feedback.weekly.WeeklyClockConfig;
import com.learnrun.feedback.weekly.WeeklyReportProperties;
import com.learnrun.feedback.weekly.application.WeeklyNotifyState;
import com.learnrun.friends.push.PushDeviceService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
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
  /** 한 번에 읽는 행 수. 한 tick 안에서 다음 쪽을 이어 읽어 대기 행을 끝까지 본다. */
  static final int PAGE = 500;

  /**
   * 판정이 이 횟수만큼 잇달아 실패한 행(잘못된 zone_id 등)은 {@code SKIPPED_LATE}로 끝낸다. 보낼 시각을 정하지 못한 채 다음 tick에도 계속 남지
   * 않게 하려는 것이다. 횟수는 메모리에만 두므로 서버를 다시 띄우면 처음부터 센다.
   */
  static final int MAX_FAILURES = 3;

  private final WeeklyReportProperties properties;
  private final JdbcTemplate jdbc;
  private final TransactionTemplate transaction;
  private final PushDeviceService devices;
  private final WeeklyReportPushPublisher publisher;
  private final Clock clock;
  private final int pageSize;
  private final Map<Waiting, Integer> failures = new ConcurrentHashMap<>();

  @Autowired
  public WeeklyReportNotifier(
      WeeklyReportProperties properties,
      JdbcTemplate jdbc,
      TransactionTemplate transaction,
      PushDeviceService devices,
      WeeklyReportPushPublisher publisher,
      @Qualifier(WeeklyClockConfig.WEEKLY_CLOCK) Clock clock) {
    this.properties = properties;
    this.jdbc = jdbc;
    this.transaction = transaction;
    this.devices = devices;
    this.publisher = publisher;
    this.clock = clock;
    this.pageSize = PAGE;
  }

  /** 쪽 넘김을 작은 크기로 확인하는 테스트용. */
  WeeklyReportNotifier(
      WeeklyReportProperties properties,
      JdbcTemplate jdbc,
      TransactionTemplate transaction,
      PushDeviceService devices,
      WeeklyReportPushPublisher publisher,
      Clock clock,
      int pageSize) {
    this.properties = properties;
    this.jdbc = jdbc;
    this.transaction = transaction;
    this.devices = devices;
    this.publisher = publisher;
    this.clock = clock;
    this.pageSize = pageSize;
  }

  @Scheduled(fixedDelayString = "${learnrun.feedback.weekly.notify-tick:5m}")
  public void tick() {
    if (properties.enabled()) {
      runTick(clock.instant());
    }
  }

  /**
   * 대기 중인 리포트마다 보낼지 정한다. 아직 보낼 시각이 아닌 행이 앞을 차지해도 뒤 행을 놓치지 않게 {@code (first_generated_at, user_id,
   * week_start)} 순서로 쪽을 넘기며 끝까지 본다. 한 행이 실패해도 다음 행은 처리한다.
   *
   * @return 보낸 알림 수
   */
  public int runTick(Instant now) {
    int sent = 0;
    Cursor after = null;
    while (true) {
      List<Waiting> page = page(after);
      for (Waiting report : page) {
        if (handle(report, now)) {
          sent++;
        }
      }
      if (page.size() < pageSize) {
        return sent;
      }
      Waiting last = page.get(page.size() - 1);
      after = new Cursor(last.firstGeneratedAt(), last.userId(), last.weekStart());
    }
  }

  private List<Waiting> page(@Nullable Cursor after) {
    RowMapper<Waiting> mapper =
        (rs, rowNum) ->
            new Waiting(
                rs.getObject("user_id", UUID.class),
                rs.getObject("week_start", LocalDate.class),
                rs.getObject("first_generated_at", OffsetDateTime.class).toInstant());
    if (after == null) {
      return jdbc.query(
          """
          SELECT user_id, week_start, first_generated_at FROM weekly_reports
          WHERE notify_state = 'WAITING'
          ORDER BY first_generated_at, user_id, week_start
          LIMIT ?""",
          mapper,
          pageSize);
    }
    return jdbc.query(
        """
        SELECT user_id, week_start, first_generated_at FROM weekly_reports
        WHERE notify_state = 'WAITING' AND (first_generated_at, user_id, week_start) > (?, ?, ?)
        ORDER BY first_generated_at, user_id, week_start
        LIMIT ?""",
        mapper,
        after.firstGeneratedAt().atOffset(ZoneOffset.UTC),
        after.userId(),
        after.weekStart(),
        pageSize);
  }

  /** 한 행을 판정하고 보냈으면 true. 판정이 {@link #MAX_FAILURES}번 잇달아 실패하면 그 행을 끝낸다. */
  private boolean handle(Waiting report, Instant now) {
    Optional<WeeklyReportPushMessage> message;
    try {
      message = transaction.execute(status -> decide(report, now));
      failures.remove(report);
    } catch (RuntimeException e) {
      int count = failures.merge(report, 1, Integer::sum);
      log.warn(
          "주간 리포트 알림 판정 실패 weekStart={} count={} error={}",
          report.weekStart(),
          count,
          e.getClass().getSimpleName());
      if (count >= MAX_FAILURES) {
        giveUp(report);
      }
      return false;
    }
    if (message == null || message.isEmpty()) {
      return false;
    }
    try {
      publisher.publish(message.get());
    } catch (RuntimeException e) {
      // 상태는 이미 SENT로 커밋됐다. push는 best-effort라 다시 보내지 않는다.
      log.warn("주간 리포트 알림 발송 실패 error={}", e.getClass().getSimpleName());
    }
    return true;
  }

  private void giveUp(Waiting report) {
    try {
      transaction.executeWithoutResult(
          status -> mark(report, WeeklyNotifyState.SKIPPED_LATE, null, "판정 실패"));
      failures.remove(report);
    } catch (RuntimeException e) {
      log.warn("주간 리포트 알림 종결 실패 error={}", e.getClass().getSimpleName());
    }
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
      mark(report, WeeklyNotifyState.SKIPPED_LATE, null, "시각 지남");
      return Optional.empty();
    }
    if (!row.receive() || !row.active()) {
      mark(report, WeeklyNotifyState.SKIPPED_OFF, null, "꺼짐");
      return Optional.empty();
    }
    if (row.accountHint() == null || devices.devicesOf(report.userId()).isEmpty()) {
      mark(report, WeeklyNotifyState.SKIPPED_NO_DEVICE, null, "기기 없음");
      return Optional.empty();
    }
    mark(report, WeeklyNotifyState.SENT, now, "발송");
    return Optional.of(
        new WeeklyReportPushMessage(report.userId(), row.accountHint(), report.weekStart()));
  }

  /** 운영자 즉시 발송({@link #sendNow}) 판정. {@link #READY}만 메시지가 있다. */
  public enum ImmediateResult {
    READY,
    NO_REPORT,
    NOT_ACTIVE,
    RECEIVE_OFF,
    NO_DEVICE
  }

  /** 즉시 발송 판정과 보낼 메시지. */
  public record Immediate(ImmediateResult result, @Nullable WeeklyReportPushMessage message) {}

  /**
   * 운영자가 이 리포트 알림을 바로 보낸다(019 FR-026, research R17). notify-at·notify-until 시간대 검사는 건너뛰지만 수신 토글·계정
   * 상태·기기는 {@link #decide}와 똑같이 본다. 호출한 쪽 트랜잭션 안에서 행을 잠그고, 보낼 수 있으면 지금 상태와 관계없이 {@code SENT}로 바꿔
   * notifier가 같은 주를 다시 보내지 않게 한다. 보낼 수 없으면 상태를 건드리지 않아 원래 흐름(09:00 발송)은 그대로다.
   *
   * <p>publisher는 부르지 않는다. 호출한 쪽이 트랜잭션이 커밋된 뒤 {@link Immediate#message()}를 보낸다.
   */
  public Immediate sendNow(UUID userId, LocalDate weekStart, Instant now) {
    List<Target> rows =
        jdbc.query(
            """
            SELECT u.account_hint, u.status, p.weekly_report_notification_receive AS receive
            FROM weekly_reports r
            JOIN users u ON u.id = r.user_id
            LEFT JOIN user_profiles p ON p.user_id = r.user_id
            WHERE r.user_id = ? AND r.week_start = ?
            FOR UPDATE OF r""",
            (rs, rowNum) ->
                new Target(
                    rs.getString("account_hint"),
                    "ACTIVE".equals(rs.getString("status")),
                    rs.getObject("receive") == null || rs.getBoolean("receive")),
            userId,
            weekStart);
    if (rows.isEmpty()) {
      return new Immediate(ImmediateResult.NO_REPORT, null);
    }
    Target row = rows.get(0);
    if (!row.active()) {
      return new Immediate(ImmediateResult.NOT_ACTIVE, null);
    }
    if (!row.receive()) {
      return new Immediate(ImmediateResult.RECEIVE_OFF, null);
    }
    if (row.accountHint() == null || devices.devicesOf(userId).isEmpty()) {
      return new Immediate(ImmediateResult.NO_DEVICE, null);
    }
    jdbc.update(
        """
        UPDATE weekly_reports SET notify_state = ?, notified_at = ?
        WHERE user_id = ? AND week_start = ?""",
        WeeklyNotifyState.SENT.name(),
        now.atOffset(ZoneOffset.UTC),
        userId,
        weekStart);
    log.info("주간 리포트 알림 SENT(운영자) weekStart={}", weekStart);
    return new Immediate(
        ImmediateResult.READY, new WeeklyReportPushMessage(userId, row.accountHint(), weekStart));
  }

  // 알림 상태는 앱에 내려가지 않는 값이라 revision·change_seq를 올리지 않는다.
  private void mark(
      Waiting report, WeeklyNotifyState state, @Nullable Instant notifiedAt, String reason) {
    jdbc.update(
        """
        UPDATE weekly_reports SET notify_state = ?, notified_at = ?
        WHERE user_id = ? AND week_start = ? AND notify_state = 'WAITING'""",
        state.name(),
        notifiedAt == null ? null : notifiedAt.atOffset(ZoneOffset.UTC),
        report.userId(),
        report.weekStart());
    log.info("주간 리포트 알림 {}({}) weekStart={}", state, reason, report.weekStart());
  }

  // 실패 횟수 map의 key라 같은 행이면 같아야 한다. 정렬 값(first_generated_at)은 바뀌지 않는다.
  private record Waiting(UUID userId, LocalDate weekStart, Instant firstGeneratedAt) {}

  private record Cursor(Instant firstGeneratedAt, UUID userId, LocalDate weekStart) {}

  private record Target(@Nullable String accountHint, boolean active, boolean receive) {}

  private record Candidate(
      ZoneId zone, Instant firstGeneratedAt, String accountHint, boolean active, boolean receive) {}
}
