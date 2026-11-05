package com.learnrun.feedback.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.feedback.port.ResponseFormat;
import java.util.ArrayList;
import java.util.List;
import org.springframework.lang.Nullable;

/**
 * provider 응답 본문에서 JSON {@code {sentences, nextAction}}을 찾는다(contracts/feedback-provider.md 규칙 4).
 * 모델이 JSON 앞뒤에 말을 붙여도 첫 {@code {}부터 마지막 {@code }}까지를 읽는다. 찾지 못하거나 모양이 다르면 null이고, validator가
 * FORMAT으로 탈락시킨다. 개수·길이·내용은 여기서 보지 않는다.
 */
public final class ProviderOutputParser {
  private final ObjectMapper objectMapper;

  public ProviderOutputParser(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  /** {@code format}에 맞춰 읽는다. 세 칸·주간 형식은 T008에서 채운다. */
  @Nullable
  public ProviderOutput parse(@Nullable String raw, ResponseFormat format) {
    return format == ResponseFormat.JSON_SENTENCES ? parse(raw) : null;
  }

  @Nullable
  public ProviderOutput.Sentences parse(@Nullable String raw) {
    if (raw == null) {
      return null;
    }
    int start = raw.indexOf('{');
    int end = raw.lastIndexOf('}');
    if (start < 0 || end <= start) {
      return null;
    }
    JsonNode root;
    try {
      root = objectMapper.readTree(raw.substring(start, end + 1));
    } catch (Exception e) {
      return null;
    }
    JsonNode sentencesNode = root.get("sentences");
    if (sentencesNode == null || !sentencesNode.isArray()) {
      return null;
    }
    List<String> sentences = new ArrayList<>();
    for (JsonNode sentence : sentencesNode) {
      if (!sentence.isTextual()) {
        return null;
      }
      sentences.add(sentence.asText());
    }
    JsonNode nextAction = root.get("nextAction");
    if (nextAction == null || nextAction.isNull()) {
      return new ProviderOutput.Sentences(sentences, null);
    }
    // sentences와 같이 문자열이 아니면 모양이 다른 응답으로 본다.
    if (!nextAction.isTextual()) {
      return null;
    }
    return new ProviderOutput.Sentences(sentences, nextAction.asText());
  }
}
