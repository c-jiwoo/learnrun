package com.learnrun.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import com.learnrun.shared.logging.LogRedactor;
import com.learnrun.shared.logging.RedactingMessageConverter;
import com.learnrun.support.TestTokens;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LogRedactorTest {
  private final String jwt = TestTokens.access(UUID.randomUUID(), UUID.randomUUID());

  @Test
  @DisplayName("token은 JWT 모양·Bearer·키 이름 어느 쪽이든 지운다")
  void redactsTokens() {
    String text =
        "Authorization: Bearer "
            + jwt
            + " {\"refreshToken\":\"opaque-refresh-value\",\"idToken\":\"google-id\"} accessToken=abc.def nonce=xyz";

    String redacted = LogRedactor.redact(text);

    List.of(jwt, "opaque-refresh-value", "google-id", "abc.def", "xyz")
        .forEach(it -> assertFalse(redacted.contains(it), it + " 이 남았다: " + redacted));
    assertTrue(redacted.contains("Bearer [REDACTED]"));
  }

  @Test
  @DisplayName("생년월일과 좌표를 지운다")
  void redactsBirthDateAndCoordinates() {
    String text =
        "{\"birthDate\":\"2010-03-04\",\"latitude\":37.566535,\"longitude\":126.977969} "
            + "birthDate=2010-03-04 at 37.566535, 126.977969";

    String redacted = LogRedactor.redact(text);

    List.of("2010-03-04", "37.566535", "126.977969")
        .forEach(it -> assertFalse(redacted.contains(it), it + " 이 남았다: " + redacted));
  }

  @Test
  @DisplayName("소수 3자리 좌표 쌍도 지우고 이미 가린 값은 다시 가리지 않는다")
  void redactsShortCoordinatesOnce() {
    String redacted = LogRedactor.redact("at 37.5665, 126.978 refreshToken=" + jwt);

    List.of("37.5665", "126.978", jwt)
        .forEach(it -> assertFalse(redacted.contains(it), it + " 이 남았다: " + redacted));
    assertFalse(redacted.contains("[REDACTED]]"), redacted);
  }

  @Test
  @DisplayName("민감하지 않은 값은 그대로 둔다")
  void keepsOtherValues() {
    String text = "runId=0b7c sync revision=3 distanceMeters=5000.0 pace=390";

    assertEquals(text, LogRedactor.redact(text));
  }

  @Test
  @DisplayName("logback 메시지 변환기가 인자로 넘긴 값도 거른다")
  void redactsLogbackArguments() {
    LoggerContext context = new LoggerContext();
    RedactingMessageConverter converter = new RedactingMessageConverter();
    converter.setContext(context);
    LoggingEvent event =
        new LoggingEvent(
            getClass().getName(),
            context.getLogger("test"),
            Level.INFO,
            "가입 요청 birthDate={} token={}",
            null,
            new Object[] {"2010-03-04", jwt});

    String line = converter.convert(event);

    assertFalse(line.contains("2010-03-04"));
    assertFalse(line.contains(jwt));
  }
}
