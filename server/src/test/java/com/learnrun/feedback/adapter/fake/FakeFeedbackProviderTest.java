package com.learnrun.feedback.adapter.fake;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import java.util.Set;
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
  void 세_칸_script는_report_형식_prompt에서_칸과_다음_행동으로_읽힌다() {
    provider.enqueue(
        FakeScript.sections("끝까지 완주했어요.", "후반에 페이스가 빨라졌어요.", "다음엔 후반을 늦춰 봐요.", "PACE_EVEN"),
        FakeScript.sections("끝까지 완주했어요.", "", "다음에도 이렇게 가요.", null));

    ProviderOutcome.Success first =
        assertInstanceOf(
            ProviderOutcome.Success.class,
            provider.generate(request("a", ResponseFormat.JSON_SECTIONS)));
    ProviderOutcome.Success empty =
        assertInstanceOf(
            ProviderOutcome.Success.class,
            provider.generate(request("b", ResponseFormat.JSON_SECTIONS)));

    ProviderOutput.Sections sections =
        assertInstanceOf(ProviderOutput.Sections.class, first.parsed());
    assertEquals("끝까지 완주했어요.", sections.good());
    assertEquals("후반에 페이스가 빨라졌어요.", sections.shortfall());
    assertEquals("다음엔 후반을 늦춰 봐요.", sections.next());
    assertEquals("PACE_EVEN", sections.nextAction());
    assertEquals(Set.of("good", "shortfall", "next"), sections.keys());
    assertTrue(first.rawText().contains("\"sections\""));
    // 빈 칸도 그대로 보내 validator가 EMPTY_SECTION으로 보게 한다.
    ProviderOutput.Sections blank = assertInstanceOf(ProviderOutput.Sections.class, empty.parsed());
    assertEquals("", blank.shortfall());
    assertNull(blank.nextAction());
  }

  @Test
  void 주간_script는_best_worst가_없으면_picks를_빼고_보낸다() {
    provider.enqueue(
        FakeScript.weekly(
            List.of("지난주 3번 달렸어요."),
            List.of("2번째 러닝이 좋았어요."),
            List.of("1번째 러닝은 후반이 아쉬웠어요."),
            List.of("t1", "t2"),
            List.of("p1", "p2")),
        FakeScript.weekly(
            List.of("지난주 3번 달렸어요."), List.of("1번째 러닝이 좋았어요."), null, List.of("t"), List.of("p")),
        FakeScript.weekly(List.of("첫 측정을 마쳤어요."), null, null, List.of("t"), List.of("p")));

    ProviderOutput.Weekly full =
        weekly(provider.generate(request("a", ResponseFormat.JSON_WEEKLY)));
    ProviderOutput.Weekly bestOnly =
        weekly(provider.generate(request("b", ResponseFormat.JSON_WEEKLY)));
    ProviderOutcome.Success noPicksOutcome =
        assertInstanceOf(
            ProviderOutcome.Success.class,
            provider.generate(request("c", ResponseFormat.JSON_WEEKLY)));
    ProviderOutput.Weekly noPicks =
        assertInstanceOf(ProviderOutput.Weekly.class, noPicksOutcome.parsed());

    assertEquals(List.of("1번째 러닝은 후반이 아쉬웠어요."), full.worst());
    assertEquals(List.of("p1", "p2"), full.plan());
    assertTrue(bestOnly.picksPresent());
    assertNull(bestOnly.worst());
    assertFalse(noPicks.picksPresent());
    assertFalse(noPicksOutcome.rawText().contains("picks"));
  }

  @Test
  void script가_비거나_SLOW면_prompt_형식의_기본_응답을_쓰고_형식이_다른_script는_parsed가_null이다() {
    provider.enqueue(
        FakeScript.slow(Duration.ofSeconds(2)),
        FakeScript.ok(List.of("오늘 잘 달렸어요."), "MAINTENANCE"));

    ProviderOutcome.Success slow =
        assertInstanceOf(
            ProviderOutcome.Success.class,
            provider.generate(request("a", ResponseFormat.JSON_SECTIONS)));
    ProviderOutcome.Success mismatched =
        assertInstanceOf(
            ProviderOutcome.Success.class,
            provider.generate(request("b", ResponseFormat.JSON_WEEKLY)));
    ProviderOutput.Weekly weekly =
        weekly(provider.generate(request("c", ResponseFormat.JSON_WEEKLY)));

    assertEquals(
        FakeFeedbackProvider.DEFAULT_SECTIONS.good(),
        assertInstanceOf(ProviderOutput.Sections.class, slow.parsed()).good());
    assertEquals(Duration.ofSeconds(2), slow.latency());
    assertNull(mismatched.parsed());
    assertEquals(FakeFeedbackProvider.DEFAULT_WEEKLY.summary(), weekly.summary());
  }

  @Test
  void YAML의_SECTIONS_WEEKLY를_읽는다() {
    List<FakeScript> script =
        FakeFeedbackProvider.readScript(
            new ByteArrayInputStream(
                """
                - {type: SECTIONS, good: "a", shortfall: "", next: "c", nextAction: REST, delayMs: 0}
                - {type: WEEKLY, summary: ["s"], best: ["b"], trends: ["t"], plan: ["p"]}
                """
                    .getBytes(StandardCharsets.UTF_8)));

    FakeScript.Sections sections = assertInstanceOf(FakeScript.Sections.class, script.get(0));
    FakeScript.Weekly weekly = assertInstanceOf(FakeScript.Weekly.class, script.get(1));
    assertEquals("", sections.shortfall());
    assertEquals("REST", sections.nextAction());
    assertEquals(Duration.ZERO, sections.delay());
    assertEquals(List.of("b"), weekly.best());
    assertNull(weekly.worst());
    assertEquals(FakeScript.DEFAULT_DELAY, weekly.delay());
    assertThrows(
        IllegalArgumentException.class,
        () ->
            FakeFeedbackProvider.readScript(
                new ByteArrayInputStream(
                    "- {type: SECTIONS, good: a, next: c}".getBytes(StandardCharsets.UTF_8))));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            FakeFeedbackProvider.readScript(
                new ByteArrayInputStream(
                    "- {type: WEEKLY, summary: [s], trends: [t]}"
                        .getBytes(StandardCharsets.UTF_8))));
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
    return request(user, ResponseFormat.JSON_SENTENCES);
  }

  private static ProviderRequest request(String user, ResponseFormat format) {
    return new ProviderRequest(
        UUID.randomUUID(), 1, new RenderedPrompt("feedback-v1", "지시", user, format, 1000), TIMEOUT);
  }

  private static ProviderOutput.Weekly weekly(ProviderOutcome outcome) {
    return assertInstanceOf(
        ProviderOutput.Weekly.class,
        assertInstanceOf(ProviderOutcome.Success.class, outcome).parsed());
  }

  private static ProviderOutput.Sentences sentences(ProviderOutcome.Success success) {
    return assertInstanceOf(ProviderOutput.Sentences.class, success.parsed());
  }
}
