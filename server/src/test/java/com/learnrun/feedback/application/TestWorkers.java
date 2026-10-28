package com.learnrun.feedback.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.input.FeedbackInputAssembler;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.feedback.validation.FeedbackOutputValidator;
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
        context.getBean(PromptTemplateRegistry.class),
        provider,
        context.getBean(FeedbackOutputValidator.class),
        context.getBean(ObjectMapper.class),
        clock);
  }

  public static void close(FeedbackWorker worker) {
    worker.shutdown();
  }
}
