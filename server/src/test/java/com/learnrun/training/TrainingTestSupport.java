package com.learnrun.training;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.learnrun.consent.*;
import com.learnrun.run.*;
import com.learnrun.shared.event.RunAreaApplied;
import com.learnrun.shared.event.RunSection;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.RunKind;
import com.learnrun.support.ApiIntegrationTest;
import com.learnrun.support.MutableClock;
import com.learnrun.support.TestAccount;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

@Import(TrainingTestSupport.Config.class)
abstract class TrainingTestSupport extends ApiIntegrationTest {
  @ServiceConnection
  static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16");

  static {
    postgres.start();
  }

  static final Instant NOW = Instant.parse("2026-11-02T00:00:00Z");
  static final Instant STARTED_AT = RunSamples.STARTED_AT.plus(Duration.ofDays(14));
  static final Instant AGREED = STARTED_AT.minusSeconds(86400);
  @Autowired MutableClock clock;
  @Autowired ConsentService consents;
  @Autowired RunSyncService runSync;
  @Autowired TrainingCollectorWorker collector;
  @Autowired TrainingPurgeJob purge;
  @Autowired ApplicationEventPublisher events;
  @Autowired PlatformTransactionManager transactionManager;

  @BeforeEach
  void trainingSetup() {
    clearTraining();
    clock.setNow(NOW);
  }

  @AfterEach
  void trainingCleanup() {
    clearTraining();
    jdbc.execute("DELETE FROM users");
    jdbc.update(ConsentSamples.MIGRATION_SEEDS_ONLY);
  }

  private void clearTraining() {
    jdbc.execute("DELETE FROM training.training_records");
    jdbc.execute("DELETE FROM training_link.pseudonym_run_links");
    jdbc.execute("DELETE FROM training_link.pseudonym_links");
    jdbc.execute("DELETE FROM training_link.training_jobs");
  }

  RunStart start() {
    return RunSamples.start(STARTED_AT);
  }

  RunStart start(Instant at) {
    return RunSamples.start(at);
  }

  RunStart start(RunKind kind) {
    return postEffectiveFixture(RunSamples.start(kind), RunStart.class);
  }

  /** 1.6.0 여정 유지 달리기. 여정은 서버에 아직 없어도 받는다. */
  RunStart journeyStart(Instant at, JourneyKind kind, Axis axis, UUID journeyId) {
    var journey =
        RunSamples.journeyStart(RunKind.MAINTENANCE, kind, axis, journeyId, UUID.randomUUID());
    return start(at)
        .withAxis(journey.axis())
        .withTargetDistanceMeters(journey.targetDistanceMeters())
        .withLadderId(journey.ladderId())
        .withGoalSnapshot(journey.goalSnapshot())
        .withStageRuleVersion(journey.stageRuleVersion())
        .withJourneyId(journeyId)
        .withJourneyKind(kind);
  }

  Tracking tracking() {
    return postEffectiveFixture(RunSamples.tracking(), Tracking.class);
  }

  Report report() {
    return postEffectiveFixture(RunSamples.report(), Report.class);
  }

  /** 공통 표본의 모든 시각을 함께 옮겨 동의 문구 발효 뒤의 달리기를 만든다. */
  @SneakyThrows
  <T> T postEffectiveFixture(T sample, Class<T> type) {
    return objectMapper.treeToValue(shiftFixtureDates(objectMapper.valueToTree(sample)), type);
  }

  private JsonNode shiftFixtureDates(JsonNode node) {
    if (node instanceof ObjectNode object) {
      object
          .properties()
          .forEach(field -> object.set(field.getKey(), shiftFixtureDates(field.getValue())));
    } else if (node instanceof ArrayNode array) {
      for (int i = 0; i < array.size(); i++) array.set(i, shiftFixtureDates(array.get(i)));
    } else if (node.isTextual()) {
      String value = node.asText();
      if (value.matches("\\d{4}-\\d{2}-\\d{2}T.*")) {
        return TextNode.valueOf(Instant.parse(value).plus(Duration.ofDays(14)).toString());
      }
      if (value.matches("\\d{4}-\\d{2}-\\d{2}")) {
        return TextNode.valueOf(java.time.LocalDate.parse(value).plusDays(14).toString());
      }
    }
    return node;
  }

  UUID consent(TestAccount account) {
    return consents
        .record(
            account.userId(),
            new ConsentCreate(UUID.randomUUID(), ConsentKind.TRAINING, "1.0.0", AGREED))
        .id();
  }

  @SneakyThrows
  UUID run(TestAccount account, RunStart start) {
    UUID id = UUID.randomUUID();
    sync(account, id, "start", start, 0);
    return id;
  }

  @SneakyThrows
  void sync(TestAccount account, UUID runId, String section, Object payload, long revision) {
    var item = RunSamples.item(objectMapper, runId, section, payload, revision);
    var batch = objectMapper.treeToValue(RunSamples.batch(objectMapper, item), RunBatch.class);
    assertEquals(
        BatchItemStatus.APPLIED,
        runSync.sync(account.userId(), batch, "training-test").results().getFirst().status());
  }

  void event(TestAccount account, UUID runId, RunSection section, long revision) {
    tx().executeWithoutResult(
            status ->
                events.publishEvent(
                    new RunAreaApplied(this, account.userId(), runId, section, revision)));
  }

  TransactionTemplate tx() {
    return new TransactionTemplate(transactionManager);
  }

  int count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
  }

  @SneakyThrows
  JsonNode record(UUID runId) {
    String json =
        jdbc.queryForObject(
            """
            SELECT row_to_json(t)::text FROM training.training_records t
            JOIN training_link.pseudonym_run_links p USING (source_ref_key) WHERE p.run_id = ?
            """,
            String.class,
            runId);
    return objectMapper.readTree(json);
  }

  void newDocument(Instant at) {
    jdbc.update(
        "INSERT INTO consent_documents (kind, text_version, effective_at, required_for_signup,"
            + " body) VALUES ('TRAINING', '1.1.0', ?, false, '새 학습 동의')",
        at.atOffset(ZoneOffset.UTC));
  }

  @TestConfiguration
  static class Config {
    @Bean
    @Primary
    MutableClock trainingClock() {
      return new MutableClock(NOW);
    }
  }
}
