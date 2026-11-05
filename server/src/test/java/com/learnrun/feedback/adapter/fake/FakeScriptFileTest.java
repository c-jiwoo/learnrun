package com.learnrun.feedback.adapter.fake;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 수동 검증용 fake script(quickstart 시나리오 순서)가 깨지지 않고 읽히는지 본다(T011). */
class FakeScriptFileTest {
  @Test
  void quickstart_순서의_fake_script를_읽는다() throws Exception {
    List<FakeScript> script;
    try (InputStream in = getClass().getResourceAsStream("/feedback/fake-script.yaml")) {
      script = FakeFeedbackProvider.readScript(in);
    }

    assertEquals(20, script.size());
    assertEquals(
        List.of("오늘 목표 페이스 안에서 92% 달렸어요."),
        assertInstanceOf(FakeScript.Ok.class, script.get(0)).sentences());
    assertInstanceOf(FakeScript.Raw.class, script.get(16));
    assertEquals(3, assertInstanceOf(FakeScript.Ok.class, script.get(18)).sentences().size());
  }

  @Test
  void 주간_러닝_리포트_quickstart_순서의_fake_script를_읽는다() throws Exception {
    List<FakeScript> script;
    try (InputStream in = getClass().getResourceAsStream("/feedback/fake-script-018.yaml")) {
      script = FakeFeedbackProvider.readScript(in);
    }

    assertEquals(22, script.size());
    // R1 세 칸 정상, R4 빈 칸, R6 91자
    assertEquals(
        "오늘 목표 페이스 안에서 92% 달렸어요.",
        assertInstanceOf(FakeScript.Sections.class, script.get(0)).good());
    assertEquals("", assertInstanceOf(FakeScript.Sections.class, script.get(3)).shortfall());
    String tooLong = assertInstanceOf(FakeScript.Sections.class, script.get(5)).good();
    assertEquals(91, tooLong.codePointCount(0, tooLong.length()));
    // R6 키 두 개는 원문 그대로
    assertInstanceOf(FakeScript.Raw.class, script.get(7));
    // W1 정상, W8 picks 없음, W10 5xx 세 번
    assertEquals(
        List.of("1번째 러닝은 후반에 페이스가 떨어졌어요."),
        assertInstanceOf(FakeScript.Weekly.class, script.get(11)).worst());
    FakeScript.Weekly firstMeasurement = assertInstanceOf(FakeScript.Weekly.class, script.get(17));
    assertNull(firstMeasurement.best());
    assertNull(firstMeasurement.worst());
    assertInstanceOf(FakeScript.Error.class, script.get(21));
  }
}
