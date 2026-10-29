package com.learnrun.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.OutputStreamAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.run.RunSamples;
import com.learnrun.shared.logging.UserIdHasher;
import com.learnrun.support.EmbeddedPostgresSpringTest;
import com.learnrun.support.TestGoogleTokens;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.logback.StructuredLogEncoder;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * T132: 가입·로그인·refresh·run 동기화를 embedded PostgreSQL 16에서 실제로 돌린 뒤 로그 출력과 DB 전체에 token 평문·생년월일
 * 원문·좌표·{@code accountHint} 원천 값이 없는지 본다(plan Storage, research 7절).
 *
 * <p>로그는 logback-spring.xml이 등록한 변환 규칙({@code %msg}·{@code %wEx} → LogRedactor)을 그대로 쓰는 appender로
 * 받는다. 운영 기본 INFO보다 넓게 보려고 검사하는 동안 root를 DEBUG로 내린다.
 *
 * <p>EC2 컨테이너가 쓰는 JSON 한 줄 로그(logstash 형식 + {@code RedactingJsonMembersCustomizer})도 같은 이벤트를 받아 같은
 * 기준으로 본다. 심박·체중·예외 메시지 경로와 requestId·userHash MDC가 붙는지도 함께 본다.
 */
class LogRedactionTest extends EmbeddedPostgresSpringTest {
  private final ByteArrayOutputStream output = new ByteArrayOutputStream();
  private final ByteArrayOutputStream jsonOutput = new ByteArrayOutputStream();
  private OutputStreamAppender<ILoggingEvent> appender;
  private OutputStreamAppender<ILoggingEvent> jsonAppender;
  @Autowired private UserIdHasher userIdHasher;
  @Nullable private Level previousLevel;

  private record Row(String table, String row) {}

  // 다른 숫자와 겹치지 않게 드문 값을 쓴다.
  private static final int HEART_RATE = 187;
  private static final String WEIGHT = "73.6";

  private static Logger root() {
    return (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
  }

  @BeforeEach
  void attachAppender() {
    LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
    PatternLayoutEncoder encoder = new PatternLayoutEncoder();
    encoder.setContext(context);
    encoder.setPattern("%level %logger - %msg%n%wEx");
    encoder.start();
    appender = new OutputStreamAppender<>();
    appender.setContext(context);
    appender.setEncoder(encoder);
    appender.setOutputStream(output);
    appender.start();
    // logback-spring.xml의 json-logs 프로필과 같은 encoder. Spring
    // Environment(logging.structured.json.customizer)를 읽는다.
    StructuredLogEncoder jsonEncoder = new StructuredLogEncoder();
    jsonEncoder.setContext(context);
    jsonEncoder.setFormat("logstash");
    jsonEncoder.setCharset(StandardCharsets.UTF_8);
    jsonEncoder.start();
    jsonAppender = new OutputStreamAppender<>();
    jsonAppender.setContext(context);
    jsonAppender.setEncoder(jsonEncoder);
    jsonAppender.setOutputStream(jsonOutput);
    jsonAppender.start();
    previousLevel = root().getLevel();
    root().setLevel(Level.DEBUG);
    root().addAppender(appender);
    root().addAppender(jsonAppender);
  }

  @AfterEach
  void detachAppender() {
    root().detachAppender(appender);
    root().detachAppender(jsonAppender);
    root().setLevel(previousLevel);
    appender.stop();
    jsonAppender.stop();
  }

  @Test
  @DisplayName("가입·로그인·refresh·run 동기화 뒤 로그와 DB에 민감 값이 없다")
  void noSensitiveValuesInLogsOrDatabase() throws Exception {
    String birthDate = "1990-03-07";
    String subject = "google-redaction-" + UUID.randomUUID();

    JsonNode challenge = createChallenge();
    String nonce = challenge.get("nonce").asText();
    String idToken = TestGoogleTokens.idToken(subject, nonce, clock.instant());
    Map<String, Object> signUpBody = new LinkedHashMap<>();
    signUpBody.put("challengeId", challenge.get("challengeId").asText());
    signUpBody.put("idToken", idToken);
    signUpBody.put("signup", signup("러너", birthDate, true, false, AI_CONSENT_VERSION));
    MvcResult signUp = call(MockMvcRequestBuilders.post(API + "/auth/google"), signUpBody);
    assertEquals(200, signUp.getResponse().getStatus(), signUp.getResponse().getContentAsString());
    JsonNode first = json(signUp);
    JsonNode login = json(signIn(subject));
    JsonNode refreshed = json(refresh(login.get("refreshToken").asText()));

    UUID runId = UUID.randomUUID();
    MvcResult sync =
        call(
            MockMvcRequestBuilders.post(API + "/me/runs:sync"),
            RunSamples.batch(
                objectMapper,
                RunSamples.item(objectMapper, runId, "start", RunSamples.start()),
                RunSamples.item(objectMapper, runId, "tracking", RunSamples.tracking())),
            refreshed.get("accessToken").asText());
    assertEquals(200, sync.getResponse().getStatus(), sync.getResponse().getContentAsString());
    boolean allApplied = true;
    for (JsonNode result : json(sync).get("results")) {
      if (!result.get("status").asText().equals("APPLIED")) {
        allApplied = false;
        break;
      }
    }
    assertTrue(allApplied, sync.getResponse().getContentAsString());

    // 실패 경로도 로그를 남길 수 있어 함께 돌린다: 잘못된 Bearer, 회전된 refresh 재사용(family 폐기).
    call(
        MockMvcRequestBuilders.get(API + "/me/profile"),
        null,
        "not-a-jwt." + UUID.randomUUID(),
        false);
    assertEquals(401, refresh(login.get("refreshToken").asText()).getResponse().getStatus());

    // 출력 단계 거르기가 실제 설정에 붙어 있는지: 코드가 실수로 값을 넘겨도 지워져야 한다.
    org.slf4j.Logger log = LoggerFactory.getLogger(LogRedactionTest.class);
    log.info(
        "실수로 남긴 값 refreshToken={} birthDate={} at {}, {} heartRate={} weightKg={}",
        refreshed.get("refreshToken").asText(),
        birthDate,
        37.5665,
        126.978,
        HEART_RATE,
        WEIGHT);
    // 예외 메시지·stack trace 경로도 같은 규칙을 거친다.
    log.warn(
        "예외 경로",
        new IllegalStateException(
            "refreshToken="
                + refreshed.get("refreshToken").asText()
                + " {\"routePoints\":[{\"lat\":37.5666,\"lng\":126.9781}],\"bpm\":"
                + HEART_RATE
                + "}"));

    Map<String, String> secrets = new LinkedHashMap<>();
    secrets.put("Google ID token", idToken);
    secrets.put("nonce", nonce);
    List<JsonNode> pairs = List.of(first, login, refreshed);
    for (int i = 0; i < pairs.size(); i++) {
      secrets.put("access token " + i, pairs.get(i).get("accessToken").asText());
      secrets.put("refresh token " + i, pairs.get(i).get("refreshToken").asText());
    }
    List<String> birth = List.of(birthDate, "19900307", "1990.03.07", "1990/03/07");
    List<String> coordinates = List.of("37.5665", "126.978", "37.5666", "126.9781");

    assertTrue(sync.getResponse().getHeader("X-Request-Id") != null, "응답에 X-Request-Id가 없다");

    String patternLogs = output.toString(StandardCharsets.UTF_8);
    String jsonLogs = jsonOutput.toString(StandardCharsets.UTF_8);
    for (String logs : List.of(patternLogs, jsonLogs)) {
      assertTrue(
          logs.contains("POST") || logs.contains("/auth/google"), "DEBUG 로그가 비어 있으면 검사가 의미 없다");
      assertTrue(logs.contains("[REDACTED]"), "테스트가 남긴 민감 값이 지워진 흔적이 없다");
      assertTrue(logs.contains("예외 경로"), "예외 로그가 없으면 예외 경로 검사가 의미 없다");
      secrets.forEach(
          (name, value) -> assertFalse(logs.contains(value), "로그에 " + name + " 평문이 있다"));
      birth.forEach(it -> assertFalse(logs.contains(it), "로그에 생년월일 원문 " + it + " 이 있다"));
      coordinates.forEach(it -> assertFalse(logs.contains(it), "로그에 좌표 " + it + " 이 있다"));
      List.of("heartRate=" + HEART_RATE, "weightKg=" + WEIGHT, "\"bpm\":" + HEART_RATE)
          .forEach(it -> assertFalse(logs.contains(it), "로그에 건강 값 " + it + " 이 있다"));
    }
    assertJsonLines(jsonLogs);

    List<Row> rows = allRows();
    for (Row r : rows) {
      secrets.forEach(
          (name, value) ->
              assertFalse(r.row().contains(value), r.table() + " 행에 " + name + " 평문이 있다"));
      birth.forEach(
          it -> assertFalse(r.row().contains(it), r.table() + " 행에 생년월일 원문이 있다: " + r.row()));
      // 경로는 run 백업이라 runs.tracking에만 있어야 한다(data-model 6절). 다른 표·열로 새면 안 된다.
      coordinates.forEach(
          it ->
              assertFalse(
                  r.row().contains(it),
                  r.table() + " 행(runs.tracking 제외)에 좌표 " + it + " 이 있다: " + r.row()));
    }
    String tracking =
        jdbc.queryForObject("SELECT tracking::text FROM runs WHERE id = ?", String.class, runId);
    assertTrue(tracking != null && tracking.contains("37.5665"), "tracking 저장이 안 됐으면 좌표 검사가 의미 없다");

    assertAccountHintKeepsOnlyPrefix(first.get("accountHint").asText(), rows);
    String hint = first.get("accountHint").asText();
    assertFalse(patternLogs.contains(hint), "로그에 accountHint가 있다");
    assertFalse(jsonLogs.contains(hint), "JSON 로그에 accountHint가 있다");
  }

  /** JSON 출력은 한 줄에 객체 하나이고, 요청 처리 중 로그에는 requestId가, 인증된 요청 로그에는 userId 대신 userHash가 붙는다. */
  private void assertJsonLines(String jsonLogs) throws Exception {
    UUID userId = jdbc.queryForObject("SELECT id FROM users", UUID.class);
    String userHash = userIdHasher.hash(userId);
    boolean requestId = false;
    boolean hashed = false;
    for (String line : jsonLogs.split("\n")) {
      if (line.isBlank()) {
        continue;
      }
      JsonNode node = objectMapper.readTree(line);
      assertTrue(node.has("message") && node.has("level"), line);
      requestId |= node.path("requestId").asText().matches("^[0-9a-f]{32}$");
      hashed |= userHash.equals(node.path("userHash").asText());
    }
    assertTrue(requestId, "요청 중 로그에 requestId가 없다");
    assertTrue(hashed, "인증된 요청 로그에 userHash가 없다");
  }

  /**
   * 원천 무작위 값은 만들 때만 쓰고 버린다. DB에는 SHA-256 앞 16자만 {@code users.account_hint}에 있다(data-model 1절). 원천
   * 값을 직접 볼 수 없으니 그 값을 담을 열이 없고, 힌트가 다른 곳(전체 해시 포함)에 나오지 않는지 본다.
   */
  private void assertAccountHintKeepsOnlyPrefix(String hint, List<Row> rows) {
    assertTrue(hint.matches("^[0-9a-f]{16}$"), "accountHint 형식: " + hint);
    List<String> userColumns =
        jdbc.queryForList(
            "SELECT column_name FROM information_schema.columns WHERE table_schema = 'public' AND"
                + " table_name = 'users'",
            String.class);
    assertEquals(
        List.of("account_hint"),
        userColumns.stream()
            .filter(it -> it.contains("hint") || it.contains("seed") || it.contains("secret"))
            .toList());

    List<String> stored =
        jdbc.queryForList(
            "SELECT account_hint FROM users WHERE account_hint = ?", String.class, hint);
    assertEquals(1, stored.size());
    List<Row> matching = rows.stream().filter(r -> r.row().contains(hint)).toList();
    assertEquals(1, matching.size(), "accountHint가 users 행 밖에도 있다");
    Row usersRow = matching.get(0);
    assertEquals("users", usersRow.table());
    assertFalse(
        Pattern.compile("\"" + hint + "[0-9a-f]+").matcher(usersRow.row()).find(),
        "앞 16자가 아닌 긴 해시가 저장됐다");
  }

  /** 공개 schema의 모든 표 행을 JSON 문자열로 꺼낸다. runs는 경로가 든 tracking 열만 뺀다. */
  private List<Row> allRows() {
    List<String> tables =
        jdbc.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND"
                + " table_type = 'BASE TABLE'",
            String.class);
    assertTrue(
        tables.contains("runs") && tables.contains("users") && tables.contains("auth_sessions"));
    List<Row> rows = new ArrayList<>();
    for (String table : tables) {
      String select =
          table.equals("runs") ? "(to_jsonb(t) - 'tracking')::text" : "to_jsonb(t)::text";
      for (String row :
          jdbc.queryForList("SELECT " + select + " FROM \"" + table + "\" t", String.class)) {
        rows.add(new Row(table, row));
      }
    }
    return List.copyOf(rows);
  }
}
