package com.learnrun.feedback.prompt;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.application.FeedbackRequestEntity;
import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.feedback.input.InputItemsFile;
import com.learnrun.feedback.port.RenderedPrompt;
import com.learnrun.feedback.port.ResponseFormat;
import com.learnrun.feedback.validation.ValidatorVersion;
import com.learnrun.shared.coach.CoachRules;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 활성 프롬프트 템플릿({@code feedback/prompts/{promptVersion}/system.txt·user.txt})으로 provider에 넘길 prompt를
 * 만든다(research R5). 템플릿이 없으면 기동 때 실패한다. 요청마다 남길 판정 기준 버전(FR-021)도 여기서 묶는다.
 */
@Component
public class PromptTemplateRegistry {
  private static final String COACH_NAME = "{{coachName}}";
  private static final String INPUT = "{{input}}";

  /**
   * feedback-v1 문장형의 GMS {@code max_output_tokens}(추론 토큰 포함). 010 adapter 고정값을 옮겼다(018 research
   * R10).
   */
  static final int SENTENCES_MAX_OUTPUT_TOKENS = 1000;

  /** report-v1 세 칸의 GMS {@code max_output_tokens}(018 contracts/feedback-provider.md 1.1.0). */
  static final int SECTIONS_MAX_OUTPUT_TOKENS = 1000;

  /**
   * report-v3의 GMS {@code max_output_tokens}(018 T121). 결과 수준 안내 이유까지 쓰면 추론 토큰이 500~770개라 1000이면 가끔
   * 응답이 끊겨 비었다. 실측에서 1600이면 끊기지 않았다.
   */
  static final int LEVEL_SECTIONS_MAX_OUTPUT_TOKENS = 1600;

  /**
   * 템플릿 버전마다 정한 응답 모양과 출력 토큰 한도(018 research R1). 목록에 없는 버전은 템플릿 파일이 없을 때처럼 기동 때 실패한다. 새 템플릿을 더하면
   * 여기에 형식을 등록한다.
   */
  private static final Map<String, Shape> SHAPES =
      Map.of(
          "feedback-v1",
          new Shape(ResponseFormat.JSON_SENTENCES, SENTENCES_MAX_OUTPUT_TOKENS),
          "report-v1",
          new Shape(ResponseFormat.JSON_SECTIONS, SECTIONS_MAX_OUTPUT_TOKENS),
          "report-v2",
          new Shape(ResponseFormat.JSON_SECTIONS, SECTIONS_MAX_OUTPUT_TOKENS),
          "report-v3",
          new Shape(ResponseFormat.JSON_SECTIONS, LEVEL_SECTIONS_MAX_OUTPUT_TOKENS),
          // report-v4(018 T123): report-v3에서 지시 4만 바꿔, 목표를 못 채운 실패 러닝은 고칠 점이 NONE이어도 못 채운 사실을 쓴다.
          "report-v4",
          new Shape(ResponseFormat.JSON_SECTIONS, LEVEL_SECTIONS_MAX_OUTPUT_TOKENS),
          // report-v5(018 T130): report-v4에 첫 측정 배치 요약 지시를 더했다.
          "report-v5",
          new Shape(ResponseFormat.JSON_SECTIONS, LEVEL_SECTIONS_MAX_OUTPUT_TOKENS));

  private final ObjectMapper objectMapper;
  private final String promptVersion;
  private final String system;
  private final String user;
  private final Shape shape;
  private final FeedbackRequestEntity.Versions versions;

  public PromptTemplateRegistry(
      FeedbackProperties properties, CoachRules coachRules, ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
    this.promptVersion = properties.promptVersion();
    this.system =
        read(promptVersion, "system.txt")
            .replace(COACH_NAME, coachRules.getCharacter().displayName());
    this.user = read(promptVersion, "user.txt");
    this.shape = SHAPES.get(promptVersion);
    if (shape == null) {
      throw new IllegalStateException("프롬프트 템플릿 " + promptVersion + "의 응답 형식이 등록되지 않았다");
    }
    if (!user.contains(INPUT)) {
      throw new IllegalStateException(promptVersion + "/user.txt에 " + INPUT + " 자리가 없다");
    }
    this.versions =
        new FeedbackRequestEntity.Versions(
            promptVersion,
            InputItemsFile.load(objectMapper).version(),
            ValidatorVersion.CURRENT,
            coachRules.getVersion());
    this.weekly = WeeklyTemplate.load(coachRules.getCharacter().displayName());
  }

  /** 입력 요약을 user 템플릿에 넣는다. provider는 이 결과만 받는다. */
  public RenderedPrompt render(FeedbackInput input) {
    String json;
    try {
      json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(input);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("입력 요약을 직렬화하지 못했다", e);
    }
    return new RenderedPrompt(
        promptVersion, system, user.replace(INPUT, json), shape.format(), shape.maxOutputTokens());
  }

  /** 활성 템플릿이 추천 이유(018 US7)를 함께 받는지. report-v2부터다. */
  public boolean asksRecommendationReason() {
    return REASON_VERSIONS.contains(promptVersion);
  }

  /** 활성 템플릿이 결과 수준 안내 이유(018 T119)까지 받는지. report-v3부터다. */
  public boolean explainsLevelGuidance() {
    return LEVEL_VERSIONS.contains(promptVersion);
  }

  private static final java.util.Set<String> REASON_VERSIONS =
      java.util.Set.of("report-v2", "report-v3", "report-v4", "report-v5");

  private static final java.util.Set<String> LEVEL_VERSIONS =
      java.util.Set.of("report-v3", "report-v4", "report-v5");

  private static final java.util.Set<String> PLACEMENT_VERSIONS = java.util.Set.of("report-v5");

  /** 활성 템플릿이 첫 측정 배치 요약(018 US8)을 쓰는지. report-v5부터다. */
  public boolean explainsPlacement() {
    return PLACEMENT_VERSIONS.contains(promptVersion);
  }

  /** 활성 템플릿이 요구하는 응답 모양. worker가 이 값으로 검사를 고른다. */
  public ResponseFormat responseFormat() {
    return shape.format();
  }

  /** 지금 활성인 판정 기준 버전. 요청 행을 만들 때 그대로 남긴다. */
  public FeedbackRequestEntity.Versions versions() {
    return versions;
  }

  private record Shape(ResponseFormat format, int maxOutputTokens) {}

  private static String read(String version, String file) {
    String path = "/feedback/prompts/" + version + "/" + file;
    try (InputStream in = PromptTemplateRegistry.class.getResourceAsStream(path)) {
      if (in == null) {
        throw new IllegalStateException("프롬프트 템플릿이 없다: " + path);
      }
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(path + "를 읽지 못했다", e);
    }
  }

  // ---- 018 주간 리포트 weekly-v1(contracts/feedback-provider.md). 러닝 리포트 활성 버전 설정과 관계없이 이 버전 하나를 쓴다.

  /** 주간 리포트 템플릿 버전. */
  public static final String WEEKLY_PROMPT_VERSION = "weekly-v1";

  /** weekly-v1의 GMS {@code max_output_tokens}(추론 토큰 포함, 018 research R10 초안). */
  static final int WEEKLY_MAX_OUTPUT_TOKENS = 3000;

  private final WeeklyTemplate weekly;

  /** 주간 입력 요약을 weekly-v1 user 템플릿에 넣는다. 응답은 {@link ResponseFormat#JSON_WEEKLY}다. */
  public RenderedPrompt renderWeekly(Object weeklyInput) {
    String json;
    try {
      json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(weeklyInput);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("주간 입력 요약을 직렬화하지 못했다", e);
    }
    return new RenderedPrompt(
        WEEKLY_PROMPT_VERSION,
        weekly.system(),
        weekly.user().replace(INPUT, json),
        ResponseFormat.JSON_WEEKLY,
        WEEKLY_MAX_OUTPUT_TOKENS);
  }

  private record WeeklyTemplate(String system, String user) {
    static WeeklyTemplate load(String coachName) {
      String user = read(WEEKLY_PROMPT_VERSION, "user.txt");
      if (!user.contains(INPUT)) {
        throw new IllegalStateException(WEEKLY_PROMPT_VERSION + "/user.txt에 " + INPUT + " 자리가 없다");
      }
      return new WeeklyTemplate(
          read(WEEKLY_PROMPT_VERSION, "system.txt").replace(COACH_NAME, coachName), user);
    }
  }
}
