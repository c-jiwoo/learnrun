package com.learnrun.feedback.adapter.fake;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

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
}
