package com.learnrun.training;

import static org.junit.jupiter.api.Assertions.*;

import com.learnrun.consent.*;
import com.learnrun.run.*;
import com.learnrun.shared.event.RunAreaApplied;
import com.learnrun.shared.event.RunSection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;

class TrainingCollectionTest extends TrainingTestSupport {
  @Test
  void TR_CONSENTED_and_RESEND_SUPPLEMENT_useOneRecordAndOnlyChangedAreaTimestamp() {
    var account = createAccount();
    UUID consent = consent(account);
    UUID id = run(account, start().withTrainingConsentId(consent));
    // 실제 RunSyncService 커밋 이벤트가 수신됐다.
    assertEquals(1, count("training_link.training_jobs"));
    sync(account, id, "tracking", tracking(), 0);
    sync(account, id, "report", report().withPerceivedExertion(null), 0);
    assertEquals(1, count("training_link.training_jobs"));
    collector.run();
    var first = record(id);
    assertEquals(1, count("training.training_records"));
    assertTrue(first.path("outcome").path("judgementStatus").isNull());
    assertNotEquals(id.toString(), first.path("source_ref_key").asText());
    assertNotEquals(account.userId().toString(), first.path("pseudonym_key").asText());
    assertEquals(0, count("training_link.training_jobs"));

    clock.setNow(NOW.plusSeconds(60));
    sync(account, id, "report", report().withPerceivedExertion(4), 1);
    collector.run();
    var second = record(id);
    assertEquals(first.get("source_ref_key"), second.get("source_ref_key"));
    assertEquals(first.get("expires_at"), second.get("expires_at"));
    assertEquals(
        first.path("supplemented_at").get("start"), second.path("supplemented_at").get("start"));
    assertEquals(
        first.path("supplemented_at").get("tracking"),
        second.path("supplemented_at").get("tracking"));
    assertNotEquals(
        first.path("supplemented_at").get("report"), second.path("supplemented_at").get("report"));
    assertEquals(4, second.path("outcome").path("perceivedExertion").asInt());
    // 같은 run 식별자의 시작 조건 재전송은 원본과 학습용 행을 늘리지 않는다.
    sync(account, id, "start", start().withTrainingConsentId(consent), 0);
    assertEquals(0, count("training_link.training_jobs"));
    event(account, id, RunSection.REPORT, 2);
    collector.run();
    assertEquals(second, record(id));
  }

  @Test
  void TR_NOT_CONSENTED_and_BEFORE_CONSENT_leaveOriginalRunsButCollectNothing() {
    var account = createAccount();
    UUID ai =
        consents
            .record(
                account.userId(),
                new ConsentCreate(UUID.randomUUID(), ConsentKind.AI_FEEDBACK, "1.0.0", AGREED))
            .id();
    run(account, start().withAiConsentId(ai));
    UUID training = consent(account);
    run(account, start(AGREED.minusSeconds(60)).withTrainingConsentId(training));
    collector.run();
    assertEquals(0, count("training.training_records"));
    assertEquals(0, count("training_link.training_jobs"));
    assertEquals(2, count("runs"));
  }

  @Test
  void TR_RESEND_SUPPLEMENT_lateHeartRateDoesNotRestampUnchangedAreas() {
    var account = createAccount();
    UUID consent = consent(account);
    UUID id = run(account, start().withMode(RunMode.PHONE_WATCH).withTrainingConsentId(consent));
    sync(account, id, "tracking", tracking(), 0);
    collector.run();
    var before = record(id);
    clock.setNow(NOW.plusSeconds(60));
    var supplemented =
        tracking()
            .withHeartRateSamples(
                List.of(
                    new HeartRateSample(
                        0, STARTED_AT.plusSeconds(10), 150, true, HeartRateSource.WATCH_RETRY)));
    sync(account, id, "tracking", supplemented, 1);
    collector.run();
    var after = record(id);
    assertEquals(1, count("training.training_records"));
    assertEquals(before.get("expires_at"), after.get("expires_at"));
    assertEquals(
        before.path("supplemented_at").get("start"), after.path("supplemented_at").get("start"));
    assertFalse(after.path("supplemented_at").has("report"));
    assertEquals(150.0, after.path("outcome").path("heartRate").path("avg").asDouble());
    assertEquals(
        NOW.plusSeconds(60).toString(), after.path("supplemented_at").path("heartRate").asText());
    clock.setNow(NOW.plusSeconds(120));
    sync(account, id, "report", report(), 0);
    collector.run();
    assertEquals(
        after.path("supplemented_at").get("heartRate"),
        record(id).path("supplemented_at").get("heartRate"));
    assertEquals(
        after.path("supplemented_at").get("tracking"),
        record(id).path("supplemented_at").get("tracking"));
  }

  @Test
  void TR_VERSION_CHANGED_rejectsOldReferenceEvenAfterNewTextReconsent() {
    var account = createAccount();
    UUID v1 = consent(account);
    UUID id = run(account, start().withTrainingConsentId(v1));
    newDocument(STARTED_AT.plusSeconds(86400));
    collector.run();
    assertEquals(0, count("training.training_records"));
    UUID v2 =
        consents
            .record(
                account.userId(),
                new ConsentCreate(
                    UUID.randomUUID(), ConsentKind.TRAINING, "1.1.0", NOW.minusSeconds(86400)))
            .id();
    event(account, id, RunSection.START, 1);
    run(account, start(NOW.minusSeconds(3600)).withTrainingConsentId(v2));
    collector.run();
    assertEquals(1, count("training.training_records"));
    assertEquals(
        "1.1.0",
        jdbc.queryForObject(
            "SELECT consent_text_version FROM training.training_records", String.class));
  }

  @Test
  void TR_EVENTS_rollbackDoesNotEnqueueAndCommittedDuplicatesCoalesce() {
    var account = createAccount();
    UUID id = UUID.randomUUID();
    tx().executeWithoutResult(
            status -> {
              events.publishEvent(
                  new RunAreaApplied(this, account.userId(), id, RunSection.START, 1));
              status.setRollbackOnly();
            });
    assertEquals(0, count("training_link.training_jobs"));
    event(account, id, RunSection.START, 1);
    event(account, id, RunSection.TRACKING, 2);
    assertEquals(1, count("training_link.training_jobs"));
    collector.run();
    assertEquals(0, count("training_link.training_jobs"));
  }

  @Test
  @SneakyThrows
  void TR_WITHDRAW_pendingCollectorRereadsConsentAfterAccountLockIsReleased() {
    var account = createAccount();
    UUID consent = consent(account);
    run(account, start().withTrainingConsentId(consent));
    CountDownLatch started = new CountDownLatch(1);
    AtomicReference<Future<?>> work = new AtomicReference<>();
    try (var executor = Executors.newSingleThreadExecutor()) {
      tx().executeWithoutResult(
              status -> {
                jdbc.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", account.userId());
                work.set(
                    executor.submit(
                        () -> {
                          started.countDown();
                          collector.run();
                        }));
                await(started);
                consents.withdraw(
                    account.userId(), consent, new ConsentWithdraw(UUID.randomUUID(), NOW));
                assertEquals(0, count("training.training_records"));
              });
      work.get().get(10, TimeUnit.SECONDS);
    }
    assertEquals(0, count("training.training_records"));
    assertEquals(0, count("training_link.training_jobs"));
  }

  @SneakyThrows
  private static void await(CountDownLatch latch) {
    assertTrue(latch.await(10, TimeUnit.SECONDS));
  }
}
