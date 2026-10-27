package com.learnrun.training;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class TrainingJobRepository {
  private final JdbcTemplate jdbc;

  void enqueue(UUID userId, UUID runId, Instant now) {
    jdbc.update(
        """
        INSERT INTO training_link.training_jobs (id, user_id, run_id, enqueued_at)
        VALUES (?, ?, ?, ?) ON CONFLICT (run_id) DO UPDATE SET enqueued_at = EXCLUDED.enqueued_at
        """,
        UUID.randomUUID(),
        userId,
        runId,
        now.atOffset(ZoneOffset.UTC));
  }

  List<Job> pending() {
    return jdbc.query(
        "SELECT id, user_id, run_id FROM training_link.training_jobs"
            + " ORDER BY attempts, enqueued_at, id LIMIT 100",
        (rs, n) ->
            new Job(
                rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class),
                rs.getObject(3, UUID.class)));
  }

  boolean lock(Job job) {
    return !jdbc.queryForList(
            "SELECT id FROM training_link.training_jobs WHERE id = ? FOR UPDATE", job.id())
        .isEmpty();
  }

  void complete(Job job) {
    jdbc.update("DELETE FROM training_link.training_jobs WHERE id = ?", job.id());
  }

  void failed(Job job) {
    // 예외 메시지에는 payload나 개인정보가 섞일 수 있다.
    jdbc.update(
        "UPDATE training_link.training_jobs SET attempts = attempts + 1, last_error ="
            + " 'COLLECTION_FAILED' WHERE id = ?",
        job.id());
  }

  record Job(UUID id, UUID userId, UUID runId) {}
}
