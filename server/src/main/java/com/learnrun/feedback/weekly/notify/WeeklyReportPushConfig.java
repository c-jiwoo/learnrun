package com.learnrun.feedback.weekly.notify;

import com.learnrun.push.FcmSender;
import com.learnrun.push.FirebaseFcmTransport;
import com.learnrun.push.PushDeviceService;
import com.learnrun.push.PushExecutorConfig;
import com.learnrun.push.PushProperties;
import java.time.Clock;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 주간 리포트 알림 구현 선택(research R12). {@code learnrun.push.provider=fcm}이고 service account가 있으면 FCM으로
 * 보내고, 그 밖에는 보내지 않고 로그로 남긴다. fcm인데 service account가 없으면 기동 때 경고한다.
 */
@Slf4j
@Configuration
public class WeeklyReportPushConfig {
  @Bean
  public WeeklyReportPushPublisher weeklyReportPushPublisher(
      PushProperties push,
      Clock clock,
      PushDeviceService devices,
      @Qualifier(PushExecutorConfig.EXECUTOR) Executor executor) {
    if (push.fcmReady()) {
      log.info("weekly report push provider=fcm");
      return new FcmWeeklyReportPushPublisher(
          new FcmSender(
              devices,
              FirebaseFcmTransport.create(push.credentials()),
              clock,
              FcmSender.Sleeper.REAL),
          executor);
    }
    if (push.provider() == PushProperties.Provider.FCM) {
      log.warn("learnrun.push.provider=fcm인데 FCM credential이 비어 있어 로그로만 남긴다");
    }
    return new LoggingWeeklyReportPushPublisher(clock);
  }
}
