package com.learnrun.feedback.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;

/** 설정 변경의 멱등성과 운영자 원문 비노출을 실제 인증·DB로 확인한다(T058). */
@SpringBootTest(properties = "operator.subjects[0]=settings-operator")
class FeedbackSettingsIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private TestAccount operator;

  @BeforeEach
  void prepare() {
    resetSettings();
    operator = createAccount();
    jdbc.update(
        "UPDATE users SET provider_subject = 'settings-operator' WHERE id = ?", operator.userId());
  }

  @AfterEach
  void resetSettings() {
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
      assertTrue(!response.getContentAsString().contains("settings-operator"));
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

  private org.springframework.mock.web.MockHttpServletResponse change(boolean enabled)
      throws Exception {
    var result =
        mockMvc
            .perform(
                put("/api/v1/admin/feedback/settings")
                    .header("Authorization", "Bearer " + operator.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        objectMapper.writeValueAsString(
                            Map.of("generationEnabled", enabled, "reason", "점검"))))
            .andReturn();
    if (result.getResolvedException() != null) {
      throw new AssertionError("설정 API 처리 실패", result.getResolvedException());
    }
    return result.getResponse();
  }
}
