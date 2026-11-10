package com.learnrun.feedback.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.feedback.port.ResponseFormat;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.lang.Nullable;

/**
 * provider 응답 본문을 prompt가 요구한 {@link ResponseFormat}대로 읽는다(010 contracts/feedback-provider.md 규칙 4,
 * 018 contracts/feedback-provider.md 1.1.0). 모델이 JSON 앞뒤에 말을 붙여도 첫 {@code {}부터 마지막 {@code }}까지를
 * 읽는다. 찾지 못하거나 모양이 다르면 null이고, validator가 FORMAT으로 탈락시킨다. 개수·길이·내용·키 이름은 여기서 보지 않는다.
 */
public final class ProviderOutputParser {
  private static final List<String> SECTION_KEYS = List.of("good", "shortfall", "next");

  private final ObjectMapper objectMapper;

  public ProviderOutputParser(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Nullable
  public ProviderOutput parse(@Nullable String raw, ResponseFormat format) {
    JsonNode root = jsonObject(raw);
    if (root == null) {
      return null;
    }
    return switch (format) {
      case JSON_SENTENCES -> sentences(root);
      case JSON_SECTIONS -> sections(root);
      case JSON_WEEKLY -> weekly(root);
    };
  }

  /** {@code {sentences, nextAction}}. */
  @Nullable
  private static ProviderOutput.Sentences sentences(JsonNode root) {
    List<String> sentences = strings(root.get("sentences"));
    if (sentences == null) {
      return null;
    }
    NextAction nextAction = nextAction(root);
    return nextAction == null ? null : new ProviderOutput.Sentences(sentences, nextAction.value());
  }

  /**
   * {@code {sections: {good, shortfall, next}, nextAction, recommendationReason?}}. 다른 이름의 키도 키 집합에
   * 남겨 validator가 보게 한다.
   */
  @Nullable
  private static ProviderOutput.Sections sections(JsonNode root) {
    JsonNode sections = root.get("sections");
    if (sections == null || !sections.isObject()) {
      return null;
    }
    for (String key : SECTION_KEYS) {
      JsonNode value = sections.get(key);
      if (value != null && !value.isTextual()) {
        return null;
      }
    }
    NextAction nextAction = nextAction(root);
    if (nextAction == null) {
      return null;
    }
    Set<String> keys = new LinkedHashSet<>();
    for (Iterator<String> names = sections.fieldNames(); names.hasNext(); ) {
      keys.add(names.next());
    }
    return new ProviderOutput.Sections(
        text(sections, "good"),
        text(sections, "shortfall"),
        text(sections, "next"),
        nextAction.value(),
        keys,
        optionalText(root, "recommendationReason"));
  }

  /** 문자열이면 그 값, 없거나 null이거나 다른 타입이면 null. 선택 항목이라 모양 오류로 보지 않는다. */
  @Nullable
  private static String optionalText(JsonNode object, String key) {
    JsonNode value = object.get(key);
    return value != null && value.isTextual() ? value.asText() : null;
  }

  /**
   * {@code {summary, picks: {best, worst}, trends, plan}}. picks가 없거나 null이면 {@code
   * picksPresent=false}이고, picks 안의 best·worst는 없거나 빈 배열이면 null이다. 둘 다 null이면 {@code
   * picksPresent=false}다.
   */
  @Nullable
  private static ProviderOutput.Weekly weekly(JsonNode root) {
    List<String> summary = strings(root.get("summary"));
    List<String> trends = strings(root.get("trends"));
    List<String> plan = strings(root.get("plan"));
    if (summary == null || trends == null || plan == null) {
      return null;
    }
    JsonNode picks = root.get("picks");
    boolean picksPresent = picks != null && !picks.isNull();
    List<String> best = null;
    List<String> worst = null;
    if (picksPresent) {
      if (!picks.isObject()) {
        return null;
      }
      JsonNode bestNode = picks.get("best");
      JsonNode worstNode = picks.get("worst");
      if (bestNode != null && !bestNode.isNull()) {
        best = strings(bestNode);
        if (best == null) {
          return null;
        }
      }
      if (worstNode != null && !worstNode.isNull()) {
        worst = strings(worstNode);
        if (worst == null) {
          return null;
        }
      }
    }
    // 모델은 후보가 없는 칸을 빈 배열로 보내기도 한다("worst": []). 빈 배열은 칸이 없는 것과 같게 보고, 두 칸이 다 비면 picks도
    // 없는 것으로 본다(S15P31E104-501).
    if (best != null && best.isEmpty()) best = null;
    if (worst != null && worst.isEmpty()) worst = null;
    if (best == null && worst == null) picksPresent = false;
    return new ProviderOutput.Weekly(summary, best, worst, picksPresent, trends, plan);
  }

  @Nullable
  private JsonNode jsonObject(@Nullable String raw) {
    if (raw == null) {
      return null;
    }
    int start = raw.indexOf('{');
    int end = raw.lastIndexOf('}');
    if (start < 0 || end <= start) {
      return null;
    }
    try {
      JsonNode root = objectMapper.readTree(raw.substring(start, end + 1));
      return root != null && root.isObject() ? root : null;
    } catch (Exception e) {
      return null;
    }
  }

  /** 문자열만 담은 배열이면 그 목록, 아니면 null. */
  @Nullable
  private static List<String> strings(@Nullable JsonNode node) {
    if (node == null || !node.isArray()) {
      return null;
    }
    List<String> values = new ArrayList<>();
    for (JsonNode value : node) {
      if (!value.isTextual()) {
        return null;
      }
      values.add(value.asText());
    }
    return values;
  }

  @Nullable
  private static String text(JsonNode object, String key) {
    JsonNode value = object.get(key);
    return value == null ? null : value.asText();
  }

  /** 없거나 null이면 값 없음, 문자열이면 그 값. 문자열이 아니면 모양이 다른 응답으로 보고 null을 돌려준다. */
  @Nullable
  private static NextAction nextAction(JsonNode root) {
    JsonNode nextAction = root.get("nextAction");
    if (nextAction == null || nextAction.isNull()) {
      return new NextAction(null);
    }
    return nextAction.isTextual() ? new NextAction(nextAction.asText()) : null;
  }

  private record NextAction(@Nullable String value) {}
}
