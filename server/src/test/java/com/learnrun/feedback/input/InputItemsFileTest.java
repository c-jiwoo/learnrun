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
  void 동의_문구_반영_대기_항목은_인터벌_다섯_개이고_모두_목록에_있다() throws Exception {
    JsonNode file = read();
    Set<String> keys = new LinkedHashSet<>();
    file.get("items").forEach(item -> keys.add(item.get("key").asText()));
    Set<String> pending = new LinkedHashSet<>();
    file.get("pendingConsentUpdate").get("keys").forEach(key -> pending.add(key.asText()));

    assertEquals(
        Set.of(
            "intervalFastAverageRatio",
            "intervalPassed",
            "intervalFinishedSegments",
            "intervalPlannedSegments",
            "intervalCompleted"),
        pending);
    assertTrue(keys.containsAll(pending));
  }

  private static JsonNode read() throws Exception {
    try (InputStream in =
        InputItemsFileTest.class.getResourceAsStream("/feedback/input-items-v1.json")) {
      return TestObjectMapper.instance.readTree(in);
    }
  }
}
