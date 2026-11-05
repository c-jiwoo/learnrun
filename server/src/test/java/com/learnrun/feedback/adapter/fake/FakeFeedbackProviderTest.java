package com.learnrun.feedback.adapter.fake;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderOutcome.FailureKind;
import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.feedback.port.ProviderRequest;
import com.learnrun.feedback.port.RenderedPrompt;
import com.learnrun.feedback.port.ResponseFormat;
import com.learnrun.support.TestObjectMapper;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FakeFeedbackProviderTest {
  private static final Duration TIMEOUT = Duration.ofSeconds(20);

  private final List<Duration> slept = new ArrayList<>();
  private final FakeFeedbackProvider provider =
      new FakeFeedbackProvider(
          TestObjectMapper.instance,
          duration -> {
            slept.add(duration);
            return true;
          },
          true);

  @Test
  void script를_넣은_순서대로_쓰고_비면_기본_OK를_쓴다() {
    provider.enqueue(
        FakeScript.error(FailureKind.HTTP_5XX),
        FakeScript.ok(List.of("오늘 목표 페이스 안에서 92% 달렸어요."), "MAINTENANCE"));

    ProviderOutcome first = provider.generate(request("첫 시도"));
    ProviderOutcome second = provider.generate(request("둘째 시도"));
    ProviderOutcome third = provider.generate(request("셋째 시도"));

    assertEquals(
        FailureKind.HTTP_5XX, assertInstanceOf(ProviderOutcome.Failure.class, first).kind());
    assertEquals(
        List.of("오늘 목표 페이스 안에서 92% 달렸어요."),
        sentences(assertInstanceOf(ProviderOutcome.Success.class, second)).sentences());
    assertEquals(
        FakeFeedbackProvider.DEFAULT_SENTENCES,
        sentences(assertInstanceOf(ProviderOutcome.Success.class, third)).sentences());
    assertEquals(
        List.of("첫 시도", "둘째 시도", "셋째 시도"),
        provider.received().stream().map(RenderedPrompt::user).toList());
  }

  @Test
  void timeout보다_긴_지연은_timeout까지만_기다리고_TIMEOUT이다() {
    provider.enqueue(
        FakeScript.slow(Duration.ofSeconds(25)), FakeScript.slow(Duration.ofSeconds(17)));

    ProviderOutcome timedOut = provider.generate(request("느림"));
    ProviderOutcome late = provider.generate(request("늦음"));

    ProviderOutcome.Failure failure = assertInstanceOf(ProviderOutcome.Failure.class, timedOut);
    assertEquals(FailureKind.TIMEOUT, failure.kind());
    assertEquals(TIMEOUT, failure.latency());
    // 15초보다 늦어도 timeout 안이면 성공이다(늦은 도착 검증용).
    assertEquals(
        Duration.ofSeconds(17), assertInstanceOf(ProviderOutcome.Success.class, late).latency());
    assertEquals(List.of(TIMEOUT, Duration.ofSeconds(17)), slept);
  }

  @Test
  void YAML_script_파일을_읽어_넣는다(@TempDir Path dir) throws Exception {
    Path file = dir.resolve("script.yaml");
    Files.writeString(
        file,
        """
        - {type: OK, sentences: ["15분쯤부터 발걸음이 느려졌어요."], nextAction: PACE_EVEN, delayMs: 0}
        - {type: ERROR, kind: HTTP_429, retryAfterMs: 3000}
        - {type: RAW, text: "Great job!"}
        - {type: SLOW, delayMs: 2000}
        """);

    provider.enqueueFrom(file);

    ProviderOutcome.Success ok =
        assertInstanceOf(ProviderOutcome.Success.class, provider.generate(request("a")));
    ProviderOutcome.Failure limited =
        assertInstanceOf(ProviderOutcome.Failure.class, provider.generate(request("b")));
    ProviderOutcome.Success raw =
        assertInstanceOf(ProviderOutcome.Success.class, provider.generate(request("c")));
    ProviderOutcome.Success slow =
        assertInstanceOf(ProviderOutcome.Success.class, provider.generate(request("d")));
    assertEquals("PACE_EVEN", sentences(ok).nextAction());
    assertEquals(Duration.ofSeconds(3), limited.retryAfter());
    assertNull(raw.parsed());
    assertEquals(Duration.ofSeconds(2), slow.latency());
  }

  @Test
  void 기본_fake는_prompt를_남기지_않고_켜도_최근_200건만_남긴다() {
    FakeFeedbackProvider plain = new FakeFeedbackProvider(TestObjectMapper.instance);
    FakeFeedbackProvider recording =
        new FakeFeedbackProvider(TestObjectMapper.instance, duration -> true, true);

    plain.generate(request("체크인 통증 무릎"));
    for (int i = 0; i < FakeFeedbackProvider.MAX_RECORDED + 5; i++) {
      recording.generate(request("요청 " + i));
    }

    assertEquals(List.of(), plain.received());
    assertEquals(FakeFeedbackProvider.MAX_RECORDED, recording.received().size());
    assertEquals("요청 5", recording.received().get(0).user());
  }

  @Test
  void 모르는_script_type은_읽을_때_거절한다() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            FakeFeedbackProvider.readScript(
                new ByteArrayInputStream("- {type: TEAPOT}".getBytes(StandardCharsets.UTF_8))));
  }

  private static ProviderRequest request(String user) {
    return new ProviderRequest(
        UUID.randomUUID(),
        1,
        new RenderedPrompt("feedback-v1", "지시", user, ResponseFormat.JSON_SENTENCES, 1000),
        TIMEOUT);
  }

  private static ProviderOutput.Sentences sentences(ProviderOutcome.Success success) {
    return assertInstanceOf(ProviderOutput.Sentences.class, success.parsed());
  }
}
