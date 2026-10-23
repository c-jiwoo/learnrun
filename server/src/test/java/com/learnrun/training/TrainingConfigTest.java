package com.learnrun.training;

import static org.assertj.core.api.Assertions.assertThat;

import com.learnrun.profile.SchedulingConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

class TrainingConfigTest {

  @Test
  void trainingCoexistsWithExistingScheduling() {
    new ApplicationContextRunner()
        .withUserConfiguration(TrainingConfig.class, SchedulingConfig.class, ProbeConfig.class)
        .run(
            context -> {
              assertThat(context).hasNotFailed();
              assertThat(context).hasSingleBean(TrainingConfig.class);
              assertThat(context).hasSingleBean(ScheduledAnnotationBeanPostProcessor.class);

              var processor = context.getBean(ScheduledAnnotationBeanPostProcessor.class);
              var tasks = processor.getScheduledTasks();
              assertThat(tasks).hasSize(1);

              var probe = context.getBean(ScheduledProbe.class);
              assertThat(probe.invocations).isZero();
              tasks.iterator().next().getTask().getRunnable().run();
              assertThat(probe.invocations).isEqualTo(1);
            });
  }

  @Configuration(proxyBeanMethods = false)
  static class ProbeConfig {
    @Bean
    ScheduledProbe scheduledProbe() {
      return new ScheduledProbe();
    }
  }

  static class ScheduledProbe {
    private int invocations;

    @Scheduled(initialDelay = 3_600_000, fixedDelay = 3_600_000)
    public void run() {
      invocations++;
    }
  }
}
