package com.learnrun.assessment;

import static com.learnrun.stage.FoundationSamples.measurement;
import static com.learnrun.stage.FoundationSamples.mutation;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.stage.MeasurementResult;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T013: 측정 결과가 참조하는 run은 같은 사용자의 ASSESSMENT run이어야 한다(research R14).
 *
 * <p>이 검사는 001 {@code FoundationTransitions}가 003 hook보다 먼저 {@code RUN_NOT_FOUND}로 막는다. 003 계약의
 * {@code ASSESSMENT_RUN_REQUIRED}와 이름이 달라 tasks.md 협의 사항에 적어 두었다.
 */
class MeasurementValidationPolicyTest extends EmbeddedPostgresIntegrationTest {
  private static final String SYNC = "/api/v1/me/foundation:sync";

  @Test
  @DisplayName("스테이지 달리기를 참조하는 측정 결과는 422다")
  void rejectsStageRun() {
    TestAccount account = createAccount();
    UUID runId =
        insertRun(
            account.userId(),
            "MAINTENANCE",
            Instant.parse("2026-10-12T00:00:00Z"),
            "PENDING",
            null,
            null);

    assertRunRequired(account, measurement(runId));
  }

  @Test
  @DisplayName("다른 사용자의 측정 run을 참조하면 422다")
  void rejectsForeignRun() {
    TestAccount owner = createAccount();
    TestAccount other = createAccount();
    UUID foreignRun = insertRun(other.userId());

    assertRunRequired(owner, measurement(foreignRun));
  }

  @Test
  @DisplayName("없는 run을 참조하면 422다")
  void rejectsMissingRun() {
    TestAccount account = createAccount();

    assertRunRequired(account, measurement(UUID.randomUUID()));
  }

  @Test
  @DisplayName("같은 사용자의 측정 run을 참조하면 받는다")
  void acceptsOwnAssessmentRun() {
    TestAccount account = createAccount();
    UUID runId = insertRun(account.userId());

    MvcResult result =
        post(account, SYNC, mutation(0).withMeasurements(List.of(measurement(runId))));

    assertEquals(200, result.getResponse().getStatus(), body(result));
  }

  private void assertRunRequired(TestAccount account, MeasurementResult m) {
    MvcResult result = post(account, SYNC, mutation(0).withMeasurements(List.of(m)));

    assertEquals(422, result.getResponse().getStatus(), body(result));
    JsonNode error = json(result).get("error");
    assertEquals("INVALID_TRANSITION", error.get("code").asText());
    assertEquals("RUN_NOT_FOUND", error.get("details").get("reason").asText());
    assertEquals(0, count(account));
  }

  private int count(TestAccount account) {
    Integer rows =
        jdbc.queryForObject(
            "SELECT count(*) FROM measurement_results WHERE user_id = ?",
            Integer.class,
            account.userId());
    return rows == null ? 0 : rows;
  }

  @SneakyThrows
  private String body(MvcResult result) {
    return result.getResponse().getContentAsString();
  }

  @SneakyThrows
  private JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
