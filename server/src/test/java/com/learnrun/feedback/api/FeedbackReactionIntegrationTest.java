package com.learnrun.feedback.api;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.application.FeedbackRequestService;
import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.feedback.application.FeedbackWorker;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** T063: 실제 앱 인증·PostgreSQL·010 계약으로 반응 병합과 001 mutation 멱등성을 확인한다. */
class FeedbackReactionIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final Instant OPENED = Instant.parse("2026-10-27T00:00:00Z");
  private final OpenApiContractValidator feedbackContract =
      OpenApiContractValidator.forSpec("010-ai-feedback");
  @Autowired RunSyncService runSync;
  @Autowired FeedbackWorker worker;
  @Autowired FeedbackProvider provider;
  @Autowired FeedbackRequestService requests;
  private FeedbackRunFixture fixture;
  private TestAccount account;

  @BeforeEach
  void prepare() {
    jdbc.update("UPDATE feedback_settings SET generation_enabled = true, reason = NULL");
    ((FakeFeedbackProvider) provider).reset();
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    account = createAccount();
  }

  @Test
  void 필드별_첫_값을_보존하고_같은_요청은_당시_응답을_돌려준다() throws Exception {
    UUID run = run();
    assertTrue(worker.runOnce());
    var first = body(UUID.randomUUID(), OPENED, null, null);
    JsonNode initial = put(account, run, first, 200);
    JsonNode shown =
        put(account, run, body(UUID.randomUUID(), null, OPENED.plusSeconds(2), null), 200);
    assertEquals(OPENED, Instant.parse(shown.get("resultOpenedAt").asText()));
    JsonNode helpful =
        put(
            account,
            run,
            body(
                UUID.randomUUID(),
                OPENED.plusSeconds(30),
                OPENED.plusSeconds(31),
                OPENED.plusSeconds(4)),
            200);
    assertEquals(OPENED, Instant.parse(helpful.get("resultOpenedAt").asText()));
    assertEquals(OPENED.plusSeconds(2), Instant.parse(helpful.get("shownOnResultAt").asText()));
    assertEquals(OPENED.plusSeconds(4), Instant.parse(helpful.get("helpfulAt").asText()));
    assertEquals(initial, put(account, run, first, 200));
    assertEquals(
        helpful,
        put(account, run, body(UUID.randomUUID(), null, null, OPENED.plusSeconds(90)), 200));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM feedback_reactions WHERE run_id = ?", Integer.class, run));
  }

  @Test
  void 요청이_아직_없으면_409이고_준비된_뒤_같은_mutation으로_다시_보낸다() throws Exception {
    UUID run = run();
    jdbc.update("DELETE FROM feedback_requests WHERE run_id = ?", run);
    var input = body(UUID.randomUUID(), OPENED, null, null);
    assertEquals(
        "FEEDBACK_NOT_READY", put(account, run, input, 409).get("error").get("code").asText());
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM sync_mutations WHERE user_id = ? AND mutation_id = ?",
            Integer.class,
            account.userId(),
            input.get("mutationId")));
    requests.ensure(account.userId(), run);
    put(account, run, input, 200);
  }

  @Test
  void 생성_이외_상태도_진입은_받지만_노출과_도움_반응은_거부한다() throws Exception {
    UUID run = run();
    for (String state :
        List.of(
            "PENDING",
            "REQUESTING",
            "FAILED",
            "TIMED_OUT",
            "REJECTED",
            "NO_CONSENT",
            "PAUSED",
            "HIDDEN")) {
      jdbc.update(
          """
          UPDATE feedback_results SET status = ?,
              sentences = CASE WHEN ? = 'HIDDEN' THEN '["잘 달렸어요."]'::jsonb ELSE '[]'::jsonb END,
              hidden_at = CASE WHEN ? = 'HIDDEN' THEN now() ELSE NULL END WHERE run_id = ?
          """,
          state,
          state,
          state,
          run);
      put(account, run, body(UUID.randomUUID(), OPENED, null, null), 200);
      assertEquals(
          "NOT_GENERATED",
          put(account, run, body(UUID.randomUUID(), null, OPENED.plusSeconds(1), null), 422)
              .get("error")
              .get("code")
              .asText());
      assertEquals(
          "NOT_GENERATED",
          put(account, run, body(UUID.randomUUID(), null, null, OPENED.plusSeconds(2)), 422)
              .get("error")
              .get("code")
              .asText());
    }
  }

  @Test
  void 노출_기록_없이_도움만_오면_거부하고_두_필드를_함께_보내면_받는다() throws Exception {
    UUID run = run();
    assertTrue(worker.runOnce());
    assertEquals(
        "NOT_SHOWN_ON_RESULT",
        put(account, run, body(UUID.randomUUID(), null, null, OPENED.plusSeconds(3)), 422)
            .get("error")
            .get("code")
            .asText());
    JsonNode view =
        put(
            account,
            run,
            body(UUID.randomUUID(), OPENED, OPENED.plusSeconds(1), OPENED.plusSeconds(2)),
            200);
    assertNotNull(view.get("helpfulAt"));
  }

  @Test
  void 다른_내용에_mutationId를_재사용하면_409이다() throws Exception {
    UUID run = run();
    UUID mutation = UUID.randomUUID();
    put(account, run, body(mutation, OPENED, null, null), 200);
    assertEquals(
        "MUTATION_CONFLICT",
        put(account, run, body(mutation, OPENED.plusSeconds(1), null, null), 409)
            .get("error")
            .get("code")
            .asText());
  }

  @Test
  void 다른_계정과_없는_run은_404이고_인증이_없으면_401이다() throws Exception {
    UUID run = run();
    var input = body(UUID.randomUUID(), OPENED, null, null);
    put(createAccount(), run, input, 404);
    put(account, UUID.randomUUID(), input, 404);
    put(null, run, input, 401);
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM feedback_reactions WHERE run_id = ?", Integer.class, run));
  }

  @Test
  void mutationId가_없으면_400이다() throws Exception {
    put(account, run(), body(null, OPENED, null, null), 400, false);
  }

  private UUID run() {
    return fixture.syncRun(account, fixture.consent(account), FeedbackRunFixture.STARTED_AT);
  }

  private static Map<String, Object> body(
      @Nullable UUID mutation,
      @Nullable Instant opened,
      @Nullable Instant shown,
      @Nullable Instant helpful) {
    var input = new LinkedHashMap<String, Object>();
    input.put("mutationId", mutation);
    input.put("resultOpenedAt", opened);
    input.put("shownOnResultAt", shown);
    input.put("helpfulAt", helpful);
    return input;
  }

  private JsonNode put(
      @Nullable TestAccount owner, UUID run, Map<String, Object> input, int expected)
      throws Exception {
    return put(owner, run, input, expected, true);
  }

  private JsonNode put(
      @Nullable TestAccount owner,
      UUID run,
      Map<String, Object> input,
      int expected,
      boolean validRequest)
      throws Exception {
    var builder =
        MockMvcRequestBuilders.put("/api/v1/me/runs/{runId}/feedback/reaction", run)
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(input));
    if (owner != null) builder.header("Authorization", "Bearer " + owner.accessToken());
    var result = mockMvc.perform(builder).andReturn();
    assertEquals(
        expected, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    if (validRequest) feedbackContract.assertValid(result);
    else feedbackContract.assertValidResponse(result);
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
