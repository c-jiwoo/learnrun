package com.learnrun.friends.notify;

import java.util.concurrent.Executor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * 친구 러닝 알림 판정·전송을 동기화 응답과 떼어 놓는 executor(research R1). 친구 50명에게 보내는 동안 {@code runs:sync} 응답이 기다리지
 * 않게 한다. 테스트는 {@code learnrun.friends.push-executor.sync=true}로 같은 쓰레드에서 돌려 결과를 바로 본다.
 */
@Configuration
@EnableAsync
public class FriendPushExecutorConfig {
  public static final String EXECUTOR = "friendPushExecutor";

  @Bean(EXECUTOR)
  public Executor friendPushExecutor(
      @Value("${learnrun.friends.push-executor.sync:false}") boolean sync) {
    if (sync) {
      return new SyncTaskExecutor();
    }
    ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
    executor.setThreadNamePrefix("friend-push-");
    executor.setCorePoolSize(2);
    executor.setMaxPoolSize(4);
    // 넘치면 그 알림은 버린다. push는 best-effort이고 sync 응답을 막지 않는 것이 우선이다.
    executor.setQueueCapacity(500);
    executor.initialize();
    return executor;
  }
}
