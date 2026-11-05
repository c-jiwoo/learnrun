package com.learnrun.feedback.weekly.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.sync.ChangeLogService;
import com.learnrun.shared.sync.MutationLedger;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code PUT /me/weekly-reports/{weekStart}/read}(018 openapi). 처음 받은 {@code readAt}만 남기고 덮어쓰지 않는다.
 * 001 mutation ledger로 같은 {@code mutationId}는 원래 응답을 돌려준다. 리포트가 없으면 404이고 앱 outbox는 그 행을 지운다.
 */
@Service
@RequiredArgsConstructor
public class WeeklyReportReadService {
  private final JdbcTemplate jdbc;
  private final MutationLedger ledger;
  private final ChangeLogService changeLog;
  private final WeeklyReportQueryService queries;
  private final Clock clock;

  @Transactional
  public WeeklyReportView markRead(UUID userId, LocalDate weekStart, ReadPut input) {
    if (input.mutationId() == null || input.readAt() == null) {
      throw new ValidationException("mutationId와 readAt이 필요해요.");
    }
    return ledger
        .execute(
            userId,
            input.mutationId(),
            "weekly-report/read/" + weekStart,
            input,
            WeeklyReportView.class,
            () -> apply(userId, weekStart, input.readAt()))
        .response();
  }

  // 이미 읽은 리포트는 바꾸지 않아 revision·증분 순번도 그대로다.
  private WeeklyReportView apply(UUID userId, LocalDate weekStart, Instant readAt) {
    changeLog.lockAccount(userId);
    long next =
        Objects.requireNonNull(
            jdbc.queryForObject(
                "SELECT COALESCE(MAX(change_seq), 0) + 1 FROM weekly_reports WHERE user_id = ?",
                Long.class,
                userId));
    jdbc.update(
        """
        UPDATE weekly_reports
        SET read_at = ?, revision = revision + 1, change_seq = ?, updated_at = ?
        WHERE user_id = ? AND week_start = ? AND read_at IS NULL""",
        readAt.atOffset(ZoneOffset.UTC),
        next,
        clock.instant().atOffset(ZoneOffset.UTC),
        userId,
        weekStart);
    return queries.get(userId, weekStart);
  }

  public record ReadPut(
      @JsonProperty(required = true) UUID mutationId,
      @JsonProperty(required = true) Instant readAt) {}
}
