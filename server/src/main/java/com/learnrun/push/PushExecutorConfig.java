package com.learnrun.push;

import java.util.concurrent.Executor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * FCM 전송을 호출한 쓰레드와 떼어 놓는 executor. FCM 재시도 대기로 호출한 쪽이 늦어지지 않게 한다. 테스트는 {@code
 * learnrun.push.executor.sync=true}로 같은 쓰레드에서 돌려 결과를 바로 본다.
 */
@Configuration
@EnableAsync
public class PushExecutorConfig {
  public static final String EXECUTOR = "pushExecutor";

  @Bean(EXECUTOR)
  public Executor pushExecutor(@Value("${learnrun.push.executor.sync:false}") boolean sync) {
    if (sync) {
      return new SyncTaskExecutor();
    }
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setThreadNamePrefix("push-");
    executor.setCorePoolSize(2);
    executor.setMaxPoolSize(4);
    // 넘치면 그 알림은 버린다. push는 best-effort다.
    executor.setQueueCapacity(500);
    executor.initialize();
    return executor;
  }
}
