package com.learnrun.shared.coach;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import lombok.Getter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

/**
 * shared/coach/coach-rules.json을 build 때 resource(coach/coach-rules.json)로 복사해 기동 시 읽는다. 파일이 없거나
 * 형식이 틀리면 bean 생성이 실패해 서버가 뜨지 않는다. 010 AI 출력 검사가 이 규칙과 version을 쓴다.
 */
@Component
@Getter
public class CoachRules {
  public static final String RESOURCE_PATH = "coach/coach-rules.json";
  public static final String LOCATION_PROPERTY = "learnrun.coach.rules-location";
  private static final String DEFAULT_LOCATION = "classpath:" + RESOURCE_PATH;

  // Android CoachRulesParser처럼 모르는 필드·빠진 필드·타입이 다른 값을 거절한다.
  // 필드가 빠지거나 null이면 creator 속성 검사로 거절한다.
  private static final JsonMapper MAPPER =
      JsonMapper.builder()
          .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
          .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
          .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
          .enable(DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES)
          .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
          .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
          .build();

  private final CoachCharacterRules character;

  private final String version;

  // Android checkCoachPhrases와 같은 계산: 파일 바이트 전체의 SHA-256 소문자 hex.
  private final String sha256;

  public CoachRules(
      ResourceLoader resourceLoader,
      @Value("${" + LOCATION_PROPERTY + ":" + DEFAULT_LOCATION + "}") String location) {
    byte[] bytes = read(resourceLoader, location);
    this.character = parse(bytes, location);
    this.version = character.version();
    this.sha256 = HexFormat.of().formatHex(sha256Digest(bytes));
  }

  private static byte[] read(ResourceLoader resourceLoader, String location) {
    Resource resource = resourceLoader.getResource(location);
    check(resource.exists(), "코치 규칙 파일이 없다: " + location);
    try (InputStream in = resource.getInputStream()) {
      return in.readAllBytes();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static byte[] sha256Digest(byte[] bytes) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(bytes);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static CoachCharacterRules parse(byte[] bytes, String location) {
    CoachCharacterRules rules;
    try {
      var root = MAPPER.readTree(bytes);
      var templates = root.get("screenPhraseTemplates");
      if (templates != null) {
        check(templates.isObject(), "screenPhraseTemplates는 객체여야 한다");
        templates
            .elements()
            .forEachRemaining(value -> check(value.isTextual(), "안내 문구는 문자열이어야 한다"));
        ((com.fasterxml.jackson.databind.node.ObjectNode) root).remove("screenPhraseTemplates");
      }
      rules = MAPPER.treeToValue(root, CoachCharacterRules.class);
    } catch (Exception e) {
      throw new IllegalStateException("코치 규칙 형식이 틀렸다(" + location + "): " + e.getMessage(), e);
    }
    check(!rules.version().isBlank(), "version이 비어 있다");
    check(!rules.displayName().isBlank(), "displayName이 비어 있다");
    check(rules.maxSentencesPerUtterance() > 0, "maxSentencesPerUtterance는 1 이상");
    check(rules.maxSpeechDurationMs() > 0, "maxSpeechDurationMs는 1 이상");
    check(rules.textWarningLength() > 0, "textWarningLength는 1 이상");
    check(!rules.safeStopPhrase().isBlank(), "safeStopPhrase가 비어 있다");
    // 빈 금지어는 contains가 항상 참이라 모든 문구를 위반으로 만든다.
    check(
        rules.forbiddenExpressions().stream().noneMatch(String::isBlank),
        "forbiddenExpressions에 빈 값이 있다");
    return rules;
  }

  private static void check(boolean condition, String message) {
    if (!condition) {
      throw new IllegalStateException(message);
    }
  }
}
