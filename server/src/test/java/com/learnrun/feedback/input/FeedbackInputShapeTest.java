package com.learnrun.feedback.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.run.FatigueSignalKind;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.RunKind;
import com.learnrun.support.TestObjectMapper;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/**
 * {@link FeedbackInput}의 필드가 010 openapi {@code FeedbackInput} schema와 정확히 같고, 개인 식별·위치·날짜를 담을 이름의
 * 필드가 없는지 본다. 입력 항목 목록(input-items)과의 대조와 금지 패턴 전수 검사는 US1 계약 테스트(T019)가 한다.
 */
class FeedbackInputShapeTest {
  private static final File OPENAPI = new File("../specs/010-ai-feedback/contracts/openapi.yaml");
  // camelCase 이름을 단어로 나눠 이 단어가 하나라도 있으면 막는다(cadenceLateSpm의 "lat"처럼 단어 일부는 보지 않는다).
  private static final Set<String> FORBIDDEN_WORDS =
      Set.of(
          "lat",
          "lng",
          "lon",
          "latitude",
          "longitude",
          "coord",
          "coordinates",
          "route",
          "point",
          "points",
          "name",
          "nickname",
          "email",
          "phone",
          "contact",
          "user",
          "account",
          "id",
          "device",
          "date",
          "timestamp",
          "started");

  private final ObjectMapper objectMapper = TestObjectMapper.instance;

  @Test
  void 직렬화한_키가_openapi_required와_같고_null도_키가_남는다() throws Exception {
    Map<String, Object> schema = feedbackInputSchema();
    @SuppressWarnings("unchecked")
    Set<String> required = new TreeSet<>((List<String>) schema.get("required"));
    @SuppressWarnings("unchecked")
    Set<String> properties =
        new TreeSet<>(((Map<String, Object>) schema.get("properties")).keySet());

    JsonNode json = objectMapper.valueToTree(minimal());

    assertEquals(required, properties);
    assertEquals(required, fieldNames(json));
    assertTrue(json.get("heartRateDriftPercent").isNull());
    assertEquals(Set.of("pain", "painAreas", "fatigue"), fieldNames(json.get("checkIn")));
    assertEquals(
        Set.of("kind", "startOffsetSec", "causes"), fieldNames(json.get("fatigueSignals").get(0)));
  }

  @Test
  void 개인_식별_위치_날짜를_담을_이름의_필드가_없다() {
    List<String> names = new ArrayList<>();
    for (var component : FeedbackInput.class.getRecordComponents()) {
      names.add(component.getName());
    }
    for (var component : FeedbackInput.CheckIn.class.getRecordComponents()) {
      names.add(component.getName());
    }
    for (var component : FeedbackInput.FatigueSignal.class.getRecordComponents()) {
      names.add(component.getName());
    }

    List<String> forbidden =
        names.stream()
            .filter(
                name ->
                    Arrays.stream(name.split("(?=[A-Z])"))
                        .map(word -> word.toLowerCase(Locale.ROOT))
                        .anyMatch(FORBIDDEN_WORDS::contains))
            .toList();
    assertEquals(List.of(), forbidden);
  }

  private static FeedbackInput minimal() {
    return new FeedbackInput(
        RunKind.MAINTENANCE,
        3,
        12,
        Axis.DURATION,
        1_200_000L,
        null,
        null,
        385.0,
        415.0,
        List.of(400.0, 398.0),
        172.0,
        174.0,
        169.0,
        3_100.0,
        1_200_000L,
        0.92,
        true,
        3,
        new FeedbackInput.CheckIn(false, List.of(), 2),
        List.of(
            new FeedbackInput.FatigueSignal(FatigueSignalKind.FATIGUE, 900, List.of("CADENCE"))),
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        Map.of(),
        null,
        FeedbackInput.Experience.CURRENT);
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> feedbackInputSchema() throws Exception {
    try (InputStream in = new FileInputStream(OPENAPI)) {
      Map<String, Object> root = new Yaml().load(in);
      Map<String, Object> components = (Map<String, Object>) root.get("components");
      Map<String, Object> schemas = (Map<String, Object>) components.get("schemas");
      return (Map<String, Object>) schemas.get("FeedbackInput");
    }
  }

  private static Set<String> fieldNames(JsonNode node) {
    Set<String> names = new TreeSet<>();
    node.fieldNames().forEachRemaining(names::add);
    return names;
  }
}
