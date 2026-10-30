package com.learnrun.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.auth.DataResetGuard;
import com.learnrun.run.RunSamples;
import com.learnrun.support.EmbeddedPostgresSpringTest;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * T203·T204(001 US7, FR-036): 기록 초기화 뒤 기기에 남은 이전 변경이 다시 올라와도 서버 데이터가 되살아나지 않는지 확인한다. 초기화 전에 시작한
 * run의 start·report는 항목 거절되고, 이전 초기화 시각을 헤더로 보낸 변경은 409 {@code DATA_RESET_STALE}이다.
 */
class DataResetStaleWriteIntegrationTest extends EmbeddedPostgresSpringTest {
  private static final String RUNS = API + "/me/runs:sync";

  @Test
  @DisplayName("초기화 뒤 이전 runId의 start·tracking·report를 다시 보내도 거절되고 run이 다시 생기지 않는다")
  void staleRunBatchIsRejected() {
    JsonNode pair = signedUp("google-stale-runs", signup());
    String access = pair.get("accessToken").asText();
    UUID owner = UUID.fromString(pair.get("userId").asText());
    UUID runId = UUID.randomUUID();
    ObjectNode batch =
        RunSamples.batch(
            objectMapper,
            RunSamples.item(objectMapper, runId, "start", RunSamples.start()),
            RunSamples.item(objectMapper, runId, "tracking", RunSamples.tracking()),
            RunSamples.item(objectMapper, runId, "report", RunSamples.report()));
    JsonNode first = json(call(post(RUNS), batch, access, true));
    assertEquals("APPLIED", first.get("results").get(0).get("status").asText(), first.toString());
    clock.advance(Duration.ofMinutes(1));
    reset(access);

    // 이 기능 전 앱처럼 헤더 없이 같은 mutation을 다시 보낸다. mutation 영수증도 지워져 새로 처리한다.
    JsonNode again = json(call(post(RUNS), batch, access, true));

    JsonNode start = again.get("results").get(0);
    assertEquals("REJECTED", start.get("status").asText(), again.toString());
    assertEquals("DATA_RESET_STALE", start.get("error").get("error").get("code").asText());
    for (int i = 1; i < 3; i++) {
      JsonNode item = again.get("results").get(i);
      assertEquals("REJECTED", item.get("status").asText());
      assertEquals("NOT_FOUND", item.get("error").get("error").get("code").asText());
    }
    // report만 새 mutation으로 보내도 run이 없어 반영되지 않는다.
    JsonNode reportOnly =
        json(
            call(
                post(RUNS),
                RunSamples.batch(
                    objectMapper,
                    RunSamples.item(objectMapper, runId, "report", RunSamples.report(), 1)),
                access,
                true));
    assertEquals("REJECTED", reportOnly.get("results").get(0).get("status").asText());
    assertEquals(0, count("runs", owner));
    assertEquals(0, count("change_log", owner));
  }

  @Test
  @DisplayName("초기화 전 시각을 헤더로 보낸 변경은 409 DATA_RESET_STALE이고, 지금 시각을 보내면 받는다")
  void staleHeaderIsRejected() {
    JsonNode pair = signedUp("google-stale-header", signup());
    String access = pair.get("accessToken").asText();
    UUID owner = UUID.fromString(pair.get("userId").asText());
    // 초기화하기 전에는 none이 지금 상태와 같다.
    assertEquals(200, patchWeight(access, DataResetGuard.NONE).getResponse().getStatus());
    String resetAt = json(reset(access)).get("resetAt").asText();

    MvcResult stale = patchWeight(access, DataResetGuard.NONE);
    MvcResult staleRuns =
        call(
            withHeader(post(RUNS), DataResetGuard.NONE),
            RunSamples.batch(
                objectMapper,
                RunSamples.item(objectMapper, UUID.randomUUID(), "start", RunSamples.start())),
            access,
            true);
    MvcResult read =
        call(withHeader(get(API + "/me/profile"), DataResetGuard.NONE), null, access, true);
    MvcResult current = patchWeight(access, resetAt);
    MvcResult legacy = patchWeight(access, null);

    assertEquals(409, stale.getResponse().getStatus());
    assertEquals("DATA_RESET_STALE", errorCode(stale));
    assertEquals(409, staleRuns.getResponse().getStatus());
    assertEquals("DATA_RESET_STALE", errorCode(staleRuns));
    assertEquals(0, count("runs", owner));
    assertEquals(200, read.getResponse().getStatus());
    assertEquals(200, current.getResponse().getStatus());
    assertEquals(200, legacy.getResponse().getStatus());
  }

  @Test
  @DisplayName("헤더가 어긋나도 계정 삭제 확정은 받는다")
  void deletionIgnoresResetHeader() {
    JsonNode pair = signedUp("google-stale-delete", signup());
    String access = pair.get("accessToken").asText();
    reset(access);
    String token =
        json(call(post(API + "/me/deletion-challenges"), null, access, true))
            .get("confirmationToken")
            .asText();

    MvcResult deleted =
        call(
            withHeader(delete(API + "/me"), DataResetGuard.NONE)
                .header("X-Deletion-Confirmation", token),
            null,
            access,
            true);

    assertEquals(202, deleted.getResponse().getStatus());
  }

  @Test
  @DisplayName("헤더를 서버 값과 맞춘 run start는 기기 시계가 느려 시작 시각이 앞서도 받는다")
  void matchingHeaderSkipsStartedAtCheck() {
    JsonNode pair = signedUp("google-stale-slow-clock", signup());
    String access = pair.get("accessToken").asText();
    String resetAt = json(reset(access)).get("resetAt").asText();

    JsonNode result =
        json(
            call(
                withHeader(post(RUNS), resetAt),
                RunSamples.batch(
                    objectMapper,
                    RunSamples.item(objectMapper, UUID.randomUUID(), "start", RunSamples.start())),
                access,
                true));

    assertEquals("APPLIED", result.get("results").get(0).get("status").asText(), result.toString());
  }

  @Test
  @DisplayName("헤더 없는 이전 앱 요청은 초기화 10분 전까지의 시작은 받고 그보다 앞선 시작은 거절한다")
  void legacyStartUsesClockTolerance() {
    JsonNode pair = signedUp("google-stale-tolerance", signup());
    String access = pair.get("accessToken").asText();
    Instant resetAt = Instant.parse(json(reset(access)).get("resetAt").asText());

    JsonNode near = sync(access, RunSamples.start(resetAt.minus(Duration.ofMinutes(9))));
    JsonNode far = sync(access, RunSamples.start(resetAt.minus(Duration.ofMinutes(11))));

    assertEquals("APPLIED", near.get("results").get(0).get("status").asText(), near.toString());
    assertEquals("REJECTED", far.get("results").get(0).get("status").asText());
    assertEquals(
        "DATA_RESET_STALE",
        far.get("results").get(0).get("error").get("error").get("code").asText());
  }

  private JsonNode sync(String access, Object start) {
    return json(
        call(
            post(RUNS),
            RunSamples.batch(
                objectMapper, RunSamples.item(objectMapper, UUID.randomUUID(), "start", start)),
            access,
            true));
  }

  private MvcResult reset(String access) {
    MvcResult challenge = call(post(API + "/me/data-reset-challenges"), null, access, true);
    String token = json(challenge).get("confirmationToken").asText();
    MvcResult result =
        call(
            post(API + "/me/data-reset").header("X-Reset-Confirmation", token), null, access, true);
    assertEquals(200, result.getResponse().getStatus());
    return result;
  }

  private MvcResult patchWeight(String access, @Nullable String resetHeader) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("mutationId", UUID.randomUUID().toString());
    body.put("fields", Map.of("currentWeightKg", 60.5));
    return call(withHeader(patch(API + "/me/profile"), resetHeader), body, access, true);
  }

  private MockHttpServletRequestBuilder withHeader(
      MockHttpServletRequestBuilder builder, @Nullable String value) {
    return value == null ? builder : builder.header(DataResetGuard.HEADER, value);
  }
}
