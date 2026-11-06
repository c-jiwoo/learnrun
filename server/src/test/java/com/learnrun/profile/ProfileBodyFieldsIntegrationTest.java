package com.learnrun.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** 001 UserProfile 1.3.0 신장·성별(data-model 2절)을 {@code GET·PATCH /me/profile}로 읽고 쓴다. */
class ProfileBodyFieldsIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String PROFILE = "/api/v1/me/profile";

  private TestAccount account;

  @BeforeEach
  void signUp() {
    account = createAccount();
  }

  @Test
  @DisplayName("처음에는 신장·성별이 비어 있다")
  void defaults() {
    JsonNode fields = fields(get(account, PROFILE));

    assertTrue(fields.get("heightCm").isNull());
    assertTrue(fields.get("sex").isNull());
  }

  @Test
  @DisplayName("신장·성별을 PATCH하면 저장되고 다시 읽힌다")
  void patchesBodyFields() {
    long before = revision(get(account, PROFILE));

    MvcResult result = patchProfile(Map.of("heightCm", 172.5, "sex", "UNSPECIFIED"));

    assertEquals(200, result.getResponse().getStatus(), body(result));
    JsonNode fields = fields(get(account, PROFILE));
    assertEquals(172.5, fields.get("heightCm").asDouble());
    assertEquals("UNSPECIFIED", fields.get("sex").asText());
    assertEquals(before + 1, revision(get(account, PROFILE)));
  }

  @Test
  @DisplayName("경계값 100·250은 받고, 명시적 null은 삭제다")
  void acceptsBoundsAndClears() {
    assertEquals(200, patchProfile(Map.of("heightCm", 100)).getResponse().getStatus());
    assertEquals(200, patchProfile(Map.of("heightCm", 250.0)).getResponse().getStatus());
    patchProfile(Map.of("sex", "MALE"));

    Map<String, Object> clear = new LinkedHashMap<>();
    clear.put("heightCm", null);
    clear.put("sex", null);
    MvcResult result = patchProfile(clear);

    assertEquals(200, result.getResponse().getStatus(), body(result));
    JsonNode fields = fields(get(account, PROFILE));
    assertTrue(fields.get("heightCm").isNull());
    assertTrue(fields.get("sex").isNull());
  }

  @Test
  @DisplayName("신장·성별을 보내지 않으면 기존 값을 유지한다")
  void keepsFieldsWhenOmitted() {
    patchProfile(Map.of("heightCm", 180.3, "sex", "FEMALE"));

    MvcResult result = patchProfile(Map.of("friendNotificationPublic", true));

    assertEquals(200, result.getResponse().getStatus(), body(result));
    JsonNode fields = fields(get(account, PROFILE));
    assertEquals(180.3, fields.get("heightCm").asDouble());
    assertEquals("FEMALE", fields.get("sex").asText());
  }

  @Test
  @DisplayName("신장은 100~250·0.1 단위만, 성별은 정한 코드만 받는다")
  void rejectsInvalidValues() {
    assertInvalid(patchProfile(Map.of("heightCm", 99.9), false), "heightCm");
    assertInvalid(patchProfile(Map.of("heightCm", 250.1), false), "heightCm");
    assertInvalid(patchProfile(Map.of("heightCm", 170.05), false), "heightCm");
    assertInvalid(patchProfile(Map.of("heightCm", "170"), false), "heightCm");
    assertInvalid(patchProfile(Map.of("sex", "OTHER"), false), "sex");
    assertInvalid(patchProfile(Map.of("sex", 1), false), "sex");
    assertTrue(fields(get(account, PROFILE)).get("heightCm").isNull());
  }

  private void assertInvalid(MvcResult result, String field) {
    assertEquals(400, result.getResponse().getStatus(), body(result));
    JsonNode error = json(result).get("error");
    assertEquals("VALIDATION_FAILED", error.get("code").asText());
    assertEquals(field, error.at("/details/field").asText());
  }

  private MvcResult patchProfile(Map<String, Object> fields) {
    return patchProfile(fields, true);
  }

  private MvcResult patchProfile(Map<String, Object> fields, boolean checkRequest) {
    return call(
        account,
        patch(PROFILE),
        Map.of("mutationId", UUID.randomUUID(), "fields", fields),
        checkRequest);
  }

  private JsonNode fields(MvcResult result) {
    return json(result).at("/profile/fields");
  }

  private long revision(MvcResult result) {
    return json(result).at("/profile/revision").asLong();
  }

  @SneakyThrows
  private JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  @SneakyThrows
  private String body(MvcResult result) {
    return result.getResponse().getContentAsString();
  }
}
