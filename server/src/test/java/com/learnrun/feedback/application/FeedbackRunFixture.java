package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.consent.ConsentKind;
import com.learnrun.run.BatchItemResult;
import com.learnrun.run.BatchItemStatus;
import com.learnrun.run.RunBatch;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;

/** 피드백 테스트가 쓰는 동의 행과 001 동기화로 반영한 run. report까지 반영되면 요청 행이 생긴다. */
public final class FeedbackRunFixture {
  public static final Instant AGREED_AT = Instant.parse("2026-10-20T00:00:00Z");
  // 동의 문서 seed 발효(2026-10-19) 뒤, 실제 현재 시각보다 앞. 테스트 토큰이 실제 시각으로 발급되므로 시계를 고정하지 않는다.
  public static final Instant STARTED_AT = Instant.parse("2026-10-21T22:00:00Z");

  private final RunSyncService runSync;
  private final ObjectMapper objectMapper;
  private final JdbcTemplate jdbc;

  public FeedbackRunFixture(RunSyncService runSync, ObjectMapper objectMapper, JdbcTemplate jdbc) {
    this.runSync = runSync;
    this.objectMapper = objectMapper;
    this.jdbc = jdbc;
  }

  public UUID syncRun(TestAccount account, @Nullable UUID consent, Instant startedAt) {
    UUID runId = UUID.randomUUID();
    sync(
        account,
        item(runId, "start", RunSamples.start(startedAt, consent, null), 0),
        item(runId, "tracking", RunSamples.tracking(startedAt.plusSeconds(1800), true), 0),
        item(runId, "report", RunSamples.report(), 0));
    return runId;
  }

  public UUID consent(TestAccount account) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO consent_records
            (id, user_id, kind, text_version, agreed_at, withdrawn_at, withdrawal_observed_at, server_received_at)
        VALUES (?, ?, ?, '1.1.0', ?, NULL, NULL, ?)""",
        id,
        account.userId(),
        ConsentKind.AI_FEEDBACK.name(),
        AGREED_AT.atOffset(ZoneOffset.UTC),
        AGREED_AT.atOffset(ZoneOffset.UTC));
    return id;
  }

  public ObjectNode item(UUID runId, String section, Object payload, long baseRevision) {
    return RunSamples.item(objectMapper, runId, section, payload, baseRevision);
  }

  public List<BatchItemResult> sync(TestAccount account, ObjectNode... items) {
    RunBatch body;
    try {
      body = objectMapper.treeToValue(RunSamples.batch(objectMapper, items), RunBatch.class);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
    List<BatchItemResult> results = runSync.sync(account.userId(), body, "test").results();
    // 표본이 001 검사에서 거절되면 피드백 흐름이 아니라 표본이 틀린 것이다.
    for (BatchItemResult result : results) {
      assertEquals(BatchItemStatus.APPLIED, result.status(), result.toString());
    }
    return results;
  }
}
