package com.learnrun.shared.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.JsonTest;
import org.springframework.context.annotation.Import;

/**
 * Spring Boot가 만든 ObjectMapper가 Instant를 밀리초로 잘라 읽는지 본다. jsr310 모듈이 이 모듈 뒤에 등록돼 기본 Instant 파서가 다시
 * 이기면 깨진다.
 */
@JsonTest
@Import(MillisInstantConfig.class)
class MillisInstantConfigTest {
  private static final Instant MILLIS = Instant.parse("2026-10-30T01:02:03.255Z");

  @Autowired private ObjectMapper mapper;

  record Inner(Instant at) {}

  record Outer(Instant at, Inner inner, List<Instant> list, Instant nothing) {}

  @Test
  @DisplayName("마이크로초·나노초가 붙은 ISO 문자열은 중첩 필드와 배열까지 밀리초로 잘린다")
  void truncatesIsoStringsEverywhere() throws Exception {
    Outer value =
        mapper.readValue(
            """
            {"at":"2026-10-30T01:02:03.255480123Z",
             "inner":{"at":"2026-10-30T10:02:03.25548+09:00"},
             "list":["2026-10-30T01:02:03.255999Z","2026-10-30T01:02:03.255Z"],
             "nothing":null}
            """,
            Outer.class);

    assertEquals(MILLIS, value.at());
    assertEquals(MILLIS, value.inner().at());
    assertEquals(List.of(MILLIS, MILLIS), value.list());
    assertNull(value.nothing());
  }

  @Test
  @DisplayName("epoch 초 소수 형식도 밀리초로 잘린다")
  void truncatesEpochDecimal() throws Exception {
    String epoch = MILLIS.getEpochSecond() + ".255480123";

    assertEquals(MILLIS, mapper.readValue("{\"at\":" + epoch + "}", Inner.class).at());
    assertEquals(MILLIS, mapper.readValue(epoch, Instant.class));
  }
}
