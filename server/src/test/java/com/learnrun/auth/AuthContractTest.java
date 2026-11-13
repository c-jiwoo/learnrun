package com.learnrun.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresSpringTest;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** T083: 인증·계정·프로필 endpoint를 openapi.yaml 1.1.0과 대조한다. 요청·응답 본문은 call()이 모두 검사한다. */
class AuthContractTest extends EmbeddedPostgresSpringTest {
  @Test
  @DisplayName("POST auth challenges는 인증 없이 201과 nonce를 돌려준다")
  void createChallengeWithoutAuth() {
    MvcResult result = call(post(API + "/auth/challenges"), null, null, true);

    assertEquals(201, result.getResponse().getStatus());
    JsonNode body = json(result);
    assertTrue(body.get("nonce").asText().length() >= 32);
    assertTrue(Instant.parse(body.get("expiresAt").asText()).isAfter(clock.instant()));
  }

  @Test
  @DisplayName("POST auth google은 가입 뒤 TokenPair와 accountHint를 돌려준다")
  void signInReturnsTokenPair() {
    MvcResult result = signIn("google-contract", signup());

    assertEquals(200, result.getResponse().getStatus());
    JsonNode pair = json(result);
    assertEquals("Bearer", pair.get("tokenType").asText());
    assertEquals(900, pair.get("expiresIn").asInt());
    assertTrue(
        Pattern.compile("^[0-9a-f]{16}$").matcher(pair.get("accountHint").asText()).matches());
    assertNotEquals(pair.get("accessToken").asText(), pair.get("refreshToken").asText());
  }

  @Test
  @DisplayName("신규 계정이 signup 없이 로그인하면 409 SIGNUP_REQUIRED다")
  void signupRequired() {
    MvcResult result = signIn("google-new", null);

    assertEquals(409, result.getResponse().getStatus());
    assertEquals("SIGNUP_REQUIRED", errorCode(result));
  }

  @Test
  @DisplayName("GoogleSignIn에 모르는 필드가 있으면 400이다")
  void unknownFieldRejected() {
    JsonNode challenge = createChallenge();
    Map<String, Object> body =
        mapOf("challengeId", challenge.get("challengeId").asText(), "idToken", "x", "extra", true);

    MvcResult result = call(post(API + "/auth/google"), body, null, false);

    assertEquals(400, result.getResponse().getStatus());
    assertEquals("VALIDATION_FAILED", errorCode(result));
  }

  @Test
  @DisplayName("POST auth refresh는 새 TokenPair를 돌려준다")
  void refreshReturnsNewPair() {
    JsonNode pair = signedUp();

    MvcResult result = refresh(pair.get("refreshToken").asText());

    assertEquals(200, result.getResponse().getStatus());
    assertEquals(pair.get("userId").asText(), json(result).get("userId").asText());
    assertEquals(pair.get("accountHint").asText(), json(result).get("accountHint").asText());
  }

  @Test
  @DisplayName("POST auth logout은 204이고 인증이 필요하다")
  void logoutRequiresAuth() throws Exception {
    JsonNode pair = signedUp();

    assertEquals(401, call(post(API + "/auth/logout"), null, null, true).getResponse().getStatus());
    MvcResult result =
        call(post(API + "/auth/logout"), null, pair.get("accessToken").asText(), true);

    assertEquals(204, result.getResponse().getStatus());
    assertEquals("", result.getResponse().getContentAsString());
  }

  @Test
  @DisplayName("POST me deletion-challenges는 201과 확인 token을 돌려준다")
  void createDeletionChallenge() {
    JsonNode pair = signedUp();

    MvcResult result =
        call(post(API + "/me/deletion-challenges"), null, pair.get("accessToken").asText(), true);

    assertEquals(201, result.getResponse().getStatus());
    JsonNode body = json(result);
    assertTrue(!body.get("confirmationToken").asText().isBlank());
    assertEquals(clock.instant().plusSeconds(300), Instant.parse(body.get("expiresAt").asText()));
  }

  @Test
  @DisplayName("DELETE me는 확인 token 헤더를 받아 202 DeletionReceipt를 돌려준다")
  void deleteReturnsReceipt() {
    JsonNode pair = signedUp();
    String access = pair.get("accessToken").asText();
    String token =
        json(call(post(API + "/me/deletion-challenges"), null, access, true))
            .get("confirmationToken")
            .asText();

    MvcResult result =
        call(delete(API + "/me").header("X-Deletion-Confirmation", token), null, access, true);

    assertEquals(202, result.getResponse().getStatus());
    JsonNode receipt = json(result);
    assertEquals(clock.instant(), Instant.parse(receipt.get("deletionRequestedAt").asText()));
    assertEquals(
        clock.instant().plus(Duration.ofDays(30)), Instant.parse(receipt.get("purgeAt").asText()));
  }

  @Test
  @DisplayName("DELETE me에 확인 헤더가 없으면 400이다")
  void deleteWithoutHeader() {
    JsonNode pair = signedUp();

    MvcResult result = call(delete(API + "/me"), null, pair.get("accessToken").asText(), true);

    assertEquals(400, result.getResponse().getStatus());
  }

  @Test
  @DisplayName("기록 초기화는 201 확인 token 뒤 200 DataResetReceipt를 돌려주고 로그인 응답에 dataResetAt이 생긴다")
  void dataResetReturnsReceipt() {
    String subject = "google-contract-reset";
    JsonNode pair = signedUp(subject, signup());
    String access = pair.get("accessToken").asText();
    assertTrue(pair.get("dataResetAt").isNull());
    MvcResult challenge = call(post(API + "/me/data-reset-challenges"), null, access, true);
    assertEquals(201, challenge.getResponse().getStatus());
    String token = json(challenge).get("confirmationToken").asText();

    MvcResult result =
        call(
            post(API + "/me/data-reset").header("X-Reset-Confirmation", token), null, access, true);

    assertEquals(200, result.getResponse().getStatus());
    Instant resetAt = Instant.parse(json(result).get("resetAt").asText());
    assertEquals(clock.instant(), resetAt);
    JsonNode login = json(signIn(subject, null));
    assertEquals(resetAt, Instant.parse(login.get("dataResetAt").asText()));
  }

  @Test
  @DisplayName("기록 초기화에 확인 헤더가 없으면 400, 틀린 token이면 422다")
  void dataResetRejectsMissingOrWrongToken() {
    String access = signedUp().get("accessToken").asText();

    MvcResult missing = call(post(API + "/me/data-reset"), null, access, true);
    MvcResult wrong =
        call(
            post(API + "/me/data-reset").header("X-Reset-Confirmation", "wrong"),
            null,
            access,
            true);

    assertEquals(400, missing.getResponse().getStatus());
    assertEquals(422, wrong.getResponse().getStatus());
    assertEquals("DATA_RESET_CONFIRMATION_INVALID", errorCode(wrong));
  }

  @Test
  @DisplayName("GET me profile은 첫 사용자의 defaultPhonePosition을 null로 돌려준다")
  void firstProfile() {
    JsonNode pair = signedUp();

    MvcResult result = call(get(API + "/me/profile"), null, pair.get("accessToken").asText(), true);

    assertEquals(200, result.getResponse().getStatus());
    JsonNode view = json(result);
    assertEquals(pair.get("userId").asText(), view.get("user").get("id").asText());
    assertEquals("ACTIVE", view.get("user").get("status").asText());
    assertTrue(view.get("user").get("deletionRequestedAt").isNull());
    JsonNode fields = view.get("profile").get("fields");
    assertEquals("러너", fields.get("nickname").asText());
    assertTrue(fields.has("defaultPhonePosition") && fields.get("defaultPhonePosition").isNull());
    assertEquals("PHONE", fields.get("defaultRunMode").asText());
    assertFalse(fields.has("autoPause"));
    assertEquals(0, view.get("profile").get("revision").asLong());
  }

  @Test
  @DisplayName("PATCH me profile은 defaultPhonePosition null을 받아 값을 지운다")
  void patchNullClearsValue() {
    String access = signedUp().get("accessToken").asText();
    patchProfile(access, Map.of("defaultPhonePosition", "ARMBAND"));

    MvcResult result = patchProfile(access, mapOf("defaultPhonePosition", null));

    assertEquals(200, result.getResponse().getStatus());
    JsonNode profile = json(result).get("profile");
    assertTrue(profile.get("fields").get("defaultPhonePosition").isNull());
    assertEquals(2, profile.get("revision").asLong());
  }

  @Test
  @DisplayName("PATCH me profile은 생략한 필드를 유지하고 명시적 null만 지운다")
  void patchKeepsOmittedFields() {
    String access = signedUp().get("accessToken").asText();
    patchProfile(
        access,
        mapOf(
            "currentWeightKg",
            70.5,
            "birthYear",
            1990,
            "notificationTime",
            "07:30:00",
            "notificationDays",
            List.of(1, 3)));

    JsonNode fields =
        json(patchProfile(access, mapOf("currentWeightKg", null, "nickname", "새이름")))
            .get("profile")
            .get("fields");

    assertTrue(fields.get("currentWeightKg").isNull());
    assertEquals(1990, fields.get("birthYear").asInt());
    assertEquals("07:30:00", fields.get("notificationTime").asText());
    assertEquals(
        List.of(1, 3),
        StreamSupport.stream(fields.get("notificationDays").spliterator(), false)
            .map(JsonNode::asInt)
            .toList());
    assertEquals("새이름", fields.get("nickname").asText());
    JsonNode user = json(call(get(API + "/me/profile"), null, access, true)).get("user");
    assertEquals("새이름", user.get("nickname").asText());
  }

  @Test
  @DisplayName("PATCH me profile watchConnected는 다른 필드를 유지한 채 Profile.watchConnected를 바꾼다")
  void patchWatchConnected() {
    String access = signedUp().get("accessToken").asText();
    patchProfile(access, Map.of("weeklyReportNotificationReceive", false));

    JsonNode connected = json(patchProfile(access, Map.of("watchConnected", true))).get("profile");
    JsonNode other =
        json(patchProfile(access, Map.of("weeklyReportNotificationReceive", true))).get("profile");
    JsonNode disconnected =
        json(patchProfile(access, Map.of("watchConnected", false))).get("profile");

    assertTrue(connected.get("watchConnected").asBoolean());
    assertFalse(connected.get("fields").get("weeklyReportNotificationReceive").asBoolean());
    assertFalse(connected.get("fields").has("watchConnected"));
    assertTrue(other.get("watchConnected").asBoolean());
    assertFalse(disconnected.get("watchConnected").asBoolean());
  }

  @Test
  @DisplayName("PATCH me profile watchConnected null은 400이다")
  void patchWatchConnectedNull() {
    String access = signedUp().get("accessToken").asText();

    MvcResult result =
        patchProfile(access, mapOf("watchConnected", null), UUID.randomUUID(), false);

    assertEquals(400, result.getResponse().getStatus());
  }

  @Test
  @DisplayName("PATCH me profile 같은 mutationId 재전송은 다시 적용하지 않는다")
  void duplicateMutationIsNotReapplied() {
    String access = signedUp().get("accessToken").asText();
    UUID mutationId = UUID.randomUUID();
    JsonNode first =
        json(
            patchProfile(
                access, Map.of("weeklyReportNotificationReceive", false), mutationId, true));

    JsonNode again =
        json(
            patchProfile(
                access, Map.of("weeklyReportNotificationReceive", false), mutationId, true));

    assertEquals(
        first.get("profile").get("revision").asLong(),
        again.get("profile").get("revision").asLong());
    assertEquals(1, again.get("profile").get("revision").asLong());
  }

  @Test
  @DisplayName("스테이지가 없으면 온보딩 뒤에도 축·목표·주간 빈도를 바로 바꾼다")
  void reservedFieldsWithoutStage() {
    String access = signedUp().get("accessToken").asText();
    assertEquals(200, patchProfile(access, recordOnboarding()).getResponse().getStatus());

    MvcResult result =
        patchProfile(
            access,
            mapOf(
                "axis",
                "DURATION",
                "goal",
                mapOf("axis", "DURATION", "durationMs", 1_800_000L),
                "weeklyFrequency",
                4));

    assertEquals(200, result.getResponse().getStatus());
    JsonNode fields = json(result).get("profile").get("fields");
    assertEquals("DURATION", fields.get("axis").asText());
    assertEquals(4, fields.get("weeklyFrequency").asInt());
  }

  @Test
  @DisplayName("스테이지가 있으면 주간 빈도 직접 변경만 422 RESERVATION_REQUIRED다")
  void weeklyFrequencyLockedWithStage() {
    String access = signedUp().get("accessToken").asText();
    assertEquals(200, patchProfile(access, recordOnboarding()).getResponse().getStatus());
    givenStage(access);

    MvcResult frequency = patchProfile(access, Map.of("weeklyFrequency", 4));
    MvcResult goal =
        patchProfile(
            access,
            mapOf(
                "targetDistanceMeters",
                3000.0,
                "goal",
                mapOf("axis", "RECORD", "distanceMeters", 3000.0)));
    MvcResult axis =
        patchProfile(
            access,
            mapOf("axis", "DURATION", "goal", mapOf("axis", "DURATION", "durationMs", 1_800_000L)));

    assertEquals(422, frequency.getResponse().getStatus());
    assertEquals("RESERVATION_REQUIRED", errorCode(frequency));
    assertEquals("weeklyFrequency", json(frequency).at("/error/details/field").asText());
    assertEquals(200, goal.getResponse().getStatus());
    assertEquals(200, axis.getResponse().getStatus());
    JsonNode fields =
        json(call(get(API + "/me/profile"), null, access, true)).get("profile").get("fields");
    assertEquals("DURATION", fields.get("axis").asText());
    assertEquals(3, fields.get("weeklyFrequency").asInt());
  }

  private static Map<String, Object> recordOnboarding() {
    return mapOf(
        "experience",
        "NEW",
        "axis",
        "RECORD",
        "targetDistanceMeters",
        5000.0,
        "goal",
        mapOf("axis", "RECORD", "distanceMeters", 5000.0),
        "weeklyFrequency",
        3);
  }

  // 첫 측정 달리기·측정 결과·스테이지 상태를 직접 넣는다(외래 키 순서).
  private void givenStage(String access) {
    UUID userId =
        UUID.fromString(
            json(call(get(API + "/me/profile"), null, access, true)).at("/user/id").asText());
    UUID runId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id, local_date, belonging_week,
            start_snapshot, updated_at)
        VALUES (?, ?, '1.1.0', 'ASSESSMENT', 'PHONE', TIMESTAMPTZ '2026-10-19 00:00:00+00', 'Asia/Seoul', DATE '2026-10-19',
            DATE '2026-10-19', '{}', now())""",
        runId,
        userId);
    UUID measurementId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms, distance_meters, end_reason,
            perceived_exertion, valid, measured_at, axis, revision, updated_at)
        VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 600000, 1500, 'USER', 3, true, now(), 'RECORD', 1, now())""",
        measurementId,
        userId,
        runId);
    jdbc.update(
        """
        INSERT INTO stage_states (user_id, current_stage_number, reached_at, axis, maintenance_goal, challenge_goal, target_pace,
            ladder_id, first_stage_number, first_stage_goal, assessment_id, weekly_completed_runs, belonging_week, revision, updated_at)
        VALUES (?, 1, now(), 'DURATION', '{"axis":"DURATION","durationMs":600000}', NULL, '{"fastSecPerKm":360,"slowSecPerKm":480}',
            ?, 1, '{"axis":"DURATION","durationMs":600000}', ?, 0, DATE '2026-10-19', 1, now())""",
        userId,
        UUID.randomUUID(),
        measurementId);
  }

  @Test
  @DisplayName("PATCH me profile에 null을 허용하지 않는 필드의 null은 400이다")
  void nullForNonNullableField() {
    String access = signedUp().get("accessToken").asText();

    MvcResult result =
        patchProfile(
            access, mapOf("weeklyReportNotificationReceive", null), UUID.randomUUID(), false);

    assertEquals(400, result.getResponse().getStatus());
    assertEquals("VALIDATION_FAILED", errorCode(result));
  }

  private MvcResult patchProfile(String access, Map<String, Object> fields) {
    return patchProfile(access, fields, UUID.randomUUID(), true);
  }

  private MvcResult patchProfile(
      String access, Map<String, Object> fields, UUID mutationId, boolean checkRequest) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("mutationId", mutationId.toString());
    body.put("fields", fields);
    return call(patch(API + "/me/profile"), body, access, checkRequest);
  }

  // 넣은 순서를 지키고 null 값도 받는다(Map.of는 둘 다 안 됨).
  private static Map<String, Object> mapOf(Object... pairs) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      map.put((String) pairs[i], pairs[i + 1]);
    }
    return map;
  }
}
