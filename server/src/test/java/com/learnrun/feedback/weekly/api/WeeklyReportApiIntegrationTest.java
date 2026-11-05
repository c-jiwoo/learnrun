package com.learnrun.feedback.weekly.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.weekly.application.WeeklyReportWorker;
import com.learnrun.feedback.weekly.schedule.WeeklyReportScheduler;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunStart;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestAccount;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * T050: 주간 리포트 앱 API(018 openapi {@code /me/weekly-reports}). 변경분 조회·단건 조회·읽음 표시가 계약과 같고, 입력 요약을 내려
 * 주지 않으며, 읽음은 처음 값만 남고 같은 mutationId는 원래 응답을 돌려준다. {@code hasLaterRuns}는 조회 때 계산한다.
 */
class WeeklyReportApiIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final OpenApiContractValidator CONTRACT =
      OpenApiContractValidator.forSpec("018-ai-report");
  private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
  private static final LocalDate WEEK = LocalDate.parse("2026-10-19");
  private static final Instant MONDAY_0305 = at("2026-10-26T03:05");

  @Autowired RunSyncService runSync;
  @Autowired WeeklyReportScheduler scheduler;
  @Autowired WeeklyReportWorker worker;
  @Autowired FeedbackProvider provider;

  private FeedbackRunFixture fixture;
  private FakeFeedbackProvider fake;

  @BeforeEach
  void setUp() {
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
  }

  @Test
  void 변경분과_단건은_계약대로_내려_주고_입력_요약은_없다() throws Exception {
    TestAccount account = generatedReport();

    JsonNode page = send(account, MockMvcRequestBuilders.get("/api/v1/me/weekly-reports"), 200);
    JsonNode single =
        send(account, MockMvcRequestBuilders.get("/api/v1/me/weekly-reports/{week}", WEEK), 200);

    assertEquals(1, page.get("items").size());
    assertFalse(page.get("hasMore").asBoolean());
    JsonNode item = page.get("items").get(0);
    assertEquals(item, single);
    assertEquals(
        new TreeSet<>(
            Set.of(
                "weekStart",
                "summary",
                "picks",
                "aiStatus",
                "aiSections",
                "aggregatedAt",
                "hasLaterRuns",
                "readAt",
                "revision",
                "updatedAt")),
        fieldNames(single));
    assertEquals("2026-10-19", single.get("weekStart").asText());
    assertEquals("GENERATED", single.get("aiStatus").asText());
    assertEquals("지난주에도 꾸준히 달렸어요.", single.get("aiSections").get("summary").get(0).asText());
    assertEquals(3, single.get("summary").get("runCount").asInt());
    assertEquals(2, single.get("picks").size());
    assertFalse(single.get("picks").get(0).has("ordinal"));
    assertFalse(single.get("hasLaterRuns").asBoolean());
    assertTrue(single.get("readAt").isNull());
  }

  @Test
  void cursor_이후_바뀐_리포트만_다시_내려_준다() throws Exception {
    TestAccount account = generatedReport();
    JsonNode first = send(account, MockMvcRequestBuilders.get("/api/v1/me/weekly-reports"), 200);
    String cursor = first.get("nextCursor").asText();

    JsonNode empty =
        send(
            account,
            MockMvcRequestBuilders.get("/api/v1/me/weekly-reports").param("cursor", cursor),
            200);
    putRead(account, UUID.randomUUID(), "2026-10-26T00:10:00Z", 200);
    JsonNode changed =
        send(
            account,
            MockMvcRequestBuilders.get("/api/v1/me/weekly-reports").param("cursor", cursor),
            200);

    assertEquals(0, empty.get("items").size());
    assertEquals(1, changed.get("items").size());
    assertEquals("2026-10-26T00:10:00Z", changed.get("items").get(0).get("readAt").asText());
  }

  @Test
  void 없는_주나_다른_계정의_리포트는_404다() throws Exception {
    TestAccount account = generatedReport();
    TestAccount other = createAccount();

    JsonNode missing =
        send(
            account,
            MockMvcRequestBuilders.get("/api/v1/me/weekly-reports/{week}", WEEK.minusWeeks(1)),
            404);
    send(other, MockMvcRequestBuilders.get("/api/v1/me/weekly-reports/{week}", WEEK), 404);
    putRead(other, UUID.randomUUID(), "2026-10-26T00:10:00Z", 404);

    assertEquals("WEEKLY_REPORT_NOT_FOUND", missing.get("error").get("code").asText());
  }

  @Test
  void 읽음은_처음_값만_남고_같은_mutationId는_원래_응답을_돌려준다() throws Exception {
    TestAccount account = generatedReport();
    long before =
        send(account, MockMvcRequestBuilders.get("/api/v1/me/weekly-reports/{week}", WEEK), 200)
            .get("revision")
            .asLong();
    UUID mutation = UUID.randomUUID();

    JsonNode first = putRead(account, mutation, "2026-10-26T00:10:00Z", 200);
    JsonNode replay = putRead(account, mutation, "2026-10-26T00:10:00Z", 200);
    JsonNode later = putRead(account, UUID.randomUUID(), "2026-10-27T00:00:00Z", 200);

    assertEquals("2026-10-26T00:10:00Z", first.get("readAt").asText());
    assertEquals(first, replay);
    assertEquals("2026-10-26T00:10:00Z", later.get("readAt").asText());
    assertEquals(before + 1, later.get("revision").asLong());
  }

  @Test
  void 집계_뒤_들어온_대상_run이_있으면_hasLaterRuns가_true다() throws Exception {
    TestAccount account = generatedReport();
    UUID consent =
        jdbc.queryForObject(
            "SELECT id FROM consent_records WHERE user_id = ?", UUID.class, account.userId());

    syncRun(account, consent, at("2026-10-25T07:00"));

    JsonNode view =
        send(account, MockMvcRequestBuilders.get("/api/v1/me/weekly-reports/{week}", WEEK), 200);
    assertTrue(view.get("hasLaterRuns").asBoolean());
    assertEquals(3, view.get("summary").get("runCount").asInt());
  }

  @Test
  void 감춘_리포트는_HIDDEN이고_AI_글이_없다() throws Exception {
    TestAccount account = generatedReport();
    jdbc.update(
        """
        UPDATE weekly_reports SET ai_status = 'HIDDEN', ai_sections = NULL, hidden_at = now(),
            revision = revision + 1
        WHERE user_id = ?""",
        account.userId());

    JsonNode view =
        send(account, MockMvcRequestBuilders.get("/api/v1/me/weekly-reports/{week}", WEEK), 200);

    assertEquals("HIDDEN", view.get("aiStatus").asText());
    assertTrue(view.get("aiSections").isNull());
    assertEquals(2, view.get("picks").size());
  }

  @Test
  void 여러_주를_나눠_받는_사이_리포트가_바뀌어도_cursor가_깨지지_않고_주마다_hasLaterRuns를_계산한다() throws Exception {
    TestAccount account = createAccount();
    UUID consent = fixture.consent(account);
    // 지지난주(10-12 주) run은 동의 전에 시작해 AI 글은 미동의다.
    syncRun(account, null, at("2026-10-14T07:00"));
    assertEquals(1, scheduler.runTick(at("2026-10-19T03:05")));
    generatedReport(account, consent);
    // 지난주에만 늦은 run이 들어왔다.
    syncRun(account, consent, at("2026-10-25T07:00"));

    JsonNode first =
        send(
            account,
            MockMvcRequestBuilders.get("/api/v1/me/weekly-reports").param("limit", "1"),
            200);
    // 첫 페이지를 받은 뒤 이미 넘긴 주가 바뀌어 순번이 조회 상한을 넘는다.
    putRead(account, UUID.randomUUID(), "2026-10-26T00:10:00Z", 200, WEEK.minusWeeks(1));
    JsonNode second =
        send(
            account,
            MockMvcRequestBuilders.get("/api/v1/me/weekly-reports")
                .param("limit", "1")
                .param("cursor", first.get("nextCursor").asText()),
            200);
    JsonNode third =
        send(
            account,
            MockMvcRequestBuilders.get("/api/v1/me/weekly-reports")
                .param("cursor", second.get("nextCursor").asText()),
            200);

    assertTrue(first.get("hasMore").asBoolean());
    assertEquals("2026-10-12", first.get("items").get(0).get("weekStart").asText());
    assertFalse(first.get("items").get(0).get("hasLaterRuns").asBoolean());
    assertEquals("NO_CONSENT", first.get("items").get(0).get("aiStatus").asText());
    assertEquals("2026-10-19", second.get("items").get(0).get("weekStart").asText());
    assertTrue(second.get("items").get(0).get("hasLaterRuns").asBoolean());
    assertFalse(second.get("hasMore").asBoolean());
    assertEquals(1, third.get("items").size());
    assertEquals("2026-10-12", third.get("items").get(0).get("weekStart").asText());
    assertEquals("2026-10-26T00:10:00Z", third.get("items").get(0).get("readAt").asText());
  }

  // ---- 표본

  private TestAccount generatedReport() {
    TestAccount account = createAccount();
    generatedReport(account, fixture.consent(account));
    return account;
  }

  private void generatedReport(TestAccount account, UUID consent) {
    syncRun(account, consent, at("2026-10-21T07:00"));
    syncRun(account, consent, at("2026-10-22T07:00"));
    syncRun(account, consent, at("2026-10-24T07:00"));
    assertEquals(1, scheduler.runTick(MONDAY_0305));
    fake.enqueue(
        FakeScript.weekly(
            List.of("지난주에도 꾸준히 달렸어요."),
            List.of("가장 길게 달린 러닝이었어요."),
            List.of("페이스가 조금 흔들렸어요."),
            List.of("페이스가 고르게 유지됐어요.", "몸 상태도 괜찮았어요."),
            List.of("이번 주도 지금처럼 달려요.", "가볍게 시작해요.")));
    assertTrue(worker.runOnce());
  }

  private void syncRun(TestAccount account, @Nullable UUID consent, Instant startedAt) {
    UUID runId = UUID.randomUUID();
    LocalDate local = startedAt.atZone(SEOUL).toLocalDate();
    RunStart start =
        RunSamples.start(startedAt, consent, null)
            .withLocalDate(local)
            .withBelongingWeek(local.with(DayOfWeek.MONDAY));
    fixture.sync(
        account,
        fixture.item(runId, "start", start, 0),
        fixture.item(runId, "tracking", RunSamples.tracking(startedAt.plusSeconds(1800), true), 0),
        fixture.item(runId, "report", RunSamples.report(), 0));
    jdbc.update("UPDATE runs SET judgement_status = 'PASSED' WHERE id = ?", runId);
  }

  private JsonNode putRead(TestAccount account, UUID mutationId, String readAt, int status)
      throws Exception {
    return putRead(account, mutationId, readAt, status, WEEK);
  }

  private JsonNode putRead(
      TestAccount account, UUID mutationId, String readAt, int status, LocalDate week)
      throws Exception {
    return send(
        account,
        MockMvcRequestBuilders.put("/api/v1/me/weekly-reports/{week}/read", week)
            .contentType(MediaType.APPLICATION_JSON)
            .content(
                objectMapper.writeValueAsString(
                    Map.of("mutationId", mutationId.toString(), "readAt", readAt))),
        status);
  }

  private JsonNode send(TestAccount account, MockHttpServletRequestBuilder builder, int status)
      throws Exception {
    MvcResult result =
        mockMvc
            .perform(builder.header("Authorization", "Bearer " + account.accessToken()))
            .andReturn();
    assertEquals(
        status, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    CONTRACT.assertValid(result);
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private static Set<String> fieldNames(JsonNode node) {
    Set<String> names = new TreeSet<>();
    node.fieldNames().forEachRemaining(names::add);
    return names;
  }

  private static Instant at(String localDateTime) {
    return LocalDateTime.parse(localDateTime).atZone(SEOUL).toInstant();
  }
}
