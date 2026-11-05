package com.learnrun.feedback.weekly.input;

import static com.learnrun.feedback.weekly.summary.WeeklyRunSamples.run;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.input.FeedbackInputAssembler;
import com.learnrun.feedback.port.ProviderRequest;
import com.learnrun.feedback.port.RenderedPrompt;
import com.learnrun.feedback.port.ResponseFormat;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.feedback.weekly.summary.ReviewPicker;
import com.learnrun.feedback.weekly.summary.WeeklyGuide;
import com.learnrun.feedback.weekly.summary.WeeklyPick;
import com.learnrun.feedback.weekly.summary.WeeklyRun;
import com.learnrun.feedback.weekly.summary.WeeklySummary;
import com.learnrun.feedback.weekly.summary.WeeklySummaryCalculator;
import com.learnrun.run.JudgementStatus;
import com.learnrun.run.RecommendationKind;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.stage.RunKind;
import com.learnrun.support.TestObjectMapper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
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
 * T034(FR-022·FR-023, SC-003): 주간 입력 요약의 key 집합이 weekly-input-items-v1.json과 같고,
 * 날짜·요일·UUID·좌표·이메일·전화번호가 입력과 fake provider가 받은 prompt에 하나도 없다. 러닝별 줄은 14개까지이고 짚어보기 run은 반드시 들어간다.
 */
class WeeklyReportInputContractTest {
  private static final Map<String, Pattern> FORBIDDEN =
      Map.of(
          "좌표 쌍", Pattern.compile("-?\\d{1,3}\\.\\d{3,}\\s*,\\s*-?\\d{1,3}\\.\\d{3,}"),
          "이메일", Pattern.compile("@"),
          "전화번호", Pattern.compile("01[016789]-?\\d{3,4}-?\\d{4}"),
          "UUID",
              Pattern.compile(
                  "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"),
          "ISO 날짜", Pattern.compile("\\d{4}-\\d{2}-\\d{2}"),
          "요일", Pattern.compile("[월화수목금토일]요일"));
  // picks[].feedbackInput 안은 010 input-items-v1 계약이 따로 검사한다.
  private static final String FEEDBACK_INPUT = "picks[].feedbackInput";

  private final WeeklyReportInputAssembler assembler =
      new WeeklyReportInputAssembler(new FeedbackInputAssembler());
  private final WeeklySummaryCalculator calculator = new WeeklySummaryCalculator();
  private final ReviewPicker picker = new ReviewPicker();
  private final PromptTemplateRegistry registry =
      new PromptTemplateRegistry(
          new Binder(new MapConfigurationPropertySource(Map.of()))
              .bindOrCreate("learnrun.feedback", FeedbackProperties.class),
          new CoachRules(new DefaultResourceLoader(), "classpath:" + CoachRules.RESOURCE_PATH),
          TestObjectMapper.instance);

  @Test
  void 직렬화한_key_집합이_입력_항목_파일과_같다() {
    Set<String> items = new TreeSet<>(WeeklyInputItemsFile.load(TestObjectMapper.instance).keys());

    Set<String> keys = keys(TestObjectMapper.instance.valueToTree(fullInput()));

    assertEquals(items, keys);
  }

  @Test
  void 입력_항목_파일은_010과_같은_동의_문구_버전이고_항목마다_근거가_있다() {
    WeeklyInputItemsFile file = WeeklyInputItemsFile.load(TestObjectMapper.instance);

    assertEquals("1.1.0", file.consentTextVersion());
    assertEquals("weekly-input-items-v1", file.version());
    for (var basis : file.consentBasis().entrySet()) {
      assertTrue(
          basis.getValue().equals("NON_HEALTH") || basis.getValue().startsWith("input-items-v1"),
          basis.toString());
    }
  }

  @Test
  void 입력과_provider가_받은_prompt에_식별_위치_날짜_정보가_없다() throws Exception {
    FakeFeedbackProvider provider =
        new FakeFeedbackProvider(TestObjectMapper.instance, duration -> true, true);
    List<WeeklyReportInput> inputs = List.of(fullInput(), manyRunsInput());
    List<String> texts = new ArrayList<>();
    for (WeeklyReportInput input : inputs) {
      texts.add(TestObjectMapper.instance.writeValueAsString(input));
      provider.generate(
          new ProviderRequest(
              UUID.randomUUID(), 1, registry.renderWeekly(input), Duration.ofSeconds(1)));
    }
    for (RenderedPrompt prompt : provider.received()) {
      assertEquals(ResponseFormat.JSON_WEEKLY, prompt.responseFormat());
      assertEquals(PromptTemplateRegistry.WEEKLY_PROMPT_VERSION, prompt.promptVersion());
      assertEquals(3000, prompt.maxOutputTokens());
      texts.add(prompt.system());
      texts.add(prompt.user());
    }

    assertEquals(inputs.size(), provider.received().size());
    for (String text : texts) {
      for (var forbidden : FORBIDDEN.entrySet()) {
        assertFalse(
            forbidden.getValue().matcher(text).find(), forbidden.getKey() + "가 들어갔다: " + text);
      }
    }
  }

  @Test
  void run이_16개면_줄은_14개이고_짚어보기_run이_반드시_들어간다() {
    WeeklyReportInput input = manyRunsInput();

    assertEquals(14, input.runs().size());
    assertEquals(2, input.omittedRunCount());
    List<Integer> ordinals = input.runs().stream().map(WeeklyReportInput.RunLine::ordinal).toList();
    assertEquals(List.of(1, 2, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16), ordinals);
    assertEquals(
        List.of(1, 2), input.picks().stream().map(WeeklyReportInput.PickInput::ordinal).toList());
    assertEquals(16, input.summary().runCount());
  }

  @Test
  void 워치_없는_run은_심박이_null이고_인터벌_run은_페이스_흐름이_null이다() {
    List<WeeklyRun> runs =
        List.of(
            run().day(0).build(),
            run().day(2).heartRate(6.2, 60_000).build(),
            run().day(4).kind(RunKind.INTERVAL).ratio(0.75).build());

    WeeklyReportInput input = assemble(runs, null, List.of());

    WeeklyReportInput.RunLine phone = input.runs().get(0);
    WeeklyReportInput.RunLine watch = input.runs().get(1);
    WeeklyReportInput.RunLine interval = input.runs().get(2);
    assertNull(phone.heartRateDriftPercent());
    assertNull(phone.overloadMs());
    assertEquals(6.2, watch.heartRateDriftPercent());
    assertEquals(60_000L, watch.overloadMs());
    assertTrue(input.hasWatchRuns());
    assertNotNull(phone.gapPaceSecPerKm());
    assertNull(interval.gapPaceSecPerKm());
    assertNull(interval.inRangeTimeRatio());
    assertEquals(0.75, interval.intervalFastAverageRatio());
  }

  @Test
  void 워치를_찬_run이_없으면_hasWatchRuns가_false다() {
    WeeklyReportInput input = assemble(List.of(run().build()), null, List.of());

    assertFalse(input.hasWatchRuns());
  }

  // 모든 선택 값이 채워진 입력: 지지난주 있음, 피로 신호·체크인·워치 run, 짚어보기 두 개.
  private WeeklyReportInput fullInput() {
    List<WeeklyRun> runs =
        List.of(
            run().day(0).ratio(0.9).checkIn(true, 3, "KNEE").build(),
            run()
                .day(2)
                .status(JudgementStatus.FAILED)
                .ratio(0.5)
                .fatigue()
                .checkIn(false, 4)
                .build(),
            run().day(4).heartRate(6.2, 60_000).checkIn(false, 2).build());
    return assemble(runs, new WeeklyGuide(3, 2), List.of(run().day(-5).build()));
  }

  private WeeklyReportInput manyRunsInput() {
    List<WeeklyRun> runs = new ArrayList<>();
    runs.add(run().day(0).hour(6).ratio(0.99).build());
    runs.add(run().day(0).hour(8).status(JudgementStatus.FAILED).ratio(0.3).build());
    for (int i = 0; i < 14; i++) {
      runs.add(run().day(1 + i / 3).hour(6 + (i % 3) * 3).ratio(0.7).build());
    }
    return assemble(runs, new WeeklyGuide(5, 5), List.of());
  }

  private WeeklyReportInput assemble(
      List<WeeklyRun> runs, WeeklyGuide guide, List<WeeklyRun> previous) {
    WeeklySummary summary = calculator.calculate(runs, guide, previous);
    List<WeeklyPick> picks = picker.pick(runs);
    WeeklyReportInput.Plan plan =
        new WeeklyReportInput.Plan(
            7,
            false,
            3,
            List.of(RunKind.MAINTENANCE, RunKind.MAINTENANCE, RunKind.CHALLENGE),
            RecommendationKind.MAINTENANCE);
    return assembler.assemble(
        runs, summary, picks, new WeeklyReportInputAssembler.Context(plan, "PAST", 14, Map.of()));
  }

  // 객체는 점으로, 객체 배열은 []로 이은 leaf 경로.
  private static Set<String> keys(JsonNode node) {
    Set<String> keys = new TreeSet<>();
    collect("", node, keys);
    return keys;
  }

  private static void collect(String path, JsonNode node, Set<String> keys) {
    if (path.equals(FEEDBACK_INPUT)) {
      keys.add(path);
      return;
    }
    if (node.isObject()) {
      Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
      while (fields.hasNext()) {
        Map.Entry<String, JsonNode> field = fields.next();
        collect(
            path.isEmpty() ? field.getKey() : path + "." + field.getKey(), field.getValue(), keys);
      }
    } else if (node.isArray() && node.size() > 0 && node.get(0).isObject()) {
      node.forEach(element -> collect(path + "[]", element, keys));
    } else {
      keys.add(path);
    }
  }
}
