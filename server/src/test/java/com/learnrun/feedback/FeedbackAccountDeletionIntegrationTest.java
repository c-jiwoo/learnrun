package com.learnrun.feedback;

import static org.junit.jupiter.api.Assertions.*;

import com.learnrun.feedback.api.FeedbackReactionService;
import com.learnrun.feedback.api.FeedbackReactionService.ReactionPut;
import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.profile.AccountDeletionService;
import com.learnrun.profile.AccountPurgeJob;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** 001 삭제 확정·보관 기간·실제 purge 경로에서 010 FK cascade가 동작하는지 확인한다. */
class FeedbackAccountDeletionIntegrationTest extends EmbeddedPostgresIntegrationTest {
  @Autowired RunSyncService runSync;
  @Autowired FeedbackReactionService reactions;
  @Autowired AccountDeletionService deletion;
  @Autowired AccountPurgeJob purge;

  @Test
  void 삭제_기한에_피드백과_반응을_함께_지우되_다른_계정은_보존한다() {
    var fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    var owner = createAccount();
    UUID run = fixture.syncRun(owner, fixture.consent(owner), FeedbackRunFixture.STARTED_AT);
    var other = createAccount();
    fixture.syncRun(other, fixture.consent(other), FeedbackRunFixture.STARTED_AT);
    reactions.put(
        owner.userId(), run, new ReactionPut(UUID.randomUUID(), Instant.now(), null, null));

    var challenge = deletion.createChallenge(owner.userId());
    deletion.confirm(owner.userId(), challenge.confirmationToken());
    // 삭제 유예 기간에는 서버 데이터를 보존한다(001 FR-004).
    assertEquals(0, purge.purgeDue());
    assertEquals(1, count("feedback_reactions", owner.userId()));
    jdbc.update(
        "UPDATE users SET purge_at = now() - interval '1 second' WHERE id = ?", owner.userId());

    assertEquals(1, purge.purgeDue());
    for (String table : List.of("feedback_requests", "feedback_results", "feedback_reactions")) {
      assertEquals(0, count(table, owner.userId()), table);
    }
    assertEquals(1, count("feedback_requests", other.userId()));
    assertEquals(1, count("feedback_results", other.userId()));
  }

  private int count(String table, UUID user) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM " + table + " WHERE user_id = ?", Integer.class, user);
  }
}
