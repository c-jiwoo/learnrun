package com.learnrun.admin.system;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.admin.AdminApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/** 016 T033: 시스템 정보는 운영자만 보고, 배포 커밋과 바로가기를 설정에서 읽는다. */
@TestPropertySource(properties = "learnrun.admin.build-commit=0123abcd")
class SystemInfoControllerTest extends AdminApiTest {

  @Test
  void 배포_커밋과_바로가기를_보여_준다() {
    MvcResult result = admin(get(ADMIN + "/system"), operatorToken());

    assertEquals(200, result.getResponse().getStatus());
    JsonNode body = json(result);
    assertEquals("0123abcd", body.get("buildCommit").asText());
    assertEquals("http://k15e104:3001", body.get("grafanaUrl").asText());
    assertEquals("http://k15e104:8081/jenkins/", body.get("jenkinsUrl").asText());
  }

  @Test
  void 운영자가_아니면_401이다() {
    assertEquals(401, admin(get(ADMIN + "/system"), null).getResponse().getStatus());
  }
}
