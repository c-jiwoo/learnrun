package com.learnrun.feedback.prompt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.input.FeedbackInputAssembler;
import com.learnrun.feedback.port.RenderedPrompt;
import com.learnrun.feedback.port.ResponseFormat;
import com.learnrun.run.RunSamples;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.support.TestObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.core.io.DefaultResourceLoader;

class PromptTemplateRegistryTest {
  private final CoachRules coachRules =
      new CoachRules(new DefaultResourceLoader(), "classpath:" + CoachRules.RESOURCE_PATH);

  @Test
  void 입력_요약을_user_템플릿에_넣고_코치_이름을_system에_넣는다() {
    PromptTemplateRegistry registry = registry(Map.of());

    RenderedPrompt prompt =
        registry.render(
            new FeedbackInputAssembler()
                .assemble(
                    RunSamples.start(),
                    RunSamples.tracking(),
                    RunSamples.report(),
                    new FeedbackInputAssembler.Extras(12, "CURRENT")));

    assertEquals("feedback-v1", prompt.promptVersion());
    assertEquals(ResponseFormat.JSON_SENTENCES, prompt.responseFormat());
    assertEquals(1000, prompt.maxOutputTokens());
    assertTrue(prompt.system().contains(coachRules.getCharacter().displayName()));
    assertFalse(prompt.system().contains("{{"));
    assertFalse(prompt.user().contains("{{"));
    assertTrue(prompt.user().contains("\"stageRunOrdinal\" : 12"));
  }

  @Test
  void report_v1은_세_칸_형식과_출력_토큰_1000을_쓴다() {
    PromptTemplateRegistry registry =
        registry(Map.of("learnrun.feedback.prompt-version", "report-v1"));

    RenderedPrompt prompt =
        registry.render(
            new FeedbackInputAssembler()
                .assemble(
                    RunSamples.start(),
                    RunSamples.tracking(),
                    RunSamples.report(),
                    new FeedbackInputAssembler.Extras(12, "CURRENT")));

    assertEquals("report-v1", prompt.promptVersion());
    assertEquals(ResponseFormat.JSON_SECTIONS, prompt.responseFormat());
    assertEquals(ResponseFormat.JSON_SECTIONS, registry.responseFormat());
    assertEquals(1000, prompt.maxOutputTokens());
    assertTrue(prompt.system().contains("\"sections\""));
    assertFalse(prompt.system().contains("{{"));
    assertEquals("report-v1", registry.versions().prompt());
  }

  @Test
  void report_v3은_결과_수준_안내_이유를_받고_출력_토큰_1600을_쓴다() {
    PromptTemplateRegistry registry =
        registry(Map.of("learnrun.feedback.prompt-version", "report-v3"));

    RenderedPrompt prompt =
        registry.render(
            new FeedbackInputAssembler()
                .assemble(
                    RunSamples.start(),
                    RunSamples.tracking(),
                    RunSamples.report(),
                    new FeedbackInputAssembler.Extras(12, "CURRENT")));

    assertEquals("report-v3", prompt.promptVersion());
    assertEquals(ResponseFormat.JSON_SECTIONS, prompt.responseFormat());
    assertEquals(1600, prompt.maxOutputTokens());
    assertTrue(prompt.system().contains("levelGuidance"));
    assertTrue(prompt.user().contains("\"levelGuidance\""));
    assertTrue(registry.asksRecommendationReason());
    assertTrue(registry.explainsLevelGuidance());
  }

  @Test
  void report_v4는_v3에_실패_러닝의_아쉬운_점_지시만_바꾼다() {
    PromptTemplateRegistry v3 = registry(Map.of("learnrun.feedback.prompt-version", "report-v3"));
    PromptTemplateRegistry v4 = registry(Map.of("learnrun.feedback.prompt-version", "report-v4"));
    var input =
        new FeedbackInputAssembler()
            .assemble(
                RunSamples.start(),
                RunSamples.tracking(),
                RunSamples.report(),
                new FeedbackInputAssembler.Extras(12, "CURRENT"));

    RenderedPrompt prompt = v4.render(input);
    RenderedPrompt before = v3.render(input);

    assertEquals("report-v4", prompt.promptVersion());
    assertEquals(ResponseFormat.JSON_SECTIONS, prompt.responseFormat());
    assertEquals(1600, prompt.maxOutputTokens());
    assertTrue(v4.asksRecommendationReason());
    assertTrue(v4.explainsLevelGuidance());
    assertEquals(before.user(), prompt.user());
    assertTrue(prompt.system().contains("passed가 false면 목표를 채우지 못한 사실"));
    // 지시 4 줄만 다르다.
    var v3Lines = before.system().lines().toList();
    var v4Lines = prompt.system().lines().toList();
    assertEquals(v3Lines.size(), v4Lines.size());
    long changed =
        java.util.stream.IntStream.range(0, v3Lines.size())
            .filter(i -> !v3Lines.get(i).equals(v4Lines.get(i)))
            .count();
    assertEquals(1, changed);
  }

  @Test
  void 요청에_남길_판정_기준_버전을_묶는다() {
    var versions = registry(Map.of()).versions();

    assertEquals("feedback-v1", versions.prompt());
    assertEquals("input-items-v4", versions.inputItems());
    assertEquals("validator-v7", versions.validator());
    assertEquals(coachRules.getVersion(), versions.coachRules());
  }

  @Test
  void 없는_프롬프트_버전이면_만들지_않는다() {
    assertThrows(
        IllegalStateException.class,
        () -> registry(Map.of("learnrun.feedback.prompt-version", "feedback-v999")));
  }

  @Test
  void 템플릿은_있어도_응답_형식이_등록되지_않은_버전이면_만들지_않는다() {
    // 테스트 resources의 feedback-test-v2는 system.txt·user.txt가 있지만 형식 목록에 없다.
    IllegalStateException error =
        assertThrows(
            IllegalStateException.class,
            () -> registry(Map.of("learnrun.feedback.prompt-version", "feedback-test-v2")));
    assertTrue(error.getMessage().contains("feedback-test-v2"));
  }

  private PromptTemplateRegistry registry(Map<String, String> values) {
    FeedbackProperties properties =
        new Binder(new MapConfigurationPropertySource(values))
            .bindOrCreate("learnrun.feedback", FeedbackProperties.class);
    return new PromptTemplateRegistry(properties, coachRules, TestObjectMapper.instance);
  }
}
