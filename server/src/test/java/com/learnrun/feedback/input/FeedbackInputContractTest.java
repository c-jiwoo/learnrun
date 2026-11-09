package com.learnrun.feedback.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.port.ProviderRequest;
import com.learnrun.feedback.port.RenderedPrompt;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.run.FatigueSignal;
import com.learnrun.run.FatigueSignalKind;
import com.learnrun.run.RunMode;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunStart;
import com.learnrun.run.Tracking;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.stage.RunKind;
import com.learnrun.support.TestObjectMapper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.core.io.DefaultResourceLoader;

/**
 * T019(SC-002): 입력 요약의 key 집합이 input-items-v2.json과 같고, 좌표·이메일·전화번호·UUID·날짜가 입력과 provider가 받은
 * prompt에 하나도 없다. 표본 run에는 경로 좌표·동의 id·체크인 시각이 실제로 들어 있다.
 */
class FeedbackInputContractTest {
  private static final Map<String, Pattern> FORBIDDEN =
      Map.of(
          "좌표 쌍", Pattern.compile("-?\\d{1,3}\\.\\d{3,}\\s*,\\s*-?\\d{1,3}\\.\\d{3,}"),
          "이메일", Pattern.compile("@"),
          "전화번호", Pattern.compile("01[016789]-?\\d{3,4}-?\\d{4}"),
          "UUID",
              Pattern.compile(
                  "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"),
          "ISO 날짜", Pattern.compile("\\d{4}-\\d{2}-\\d{2}"));

  private final FeedbackInputAssembler assembler = new FeedbackInputAssembler();
  private final PromptTemplateRegistry registry =
      new PromptTemplateRegistry(
          new Binder(new MapConfigurationPropertySource(Map.of()))
              .bindOrCreate("learnrun.feedback", FeedbackProperties.class),
          new CoachRules(new DefaultResourceLoader(), "classpath:" + CoachRules.RESOURCE_PATH),
          TestObjectMapper.instance);

  @Test
  void 직렬화한_key_집합이_입력_항목_파일과_같다() {
    Set<String> items = new TreeSet<>(InputItemsFile.load(TestObjectMapper.instance).keys());

    for (FeedbackInput input : samples()) {
      JsonNode json = TestObjectMapper.instance.valueToTree(input);
      Set<String> keys = new TreeSet<>();
      json.fieldNames().forEachRemaining(keys::add);
      assertEquals(items, keys);
    }
  }

  @Test
  void 입력과_provider가_받은_prompt에_식별_위치_날짜_정보가_없다() throws Exception {
    FakeFeedbackProvider provider =
        new FakeFeedbackProvider(TestObjectMapper.instance, duration -> true, true);
    List<String> texts = new ArrayList<>();
    for (FeedbackInput input : samples()) {
      texts.add(TestObjectMapper.instance.writeValueAsString(input));
      provider.generate(
          new ProviderRequest(UUID.randomUUID(), 1, registry.render(input), Duration.ofSeconds(1)));
    }
    for (RenderedPrompt prompt : provider.received()) {
      texts.add(prompt.system());
      texts.add(prompt.user());
    }

    assertEquals(samples().size(), provider.received().size());
    for (String text : texts) {
      for (var forbidden : FORBIDDEN.entrySet()) {
        assertTrue(
            !forbidden.getValue().matcher(text).find(), forbidden.getKey() + "가 들어갔다: " + text);
      }
    }
  }

  // 표본마다 좌표·동의 id·시각을 담은 run을 쓴다.
  private List<FeedbackInput> samples() {
    UUID consent = UUID.randomUUID();
    RunStart start =
        RunSamples.start(RunSamples.STARTED_AT, consent, UUID.randomUUID())
            .withMode(RunMode.PHONE_WATCH);
    FatigueSignal signal =
        new FatigueSignal(
            UUID.randomUUID(),
            FatigueSignalKind.FATIGUE,
            RunSamples.STARTED_AT.plusSeconds(900),
            null,
            List.of("PACE_DROP"),
            Map.of("paceDropPct", 9.0),
            false,
            true,
            "008-1");
    Tracking tracking =
        RunSamples.tracking()
            .withFatigueSignals(List.of(signal))
            .withFatigueEvaluation(
                RunSamples.fatigueEvaluation().withDecouplingPct(6.2).withOverloadTotalMs(60_000L));
    FeedbackInputAssembler.Extras extras = new FeedbackInputAssembler.Extras(7, "PAST");
    return List.of(
        assembler.assemble(start, tracking, RunSamples.report(), extras),
        assembler.assemble(
            RunSamples.start(RunKind.CHALLENGE),
            RunSamples.tracking(),
            RunSamples.report(),
            extras),
        assembler.assemble(
            RunSamples.start(RunKind.ASSESSMENT), RunSamples.tracking(), null, extras));
  }
}
