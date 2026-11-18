package com.learnrun.feedback.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.TestObjectMapper;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * input-items-v4.json(018 US7에서 v1에 추천 사유 두 항목, T118에서 결과 수준 안내, T128에서 배치 근거를 더함)이 FeedbackInput
 * 필드와 하나씩 맞고, 동의 문구 반영을 기다리는 항목이 목록 안에 있는지 본다(research R4).
 */
class InputItemsFileTest {
  @Test
  void 항목_키가_FeedbackInput_필드와_같은_순서로_하나씩_있다() throws Exception {
    JsonNode file = read();
    List<String> keys = new ArrayList<>();
    file.get("items").forEach(item -> keys.add(item.get("key").asText()));
    List<String> fields =
        Arrays.stream(FeedbackInput.class.getRecordComponents())
            .map(component -> component.getName())
            .toList();

    assertEquals("input-items-v4", file.get("version").asText());
    assertEquals("AI_FEEDBACK", file.get("consentKind").asText());
    assertEquals(fields, keys);
    assertEquals(keys.size(), new LinkedHashSet<>(keys).size());
    file.get("items").forEach(item -> assertTrue(!item.get("label").asText().isBlank()));
  }

  @Test
  void 동의_문구_1_1_0에_맞춰_대기_묶음이_없고_인터벌_항목은_보내지_않는다() throws Exception {
    JsonNode file = read();
    Set<String> keys = new LinkedHashSet<>();
    file.get("items").forEach(item -> keys.add(item.get("key").asText()));

    // S15P31E104-279: AI_FEEDBACK 1.1.0(V36)에 맞춰 대기 묶음을 지웠다(010 FR-008).
    // 인터벌 러닝 제거(2026-11-05)로 인터벌 항목은 뺐다. 동의한 항목보다 적게 보내므로 동의 문구는 그대로 둔다.
    assertEquals("1.1.0", file.get("consentTextVersion").asText());
    assertTrue(file.path("pendingConsentUpdate").isMissingNode());
    assertTrue(keys.stream().noneMatch(key -> key.startsWith("interval")));
  }

  private static JsonNode read() throws Exception {
    try (InputStream in =
        InputItemsFileTest.class.getResourceAsStream("/feedback/input-items-v4.json")) {
      return TestObjectMapper.instance.readTree(in);
    }
  }
}
