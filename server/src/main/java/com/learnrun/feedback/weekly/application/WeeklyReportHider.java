package com.learnrun.feedback.weekly.application;

import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.sync.ChangeLogService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 운영자 감춤(018 FR-033, data-model 2절). AI 글만 비우고 {@code ai_status=HIDDEN}으로 바꾼다. 수치 요약·짚어보기 카드는 그대로
 * 두고, 앱이 증분 조회로 받도록 {@code revision}과 {@code change_seq}를 올린다. 한 번 감추면 되돌리지 않고 다시 만들지도 않는다.
 */
@Component
@RequiredArgsConstructor
public class WeeklyReportHider {
  private final JdbcTemplate jdbc;
  private final ChangeLogService changeLog;

  /** 생성된 AI 글을 감춘다. 이미 감췄으면 바꾸지 않는다. 그 밖의 상태면 409 {@code NOT_GENERATED}. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void hide(UUID userId, LocalDate weekStart, Instant now) {
    changeLog.lockAccount(userId);
    long next =
        Objects.requireNonNull(
            jdbc.queryForObject(
                "SELECT COALESCE(MAX(change_seq), 0) + 1 FROM weekly_reports WHERE user_id = ?",
                Long.class,
                userId));
    int changed =
        jdbc.update(
            """
            UPDATE weekly_reports
            SET ai_status = 'HIDDEN', ai_sections = NULL, hidden_at = ?, revision = revision + 1,
                change_seq = ?, updated_at = ?
            WHERE user_id = ? AND week_start = ? AND ai_status = 'GENERATED'""",
            now.atOffset(ZoneOffset.UTC),
            next,
            now.atOffset(ZoneOffset.UTC),
            userId,
            weekStart);
    if (changed > 0) {
      return;
    }
    List<String> states =
        jdbc.queryForList(
            "SELECT ai_status FROM weekly_reports WHERE user_id = ? AND week_start = ?",
            String.class,
            userId,
            weekStart);
    if (!states.equals(List.of(WeeklyAiStatus.HIDDEN.name()))) {
      throw new ApiException(HttpStatus.CONFLICT, "NOT_GENERATED", "생성된 AI 글만 감출 수 있어요.");
    }
  }
}
