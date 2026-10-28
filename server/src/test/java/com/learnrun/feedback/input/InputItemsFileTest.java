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

/** input-items-v1.json이 FeedbackInput 필드와 하나씩 맞고, 동의 문구 반영을 기다리는 항목이 목록 안에 있는지 본다(research R4). */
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

    assertEquals("input-items-v1", file.get("version").asText());
    assertEquals("AI_FEEDBACK", file.get("consentKind").asText());
    assertEquals(fields, keys);
    assertEquals(keys.size(), new LinkedHashSet<>(keys).size());
    file.get("items").forEach(item -> assertTrue(!item.get("label").asText().isBlank()));
  }

  @Test
  void 인터벌_다섯_항목은_001_동의_문구_1_1_0에_반영돼_대기_묶음이_없다() throws Exception {
    JsonNode file = read();
    Set<String> keys = new LinkedHashSet<>();
    file.get("items").forEach(item -> keys.add(item.get("key").asText()));

    // S15P31E104-279: AI_FEEDBACK 1.1.0(V36)이 인터벌 결과를 보내는 항목으로 적었으므로 대기 묶음을 지웠다(010 FR-008).
    assertEquals("1.1.0", file.get("consentTextVersion").asText());
    assertTrue(file.path("pendingConsentUpdate").isMissingNode());
    assertTrue(
        keys.containsAll(
            Set.of(
                "intervalFastAverageRatio",
                "intervalPassed",
                "intervalFinishedSegments",
                "intervalPlannedSegments",
                "intervalCompleted")));
  }

  private static JsonNode read() throws Exception {
    try (InputStream in =
        InputItemsFileTest.class.getResourceAsStream("/feedback/input-items-v1.json")) {
      return TestObjectMapper.instance.readTree(in);
    }
  }
}
