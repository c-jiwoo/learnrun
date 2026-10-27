package com.learnrun.feedback.admin;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.feedback.application.FeedbackWorker;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

/** T052: 실제 운영자 인증·PostgreSQL·010 OpenAPI로 익명 표본과 되돌릴 수 없는 감춤을 확인한다. */
@SpringBootTest(properties = "operator.subjects[0]=review-operator")
class FeedbackAdminIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String BASE = "/api/v1/admin/feedback";
  private final OpenApiContractValidator feedbackContract =
      OpenApiContractValidator.forSpec("010-ai-feedback");
  @Autowired RunSyncService runSync;
  @Autowired FeedbackWorker worker;
  @Autowired FeedbackProvider provider;
  private TestAccount operator;
  private FeedbackRunFixture fixture;

  @BeforeEach
  void prepare() {
    operator = createAccount();
    jdbc.update(
        "UPDATE users SET provider_subject = 'review-operator' WHERE id = ?", operator.userId());
    jdbc.update("UPDATE feedback_settings SET generation_enabled = true, reason = NULL");
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    ((FakeFeedbackProvider) provider).reset();
  }

  @Test
  void 일반_계정은_표본_추출과_판정을_할_수_없다() throws Exception {
    var member = createAccount();
    assertEquals(
        403,
        mockMvc
            .perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                        BASE + "/samples")
                    .header("Authorization", "Bearer " + member.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{}"))
            .andReturn()
            .getResponse()
            .getStatus());
    assertEquals(
        403,
        mockMvc
            .perform(
                put(BASE + "/review-items/" + UUID.randomUUID())
                    .header("Authorization", "Bearer " + member.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{}"))
            .andReturn()
            .getResponse()
            .getStatus());
  }

  @Test
  void 표본은_식별자와_날짜_없이_추출_당시_값을_보존하고_지난_기록은_제외한다() throws Exception {
    var account = createAccount();
    UUID run = generated(account);
    UUID old = generated(createAccount());
    jdbc.update(
        "UPDATE feedback_requests SET created_at = now() - interval '91 days' WHERE run_id = ?",
        old);
    JsonNode item = draw().get("items").get(0);
    assertNotNull(item);
    assertEquals(1, draw().get("items").size());
    for (String forbidden :
        List.of(
            "userId", "runId", "requestId", "createdAt", "startedAt", "generatedAt", "judgedAt")) {
      assertFalse(item.has(forbidden), forbidden);
    }
    assertFalse(item.toString().contains(account.userId().toString()));
    assertFalse(item.toString().contains(run.toString()));
    JsonNode before = item.get("inputSummary");
    jdbc.update("UPDATE feedback_requests SET input_summary = '{}'::jsonb WHERE run_id = ?", run);
    JsonNode judged = judge(item.get("reviewItemId").asText(), false, "SUITABLE", 200);
    assertEquals(before, judged.get("inputSummary"));
    assertEquals(item.get("sentences"), judged.get("sentences"));
  }

  @Test
  void 부적합_감춤은_결과와_증분_순번에_반영되고_반복해도_해제하지_않는다() throws Exception {
    var account = createAccount();
    UUID run = generated(account);
    String id = draw().get("items").get(0).get("reviewItemId").asText();
    long before =
        jdbc.queryForObject(
            "SELECT change_seq FROM feedback_results WHERE run_id = ?", Long.class, run);
    judge(id, true, "UNSUITABLE", 200);
    assertEquals(
        "HIDDEN",
        jdbc.queryForObject(
            "SELECT status FROM feedback_results WHERE run_id = ?", String.class, run));
    assertNotNull(
        jdbc.queryForObject(
            "SELECT hidden_at FROM feedback_results WHERE run_id = ?",
            java.sql.Timestamp.class,
            run));
    long revision =
        jdbc.queryForObject(
            "SELECT revision FROM feedback_results WHERE run_id = ?", Long.class, run);
    assertTrue(
        jdbc.queryForObject(
                "SELECT change_seq FROM feedback_results WHERE run_id = ?", Long.class, run)
            > before);
    judge(id, true, "UNSUITABLE", 200);
    judge(id, false, "SUITABLE", 200);
    assertEquals(
        revision,
        jdbc.queryForObject(
            "SELECT revision FROM feedback_results WHERE run_id = ?", Long.class, run));
    var result =
        mockMvc
            .perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                        "/api/v1/me/runs/" + run + "/feedback")
                    .header("Authorization", "Bearer " + account.accessToken()))
            .andReturn();
    feedbackContract.assertValid(result);
    assertTrue(
        objectMapper
            .readTree(result.getResponse().getContentAsString())
            .get("sentences")
            .isEmpty());
  }

  @Test
  void 잘못된_표본_요청과_적합_감춤은_거절한다() throws Exception {
    var input = sampleRequest();
    input.put("size", 201);
    var response =
        mockMvc
            .perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                        BASE + "/samples")
                    .header("Authorization", "Bearer " + operator.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(input)))
            .andReturn();
    assertEquals(422, response.getResponse().getStatus());
    generated(createAccount());
    String id = draw().get("items").get(0).get("reviewItemId").asText();
    judge(id, true, "SUITABLE", 422);
  }

  private UUID generated(TestAccount account) {
    ((FakeFeedbackProvider) provider)
        .enqueue(FakeScript.ok(List.of("오늘 목표 페이스 안에서 82% 달렸어요."), "MAINTENANCE"));
    UUID run = fixture.syncRun(account, fixture.consent(account), FeedbackRunFixture.STARTED_AT);
    assertTrue(worker.runOnce());
    assertEquals(
        "GENERATED",
        jdbc.queryForObject(
            "SELECT status FROM feedback_results WHERE run_id = ?", String.class, run));
    return run;
  }

  private Map<String, Object> sampleRequest() {
    var input = new java.util.LinkedHashMap<String, Object>();
    input.put("from", Instant.now().minusSeconds(100 * 86400L).toString());
    input.put("to", Instant.now().plusSeconds(60).toString());
    input.put("size", 50);
    return input;
  }

  private JsonNode draw() throws Exception {
    MvcResult result =
        mockMvc
            .perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                        BASE + "/samples")
                    .header("Authorization", "Bearer " + operator.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(sampleRequest())))
            .andReturn();
    assertEquals(201, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    feedbackContract.assertValid(result);
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private JsonNode judge(String id, boolean hide, String verdict, int expected) throws Exception {
    String input =
        "{\"verdict\":\"" + verdict + "\",\"reason\":null,\"note\":null,\"hide\":" + hide + "}";
    MvcResult result =
        mockMvc
            .perform(
                put(BASE + "/review-items/" + id)
                    .header("Authorization", "Bearer " + operator.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(input))
            .andReturn();
    assertEquals(
        expected, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    feedbackContract.assertValid(result);
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
