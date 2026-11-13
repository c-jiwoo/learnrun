package com.learnrun.engagement.xp;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.engagement.xp.XpAwardEntity.XpLine;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 서버 XP 확정(research R1, T022). run 판정·측정 결과가 커밋된 뒤 같은 규칙({@link XpRuleTable})으로 runId당 한 행을 만든다.
 * {@code (user_id, run_id)} unique라 몇 번 불려도 한 번만 생기고(FR-004), 확정 뒤 바꾸지 않는다. run을 지워도 남는다(FR-003).
 */
@Service
public class XpAwardService {
  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;
  private final Clock clock;
  private final XpRuleTable rules = XpRuleTable.fromClasspath();

  public XpAwardService(JdbcTemplate jdbc, ObjectMapper objectMapper, Clock clock) {
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
    this.clock = clock;
  }

  /** run·측정이 서버에 다 있으면 적립한다. 판정 전이거나 미완료면 아무것도 하지 않는다. 새 행을 만들었으면 true. */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public boolean awardForRun(UUID userId, UUID runId) {
    List<Map<String, Object>> rows =
        jdbc.queryForList(
            """
            SELECT r.kind, r.completed, r.judgement_status, r.belonging_week, r.local_date,
                   coalesce((r.judgement ->> 'promotionApplied')::boolean, false) AS promotion_applied,
                   m.end_reason
            FROM runs r LEFT JOIN measurement_results m ON m.run_id = r.id AND m.user_id = r.user_id
            WHERE r.id = ? AND r.user_id = ?""",
            runId,
            userId);
    if (rows.isEmpty()) return false;
    Map<String, Object> row = rows.get(0);
    Optional<List<XpLine>> lines =
        rules.award(
            new XpRuleTable.Input(
                (String) row.get("kind"),
                (Boolean) row.get("completed"),
                (String) row.get("judgement_status"),
                Boolean.TRUE.equals(row.get("promotion_applied")),
                (String) row.get("end_reason")));
    if (lines.isEmpty()) return false;
    // 측정 XP는 하루(run 시작 지역 날짜) 1회다. 무효 측정을 반복해 XP를 쌓지 못하게 한다. 앱 XpAwardWriter와 같은
    // 규칙이다(S15P31E104-580).
    // 같은 날 두 측정이 동시에 들어와도 하나만 받게, 확인과 적립을 사용자·날짜 단위 잠금 안에서 한다(트랜잭션이 끝나면 풀린다).
    if ("ASSESSMENT".equals(row.get("kind"))) {
      long lockKey = (userId + "|xp-assessment|" + row.get("local_date")).hashCode();
      jdbc.queryForObject(
          "SELECT 1 FROM (SELECT pg_advisory_xact_lock(?)) AS locked", Integer.class, lockKey);
      if (hasAssessmentAwardOn(userId, runId)) return false;
    }
    Instant now = clock.instant();
    int amount = lines.get().stream().mapToInt(XpLine::amount).sum();
    return jdbc.update(
            """
            INSERT INTO xp_awards (id, user_id, run_id, run_kind, lines, amount, belonging_week, rule_version,
                                   earned_at, revision, updated_at)
            VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, 0, ?)
            ON CONFLICT (user_id, run_id) DO NOTHING""",
            UUID.randomUUID(),
            userId,
            runId,
            row.get("kind"),
            json(lines.get()),
            amount,
            (Date) row.get("belonging_week"),
            rules.version(),
            Timestamp.from(now),
            Timestamp.from(now))
        == 1;
  }

  /**
   * 커밋 뒤 트리거가 빠졌을 때를 메운다. 아직 행이 없는 완료 run·측정 run에 {@link #awardForRun}을 다시 부른다. 조회 앞에서 부르며 이미 있는 행은
   * 건드리지 않는다.
   */
  public void reconcile(UUID userId) {
    List<UUID> candidates =
        jdbc.queryForList(
            """
            SELECT r.id FROM runs r
            WHERE r.user_id = ?
              AND NOT EXISTS (SELECT 1 FROM xp_awards x WHERE x.user_id = r.user_id AND x.run_id = r.id)
              AND ((r.kind <> 'ASSESSMENT' AND r.completed IS TRUE AND r.judgement_status <> 'PENDING')
                   OR (r.kind = 'ASSESSMENT'
                       AND EXISTS (SELECT 1 FROM measurement_results m WHERE m.run_id = r.id AND m.user_id = r.user_id)
                       -- 같은 날 다른 측정이 이미 받았으면 하루 1회 규칙으로 막힌 run이라 조회마다 다시 시도하지 않는다.
                       AND NOT EXISTS (
                         SELECT 1 FROM xp_awards a JOIN runs o ON o.id = a.run_id AND o.user_id = a.user_id
                         WHERE a.user_id = r.user_id AND a.run_kind = 'ASSESSMENT' AND a.amount > 0
                           AND o.local_date = r.local_date)))""",
            UUID.class,
            userId);
    candidates.forEach(runId -> awardForRun(userId, runId));
  }

  public String ruleVersion() {
    return rules.version();
  }

  /** 이 측정 run과 같은 날(runs.local_date)에 다른 측정이 이미 측정 XP를 받았는지. */
  private boolean hasAssessmentAwardOn(UUID userId, UUID runId) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            """
            SELECT EXISTS (
              SELECT 1 FROM xp_awards a
              JOIN runs other ON other.id = a.run_id AND other.user_id = a.user_id
              JOIN runs this_run ON this_run.id = ? AND this_run.user_id = ?
              WHERE a.user_id = ? AND a.run_kind = 'ASSESSMENT' AND a.amount > 0
                AND a.run_id <> this_run.id AND other.local_date = this_run.local_date)""",
            Boolean.class,
            runId,
            userId,
            userId));
  }

  private String json(List<XpLine> lines) {
    try {
      return objectMapper.writeValueAsString(lines);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }
}
