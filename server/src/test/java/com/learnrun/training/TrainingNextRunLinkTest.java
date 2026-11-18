package com.learnrun.training;

import static org.junit.jupiter.api.Assertions.*;

import com.learnrun.run.*;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.RunKind;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrainingNextRunLinkTest extends TrainingTestSupport {
  @Test
  void TR_NEXT_LINK_and_NEXT_ORDER_keepRecommendationResponseSeparateFromActualStart() {
    var account = createAccount();
    UUID consent = consent(account);
    var earlierStart = start(RunKind.CHALLENGE).withTrainingConsentId(consent);
    // 다음 달리기가 먼저 수신됐다.
    UUID later =
        run(
            account,
            start(STARTED_AT.plusSeconds(86400))
                .withTrainingConsentId(consent)
                .withCurrentStageNumber(6)
                .withGoalSnapshot(
                    new GoalSnapshot(
                        GoalSnapshotKind.STAGE,
                        RunSamples.GOAL,
                        RunSamples.LADDER_ID,
                        5,
                        null,
                        null))
                .withSelectedStageNumber(5));
    collector.run();
    var originalLater = record(later);
    clock.setNow(NOW.plusSeconds(60));
    UUID earlier = run(account, earlierStart);
    sync(
        account,
        earlier,
        "report",
        // 거리 고정 도전은 비율 규칙만 보므로 실패하려면 비율이 0.70보다 낮아야 한다.
        report()
            .withPassed(false)
            .withInRangeTimeRatio(0.6)
            .withRecommendation(
                new Recommendation(RecommendationKind.CHALLENGE, null, "ACKNOWLEDGED", NOW, null)),
        0);
    collector.run();
    var a = record(earlier);
    var b = record(later);
    assertEquals(0, a.path("sequence_index").asInt());
    assertEquals(1, b.path("sequence_index").asInt());
    assertNotEquals(originalLater.get("updated_at"), b.get("updated_at"));
    assertEquals(originalLater.get("created_at"), b.get("created_at"));
    assertEquals(originalLater.get("expires_at"), b.get("expires_at"));
    assertEquals(originalLater.get("supplemented_at"), b.get("supplemented_at"));
    assertEquals(1, b.path("days_since_previous").asInt());
    assertEquals(b.get("source_ref_key"), a.path("next_run").get("sourceRefKey"));
    assertEquals("MAINTENANCE", a.path("next_run").path("kind").asText());
    assertEquals(5, a.path("next_run").path("selectedStage").asInt());
    assertEquals("CHALLENGE", a.path("recommendation").path("kind").asText());
    assertEquals("ACKNOWLEDGED", a.path("recommendation").path("userChoice").asText());
    assertTrue(b.path("next_run").isNull());
    assertTrue(a.path("next_run").path("passed").isNull());
  }

  @Test
  void TR_NEXT_LINK_updatesPredecessorOnlyWhenActualLinkValuesChange() {
    var account = createAccount();
    UUID consent = consent(account);
    UUID earlier = run(account, start().withTrainingConsentId(consent));
    collector.run();
    var original = record(earlier);
    clock.setNow(NOW.plusSeconds(60));
    UUID later = run(account, start(STARTED_AT.plusSeconds(86400)).withTrainingConsentId(consent));
    collector.run();
    var linked = record(earlier);
    assertEquals(
        NOW.plusSeconds(60), OffsetDateTime.parse(linked.path("updated_at").asText()).toInstant());
    assertEquals(record(later).get("source_ref_key"), linked.path("next_run").get("sourceRefKey"));
    assertEquals(original.get("created_at"), linked.get("created_at"));
    assertEquals(original.get("expires_at"), linked.get("expires_at"));
    assertEquals(original.get("supplemented_at"), linked.get("supplemented_at"));

    clock.setNow(NOW.plusSeconds(120));
    purge.run();
    assertEquals(linked, record(earlier));
    sync(account, later, "report", report().withPerceivedExertion(4), 0);
    collector.run();
    var supplemented = record(earlier);
    assertEquals(4, supplemented.path("next_run").path("perceivedExertion").asInt());
    assertEquals(
        NOW.plusSeconds(120),
        OffsetDateTime.parse(supplemented.path("updated_at").asText()).toInstant());
    assertEquals(original.get("created_at"), supplemented.get("created_at"));
    assertEquals(original.get("expires_at"), supplemented.get("expires_at"));
    assertEquals(original.get("supplemented_at"), supplemented.get("supplemented_at"));
    clock.setNow(NOW.plusSeconds(180));
    purge.run();
    assertEquals(supplemented, record(earlier));
  }

  @Test
  void TR_NEXT_LINK_carriesActualNextJourneyKindAndNullBefore160() {
    var account = createAccount();
    UUID consent = consent(account);
    UUID legacy = run(account, start().withTrainingConsentId(consent));
    UUID hold =
        run(
            account,
            journeyStart(
                    STARTED_AT.plusSeconds(86400),
                    JourneyKind.HOLD,
                    Axis.DISTANCE,
                    UUID.randomUUID())
                .withTrainingConsentId(consent));
    UUID after = run(account, start(STARTED_AT.plusSeconds(172800)).withTrainingConsentId(consent));
    collector.run();
    var first = record(legacy).path("next_run");
    assertEquals(record(hold).get("source_ref_key"), first.get("sourceRefKey"));
    assertEquals("HOLD", first.path("journeyKind").asText());
    var second = record(hold).path("next_run");
    assertEquals(record(after).get("source_ref_key"), second.get("sourceRefKey"));
    assertTrue(second.has("journeyKind"));
    assertTrue(second.path("journeyKind").isNull());
  }
}
