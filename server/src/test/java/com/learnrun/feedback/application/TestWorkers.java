package com.learnrun.feedback.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.input.FeedbackInputAssembler;
import com.learnrun.feedback.input.LevelGuidanceReader;
import com.learnrun.feedback.input.PlacementReader;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.feedback.validation.RecommendationReasonValidator;
import com.learnrun.feedback.validation.ReportOutputValidator;
import com.learnrun.run.RunEntityRepository;
import java.time.Clock;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * provider와 시계만 바꾼 worker. 나머지는 context bean을 그대로 쓴다. 다 쓰면 {@link FeedbackWorker#shutdown()}을 부른다.
 */
public final class TestWorkers {
  private TestWorkers() {}

  public static FeedbackWorker create(
      ApplicationContext context, FeedbackProvider provider, Clock clock) {
    return create(context, provider, clock, context.getBean(PromptTemplateRegistry.class));
  }

  /** 활성 템플릿까지 바꾼 worker. 배포 뒤 활성 템플릿이 바뀐 상황을 만든다(018 T017). */
  public static FeedbackWorker create(
      ApplicationContext context,
      FeedbackProvider provider,
      Clock clock,
      PromptTemplateRegistry prompts) {
    return create(context, provider, clock, prompts, context.getBean(LevelGuidanceReader.class));
  }

  /** 결과 수준 안내 근거까지 바꾼 worker. 사다리를 저장하지 않고 report-v3 안내 이유를 본다(018 T119). */
  public static FeedbackWorker create(
      ApplicationContext context,
      FeedbackProvider provider,
      Clock clock,
      PromptTemplateRegistry prompts,
      LevelGuidanceReader levelGuidance) {
    return new FeedbackWorker(
        context.getBean(FeedbackProperties.class),
        context.getBean(JdbcTemplate.class),
        context.getBean(TransactionTemplate.class),
        context.getBean(RunEntityRepository.class),
        context.getBean(FeedbackRequestRepository.class),
        context.getBean(FeedbackResultWriter.class),
        context.getBean(ConsentGate.class),
        context.getBean(FeedbackSettingsService.class),
        context.getBean(InputItemsPendingConsentGuard.class),
        context.getBean(InputItemsVersionGuard.class),
        context.getBean(FeedbackInputAssembler.class),
        levelGuidance,
        context.getBean(PlacementReader.class),
        prompts,
        provider,
        context.getBean(ReportOutputValidator.class),
        context.getBean(RecommendationReasonValidator.class),
        context.getBean(ObjectMapper.class),
        clock);
  }

  public static void close(FeedbackWorker worker) {
    worker.shutdown();
  }
}
