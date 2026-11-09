package com.learnrun.training;

import com.learnrun.run.RunEntity;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class PseudonymLinkRepository {
  private final JdbcTemplate jdbc;

  Map<String, Object> getOrCreate(UUID userId, UUID consentId, Instant now) {
    jdbc.update(
        """
        INSERT INTO training_link.pseudonym_links (id, user_id, training_consent_id, pseudonym_key, created_at)
        VALUES (?, ?, ?, ?, ?) ON CONFLICT (training_consent_id) DO NOTHING
        """,
        UUID.randomUUID(),
        userId,
        consentId,
        UUID.randomUUID(),
        now.atOffset(ZoneOffset.UTC));
    return jdbc.queryForMap(
        "SELECT * FROM training_link.pseudonym_links WHERE training_consent_id = ?", consentId);
  }

  List<Map<String, Object>> runLink(UUID runId) {
    return jdbc.queryForList(
        "SELECT * FROM training_link.pseudonym_run_links WHERE run_id = ?", runId);
  }

  UUID createRunLink(RunEntity run, UUID linkId) {
    UUID sourceRef = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO training_link.pseudonym_run_links
        (run_id, pseudonym_link_id, source_ref_key, run_started_at)
        VALUES (?, ?, ?, ?)
        """,
        run.getId(),
        linkId,
        sourceRef,
        run.getStartedAt().atOffset(ZoneOffset.UTC));
    return sourceRef;
  }

  /** 같은 가명 링크 안 같은 여정의 여정 구분 키. 없으면 무작위 UUID로 만든다. 원본 journeyId와 계산 관계가 없고 대응은 이 표에만 남는다. */
  UUID journeyRefKey(UUID linkId, UUID journeyId, Instant now) {
    jdbc.update(
        """
        INSERT INTO training_link.pseudonym_journey_links
        (pseudonym_link_id, journey_id, journey_ref_key, created_at)
        VALUES (?, ?, ?, ?) ON CONFLICT (pseudonym_link_id, journey_id) DO NOTHING
        """,
        linkId,
        journeyId,
        UUID.randomUUID(),
        now.atOffset(ZoneOffset.UTC));
    return jdbc.queryForObject(
        """
        SELECT journey_ref_key FROM training_link.pseudonym_journey_links
        WHERE pseudonym_link_id = ? AND journey_id = ?
        """,
        UUID.class,
        linkId,
        journeyId);
  }

  void revisions(RunEntity run) {
    jdbc.update(
        """
        UPDATE training_link.pseudonym_run_links SET start_revision = ?, tracking_revision = ?,
        report_revision = ?, judgement_revision = ? WHERE run_id = ?
        """,
        run.getStartRevision(),
        run.getTrackingRevision(),
        run.getReportRevision(),
        run.getJudgementRevision(),
        run.getId());
  }
}
