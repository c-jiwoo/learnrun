package com.learnrun.training;

import static org.junit.jupiter.api.Assertions.*;

import com.learnrun.consent.*;
import com.learnrun.profile.AccountDeletionService;
import com.learnrun.profile.AccountPurgeJob;
import com.learnrun.run.*;
import com.learnrun.shared.event.RunSection;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.JourneyKind;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class TrainingPurgeTest extends TrainingTestSupport {
  @Autowired AccountDeletionService deletion;
  @Autowired AccountPurgeJob accounts;

  @Test
  void TR_WITHDRAW_userFailureRollsBackOnlyThatUserAndOtherDueDeletionCommits() {
    var first = createAccount();
    var second = createAccount();
    UUID firstConsent = consent(first);
    UUID secondConsent = consent(second);
    UUID firstRun = run(first, start().withTrainingConsentId(firstConsent));
    UUID secondRun = run(second, start().withTrainingConsentId(secondConsent));
    collector.run();
    consents.withdraw(first.userId(), firstConsent, new ConsentWithdraw(UUID.randomUUID(), NOW));
    consents.withdraw(second.userId(), secondConsent, new ConsentWithdraw(UUID.randomUUID(), NOW));
    event(first, firstRun, RunSection.REPORT, 1);
    event(second, secondRun, RunSection.REPORT, 1);
    UUID failedUser =
        jdbc.queryForList(
                "SELECT user_id FROM training_link.pseudonym_links ORDER BY user_id", UUID.class)
            .getFirst();
    UUID failedRun = failedUser.equals(first.userId()) ? firstRun : secondRun;
    UUID healthyRun = failedRun.equals(firstRun) ? secondRun : firstRun;
    var retained = record(failedRun);
    // 기록·작업 삭제 뒤 링크 삭제에서 실제 PostgreSQL 오류를 일으킨다.
    jdbc.execute(
        "CREATE FUNCTION training_link.fail_test_purge() RETURNS trigger LANGUAGE plpgsql AS $$"
            + " BEGIN IF OLD.user_id = '"
            + failedUser
            + "'::uuid THEN RAISE EXCEPTION 'test purge failure'; END IF; RETURN OLD; END $$");
    try {
      jdbc.execute(
          "CREATE TRIGGER fail_test_purge BEFORE DELETE ON training_link.pseudonym_links"
              + " FOR EACH ROW EXECUTE FUNCTION training_link.fail_test_purge()");
      assertDoesNotThrow(purge::run);
      assertEquals(retained, record(failedRun));
      assertEquals(1, count("training.training_records"));
      assertEquals(1, count("training_link.pseudonym_links"));
      assertEquals(1, count("training_link.pseudonym_run_links"));
      assertEquals(
          failedRun,
          jdbc.queryForObject("SELECT run_id FROM training_link.training_jobs", UUID.class));
      assertEquals(
          0,
          jdbc.queryForObject(
              "SELECT count(*) FROM training_link.pseudonym_run_links WHERE run_id = ?",
              Integer.class,
              healthyRun));
    } finally {
      jdbc.execute("DROP TRIGGER IF EXISTS fail_test_purge ON training_link.pseudonym_links");
      jdbc.execute("DROP FUNCTION training_link.fail_test_purge()");
    }
    purge.run();
    assertEquals(0, count("training.training_records"));
    assertEquals(0, count("training_link.pseudonym_links"));
    assertEquals(0, count("training_link.pseudonym_run_links"));
    assertEquals(0, count("training_link.training_jobs"));
  }

  @Test
  void TR_WITHDRAW_and_WITHDRAW_LATE_stopBeforeCollectionAndPurgeOnNextHourlyRun() {
    var account = createAccount();
    UUID consent = consent(account);
    UUID first = run(account, start().withTrainingConsentId(consent));
    collector.run();
    UUID pending =
        run(account, start(STARTED_AT.plusSeconds(86400)).withTrainingConsentId(consent));
    consents.withdraw(account.userId(), consent, new ConsentWithdraw(UUID.randomUUID(), NOW));
    var due =
        jdbc.queryForObject(
            "SELECT purge_due_at FROM training_link.pseudonym_links", OffsetDateTime.class);
    assertEquals(NOW.plus(Duration.ofHours(24)), due.toInstant());
    collector.run();
    assertEquals(1, count("training.training_records"));
    assertTrue(record(first).path("next_run").isNull());
    purge.run();
    assertEquals(0, count("training.training_records"));
    assertEquals(0, count("training_link.pseudonym_links"));
    assertEquals(0, count("training_link.pseudonym_run_links"));
    event(account, first, RunSection.REPORT, 1);
    event(account, pending, RunSection.TRACKING, 1);
    collector.run();
    assertEquals(0, count("training.training_records"));
    assertEquals(0, count("training_link.training_jobs"));
  }

  @Test
  void TR_RECONSENT_usesNewRandomKeyAndNeverRestoresOldRuns() {
    var account = createAccount();
    UUID beforeConsent = consent(account);
    UUID before = run(account, start().withTrainingConsentId(beforeConsent));
    collector.run();
    var oldKey = record(before).get("pseudonym_key");
    consents.withdraw(account.userId(), beforeConsent, new ConsentWithdraw(UUID.randomUUID(), NOW));
    purge.run();
    clock.setNow(NOW.plusSeconds(60));
    UUID afterConsent =
        consents
            .record(
                account.userId(),
                new ConsentCreate(UUID.randomUUID(), ConsentKind.TRAINING, "1.0.0", null))
            .id();
    // 재동의보다 일찍 시작한 offline 기록은 소급 수집하지 않는다.
    run(account, start(NOW.plusSeconds(30)).withTrainingConsentId(afterConsent));
    UUID after = run(account, start(NOW.plusSeconds(120)).withTrainingConsentId(afterConsent));
    event(account, before, RunSection.REPORT, 2);
    collector.run();
    assertEquals(1, count("training.training_records"));
    assertNotEquals(oldKey, record(after).get("pseudonym_key"));
    assertTrue(record(after).path("next_run").isNull());
  }

  @Test
  void TR_RECONSENT_purgingOldConsentDoesNotDropNewConsentPendingJob() {
    var account = createAccount();
    UUID oldConsent = consent(account);
    run(account, start().withTrainingConsentId(oldConsent));
    collector.run();
    consents.withdraw(account.userId(), oldConsent, new ConsentWithdraw(UUID.randomUUID(), NOW));
    clock.setNow(NOW.plusSeconds(60));
    UUID renewed =
        consents
            .record(
                account.userId(),
                new ConsentCreate(UUID.randomUUID(), ConsentKind.TRAINING, "1.0.0", null))
            .id();
    UUID next = run(account, start(NOW.plusSeconds(120)).withTrainingConsentId(renewed));
    purge.run();
    assertEquals(1, count("training_link.training_jobs"));
    collector.run();
    assertEquals(1, count("training.training_records"));
    assertEquals(0, record(next).path("sequence_index").asInt());
  }

  @Test
  void TR_EXPIRE_keepsFixedCalendarYearsAndRetiredMarkerRemovesNextLink() {
    var account = createAccount();
    UUID consent = consent(account);
    UUID first = run(account, start().withTrainingConsentId(consent));
    collector.run();
    var expiry = record(first).get("expires_at");
    assertEquals(
        NOW.atZone(ZoneOffset.UTC).plusYears(2).toInstant(),
        OffsetDateTime.parse(expiry.asText()).toInstant());
    clock.setNow(NOW.plusSeconds(60));
    UUID second = run(account, start(STARTED_AT.plusSeconds(86400)).withTrainingConsentId(consent));
    UUID third = run(account, start(STARTED_AT.plusSeconds(172800)).withTrainingConsentId(consent));
    collector.run();
    assertFalse(record(first).path("next_run").isNull());
    sync(account, first, "report", report(), 0);
    collector.run();
    assertEquals(expiry, record(first).get("expires_at"));
    // 두 번째 기록만 먼저 만료시키면 앞 기록의 연결도 제거된다.
    jdbc.update(
        "UPDATE training.training_records SET expires_at = ? WHERE source_ref_key = ?",
        NOW.atOffset(ZoneOffset.UTC),
        UUID.fromString(record(second).path("source_ref_key").asText()));
    var linked = record(first);
    clock.setNow(NOW.plusSeconds(120));
    purge.run();
    var unlinked = record(first);
    assertTrue(unlinked.path("next_run").isNull());
    assertTrue(record(third).path("days_since_previous").isNull());
    assertEquals(2, record(third).path("sequence_index").asInt());
    assertEquals(
        NOW.plusSeconds(120),
        OffsetDateTime.parse(unlinked.path("updated_at").asText()).toInstant());
    assertEquals(linked.get("created_at"), unlinked.get("created_at"));
    assertEquals(linked.get("expires_at"), unlinked.get("expires_at"));
    assertEquals(linked.get("supplemented_at"), unlinked.get("supplemented_at"));
    clock.setNow(NOW.plusSeconds(180));
    purge.run();
    assertEquals(unlinked, record(first));
    event(account, second, RunSection.TRACKING, 5);
    collector.run();
    assertEquals(2, count("training.training_records"));
    clock.setNow(NOW.atZone(ZoneOffset.UTC).plusYears(2).plusSeconds(61).toInstant());
    purge.run();
    event(account, first, RunSection.TRACKING, 5);
    collector.run();
    assertEquals(0, count("training.training_records"));
    assertEquals(3, count("training_link.pseudonym_run_links"));
  }

  @Test
  void TR_WITHDRAW_missedCallbackIsRecoveredFromCommittedHistoryAndKeepsNewPeriod() {
    var account = createAccount();
    UUID oldConsent = consent(account);
    UUID oldRun = run(account, start().withTrainingConsentId(oldConsent));
    collector.run();
    var before = record(oldRun);
    // 철회 이력 커밋 직후 프로세스가 종료돼 AFTER_COMMIT 콜백을 받지 못한 상태.
    tx().executeWithoutResult(
            status -> {
              jdbc.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", account.userId());
              jdbc.update(
                  "UPDATE consent_records SET withdrawn_at = ?, withdrawal_observed_at = ? WHERE id"
                      + " = ?",
                  NOW.atOffset(ZoneOffset.UTC),
                  NOW.atOffset(ZoneOffset.UTC),
                  oldConsent);
            });
    assertNull(
        jdbc.queryForObject(
            "SELECT revoked_at FROM training_link.pseudonym_links", OffsetDateTime.class));
    clock.setNow(NOW.plusSeconds(60));
    sync(account, oldRun, "report", report(), 0);
    collector.run();
    assertEquals(before, record(oldRun));
    UUID renewed =
        consents
            .record(
                account.userId(),
                new ConsentCreate(UUID.randomUUID(), ConsentKind.TRAINING, "1.0.0", null))
            .id();
    UUID newRun = run(account, start(NOW.plusSeconds(120)).withTrainingConsentId(renewed));
    collector.run();
    var retained = record(newRun);
    UUID pending = run(account, start(NOW.plusSeconds(180)).withTrainingConsentId(renewed));
    clock.setNow(NOW.plusSeconds(3600));
    purge.run();
    assertEquals(1, count("training.training_records"));
    assertEquals(retained, record(newRun));
    assertEquals(1, count("training_link.pseudonym_links"));
    assertEquals(1, count("training_link.pseudonym_run_links"));
    assertEquals(1, count("training_link.training_jobs"));
    collector.run();
    assertEquals(2, count("training.training_records"));
    assertEquals(
        record(pending).get("source_ref_key"), record(newRun).path("next_run").get("sourceRefKey"));
  }

  @Test
  void TR_ACCOUNT_DELETE_preservesCorrespondenceUntilCleanupEvenIfAccountPurgeRunsFirst() {
    var account = createAccount();
    UUID consent = consent(account);
    UUID id = run(account, start().withTrainingConsentId(consent));
    collector.run();
    var challenge = deletion.createChallenge(account.userId());
    var receipt = deletion.confirm(account.userId(), challenge.confirmationToken());
    event(account, id, RunSection.REPORT, 2);
    collector.run();
    assertEquals(
        receipt.purgeAt(),
        jdbc.queryForObject(
                "SELECT purge_due_at FROM training_link.pseudonym_links", OffsetDateTime.class)
            .toInstant());
    purge.run();
    assertEquals(1, count("training.training_records"));
    clock.setNow(receipt.purgeAt().plusSeconds(1));
    accounts.purgeDue();
    assertEquals(0, count("users"));
    assertEquals(1, count("training_link.pseudonym_links"));
    purge.run();
    assertEquals(0, count("training.training_records"));
    assertEquals(0, count("training_link.pseudonym_links"));
  }

  @Test
  void TR_ACCOUNT_DELETE_and_WITHDRAW_useEarlierDeadline() {
    var account = createAccount();
    UUID consent = consent(account);
    run(account, start().withTrainingConsentId(consent));
    collector.run();
    consents.withdraw(account.userId(), consent, new ConsentWithdraw(UUID.randomUUID(), NOW));
    var challenge = deletion.createChallenge(account.userId());
    deletion.confirm(account.userId(), challenge.confirmationToken());
    assertEquals(
        NOW.plusSeconds(86400),
        jdbc.queryForObject(
                "SELECT purge_due_at FROM training_link.pseudonym_links", OffsetDateTime.class)
            .toInstant());
    purge.run();
    assertEquals(0, count("training.training_records"));
  }

  @Test
  void TR_INDIVIDUAL_DELETE_keepsLearningRecordAndStartOrder() {
    var account = createAccount();
    UUID consent = consent(account);
    UUID first = run(account, start().withTrainingConsentId(consent));
    collector.run();
    var saved = record(first);
    jdbc.update("DELETE FROM runs WHERE id = ?", first);
    purge.run();
    assertEquals(saved, record(first));
    UUID next = run(account, start(STARTED_AT.plusSeconds(86400)).withTrainingConsentId(consent));
    collector.run();
    assertEquals(
        record(next).get("source_ref_key"), record(first).path("next_run").get("sourceRefKey"));
  }

  @Test
  void TR_JOURNEY_LINK_isDeletedWithRunLinksAndRenewedOnReconsent() {
    var account = createAccount();
    UUID oldConsent = consent(account);
    UUID journeyId = UUID.randomUUID();
    UUID before =
        run(
            account,
            journeyStart(STARTED_AT, JourneyKind.REDUCE, Axis.DISTANCE, journeyId)
                .withTrainingConsentId(oldConsent));
    collector.run();
    String oldKey = record(before).path("start_conditions").path("journeyRefKey").asText();
    assertEquals(1, count("training_link.pseudonym_journey_links"));
    consents.withdraw(account.userId(), oldConsent, new ConsentWithdraw(UUID.randomUUID(), NOW));
    purge.run();
    assertEquals(0, count("training_link.pseudonym_run_links"));
    assertEquals(0, count("training_link.pseudonym_journey_links"));
    clock.setNow(NOW.plusSeconds(60));
    UUID renewed =
        consents
            .record(
                account.userId(),
                new ConsentCreate(UUID.randomUUID(), ConsentKind.TRAINING, "1.0.0", null))
            .id();
    // 재동의 뒤 같은 여정이라도 새 가명 키 안에서 새 여정 구분 키를 쓴다.
    UUID after =
        run(
            account,
            journeyStart(NOW.plusSeconds(120), JourneyKind.REDUCE, Axis.DISTANCE, journeyId)
                .withTrainingConsentId(renewed));
    collector.run();
    String newKey = record(after).path("start_conditions").path("journeyRefKey").asText();
    UUID.fromString(newKey);
    assertNotEquals(oldKey, newKey);
    assertEquals(1, count("training_link.pseudonym_journey_links"));

    var challenge = deletion.createChallenge(account.userId());
    var receipt = deletion.confirm(account.userId(), challenge.confirmationToken());
    clock.setNow(receipt.purgeAt().plusSeconds(1));
    purge.run();
    assertEquals(0, count("training.training_records"));
    assertEquals(0, count("training_link.pseudonym_run_links"));
    assertEquals(0, count("training_link.pseudonym_journey_links"));
  }

  @Test
  void TR_EXPIRE_keepsJourneyLinkSoLateRunOfSameJourneyReusesKey() {
    var account = createAccount();
    UUID consent = consent(account);
    UUID journeyId = UUID.randomUUID();
    UUID first =
        run(
            account,
            journeyStart(STARTED_AT, JourneyKind.HOLD, Axis.DISTANCE, journeyId)
                .withTrainingConsentId(consent));
    UUID second =
        run(
            account,
            journeyStart(STARTED_AT.plusSeconds(86400), JourneyKind.HOLD, Axis.DISTANCE, journeyId)
                .withTrainingConsentId(consent));
    collector.run();
    String key = record(second).path("start_conditions").path("journeyRefKey").asText();
    assertEquals(key, record(first).path("start_conditions").path("journeyRefKey").asText());
    clock.setNow(NOW.atZone(ZoneOffset.UTC).plusYears(2).plusSeconds(1).toInstant());
    purge.run();
    // 여정 J의 기록이 모두 만료돼도 여정 대응은 run 링크처럼 가명 링크가 지워질 때까지 남는다.
    assertEquals(0, count("training.training_records"));
    assertEquals(2, count("training_link.pseudonym_run_links"));
    assertEquals(
        key,
        jdbc.queryForObject(
            "SELECT journey_ref_key::text FROM training_link.pseudonym_journey_links",
            String.class));

    // 늦게 동기화된 같은 여정의 새 run은 run 링크가 없어 새로 수집되고, 같은 여정 구분 키를 쓴다.
    UUID late =
        run(
            account,
            journeyStart(STARTED_AT.plusSeconds(172800), JourneyKind.HOLD, Axis.DISTANCE, journeyId)
                .withTrainingConsentId(consent));
    collector.run();
    assertEquals(1, count("training.training_records"));
    assertEquals(key, record(late).path("start_conditions").path("journeyRefKey").asText());
    // 수집 직후 purge가 돌아도 대응과 기록의 키가 그대로 남는다.
    purge.run();
    assertEquals(1, count("training_link.pseudonym_journey_links"));
    assertEquals(key, record(late).path("start_conditions").path("journeyRefKey").asText());
  }
}
