package com.learnrun.shared.coach;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

// US6: 서버도 phone·watch와 같은 shared/coach/coach-rules.json을 resource로 읽는다.
class CoachRulesTest {
  private final Path source =
      Path.of(
          Objects.requireNonNullElse(
              System.getProperty("learnrun.coach.source.path"),
              "../shared/coach/coach-rules.json"));
  private final byte[] sourceBytes;

  // Android checkCoachPhrases(VerifyCoachRulesTask)와 같은 계산: 파일 바이트 전체의 SHA-256 소문자 hex.
  private final String sourceHash;
  private final String sourceVersion;

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner().withUserConfiguration(CoachRules.class);

  CoachRulesTest() throws IOException, NoSuchAlgorithmException {
    sourceBytes = Files.readAllBytes(source);
    sourceHash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(sourceBytes));
    Matcher matcher =
        Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"")
            .matcher(new String(sourceBytes, StandardCharsets.UTF_8));
    if (!matcher.find()) {
      throw new IllegalStateException("원본에 version이 없다");
    }
    sourceVersion = matcher.group(1);
  }

  @Test
  @DisplayName("resource 사본은 원본과 바이트가 같다")
  void resourceCopyMatchesSource() throws IOException {
    InputStream resource =
        getClass().getClassLoader().getResourceAsStream(CoachRules.RESOURCE_PATH);
    assertNotNull(resource, "classpath에 " + CoachRules.RESOURCE_PATH + "가 없다");
    try (resource) {
      assertArrayEquals(sourceBytes, resource.readAllBytes());
    }
  }

  @Test
  @DisplayName("기동하면 원본과 같은 version·hash를 노출한다")
  void exposesSourceVersionAndHash() {
    runner.run(
        context -> {
          assertNull(context.getStartupFailure(), String.valueOf(context.getStartupFailure()));
          CoachRules rules = context.getBean(CoachRules.class);
          assertEquals(sourceVersion, rules.getVersion());
          assertEquals(sourceHash, rules.getSha256());
          assertEquals("잠시 멈추고 쉬세요", rules.getCharacter().safeStopPhrase());
          assertEquals(SpeechLevel.HAEYO, rules.getCharacter().speechLevel());
          assertFalse(rules.getCharacter().forbiddenExpressions().isEmpty());
        });
  }

  @Test
  @DisplayName("규칙 파일이 없으면 기동이 실패한다")
  void failsWhenFileMissing(@TempDir Path dir) {
    runner
        .withPropertyValues(CoachRules.LOCATION_PROPERTY + "=file:" + dir.resolve("missing.json"))
        .run(context -> assertNotNull(context.getStartupFailure()));
  }

  @Test
  @DisplayName("형식이 틀리면 기동이 실패한다")
  void failsWhenMalformed(@TempDir Path dir) throws IOException {
    String original = new String(sourceBytes, StandardCharsets.UTF_8);
    List<String> broken =
        List.of(
            "not json",
            original.replace("\"HAEYO\"", "\"HAERA\""),
            original.replace("\"forbiddenExpressions\": [", "\"forbiddenExpressions\": [\"  \", "),
            original.replace("\"version\": \"" + sourceVersion + "\"", "\"version\": \"\""),
            original.replace("\"safeStopPhrase\"", "\"stopPhrase\""),
            original.replace(
                "\"maxSentencesPerUtterance\": 1", "\"maxSentencesPerUtterance\": \"1\""),
            original.replaceFirst("\\{", "{\n  \"extra\": true,"));
    for (int i = 0; i < broken.size(); i++) {
      String text = broken.get(i);
      int index = i;
      assertNotEquals(original, text, "변형 " + i + " 가 원본과 같다");
      Path file = Files.writeString(dir.resolve("broken-" + i + ".json"), text);
      runner
          .withPropertyValues(CoachRules.LOCATION_PROPERTY + "=file:" + file)
          .run(context -> assertNotNull(context.getStartupFailure(), "변형 " + index + " 로 기동했다"));
    }
  }
}
