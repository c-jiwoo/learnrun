package com.learnrun.feedback.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.learnrun.admin.auth.OperatorTokenService;
import com.learnrun.feedback.application.FeedbackSettingsService;
import com.learnrun.feedback.application.InputItemsVersionGuard;
import com.learnrun.shared.error.ApiException;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import java.time.Clock;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

/** 설정 변경의 멱등성과 운영자 원문 비노출을 실제 인증·DB로 확인한다(T058). */
class FeedbackSettingsIntegrationTest extends EmbeddedPostgresIntegrationTest {
  @Autowired OperatorTokenService tokens;
  @Autowired Clock clock;
  @Autowired FeedbackSettingsService settings;
  private String operator;

  @BeforeEach
  void prepare() {
    resetSettings();
    operator = FeedbackOperatorFixture.token(jdbc, tokens, clock);
  }

  @AfterEach
  void resetSettings() {
    jdbc.update("DELETE FROM consent_documents WHERE text_version = 'resume-guard-test'");
    jdbc.update("UPDATE feedback_settings SET generation_enabled = true, reason = NULL");
  }

  @Test
  void 중지와_재개를_이력에_남기고_같은_설정의_반복은_중복_기록하지_않는다() throws Exception {
    long before = jdbc.queryForObject("SELECT count(*) FROM feedback_settings_history", Long.class);
    for (int i = 0; i < 2; i++) {
      var response = change(false);
      assertEquals(200, response.getStatus(), response.getContentAsString());
      assertEquals(
          false,
          objectMapper
              .readTree(response.getContentAsString())
              .get("generationEnabled")
              .asBoolean());
      assertTrue(!response.getContentAsString().contains(FeedbackOperatorFixture.SUBJECT));
    }
    assertEquals(
        before + 1,
        jdbc.queryForObject("SELECT count(*) FROM feedback_settings_history", Long.class));
    assertTrue(
        jdbc.queryForObject("SELECT changed_by FROM feedback_settings", String.class)
            .matches("[0-9a-f]{64}"));
    assertEquals(200, change(true).getStatus());
    assertEquals(
        before + 2,
        jdbc.queryForObject("SELECT count(*) FROM feedback_settings_history", Long.class));
  }

  @Test
  void 서비스_직접_재개도_버전이_다르면_거부하고_설정과_이력을_보존한다() throws Exception {
    assertEquals(200, change(false).getStatus());
    var before = jdbc.queryForMap("SELECT * FROM feedback_settings");
    long history =
        jdbc.queryForObject("SELECT count(*) FROM feedback_settings_history", Long.class);
    jdbc.update(
        """
        INSERT INTO consent_documents(kind, text_version, effective_at, required_for_signup, body)
        VALUES ('AI_FEEDBACK', 'resume-guard-test', now() - interval '1 second', true, '재개 검사 테스트')
        """);
    ApiException error = assertThrows(ApiException.class, () -> settings.enable("재개", "test"));
    assertEquals(InputItemsVersionGuard.REASON, error.getCode());
    assertEquals(409, change(true).getStatus());
    assertEquals(before, jdbc.queryForMap("SELECT * FROM feedback_settings"));
    assertEquals(
        history, jdbc.queryForObject("SELECT count(*) FROM feedback_settings_history", Long.class));
    jdbc.update("DELETE FROM consent_documents WHERE text_version = 'resume-guard-test'");
    assertEquals(200, change(true).getStatus());
    assertEquals(
        history + 1,
        jdbc.queryForObject("SELECT count(*) FROM feedback_settings_history", Long.class));
  }

  private org.springframework.mock.web.MockHttpServletResponse change(boolean enabled)
      throws Exception {
    var result =
        mockMvc
            .perform(
                put("/api/v1/admin/feedback/settings")
                    .header("Authorization", "Bearer " + operator)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(
                            Map.of("generationEnabled", enabled, "reason", "점검"))))
            .andReturn();
    if (result.getResolvedException() != null
        && !(result.getResolvedException() instanceof ApiException)) {
      throw new AssertionError("설정 API 처리 실패", result.getResolvedException());
    }
    return result.getResponse();
  }
}
