package com.learnrun.friends.notify;

import com.learnrun.feedback.weekly.notify.FcmWeeklyReportPushPublisher;
import com.learnrun.feedback.weekly.notify.LoggingWeeklyReportPushPublisher;
import com.learnrun.feedback.weekly.notify.WeeklyReportPushPublisher;
import com.learnrun.friends.FriendsProperties;
import com.learnrun.friends.FriendsProperties.PushProvider;
import com.learnrun.friends.push.FcmFriendPushPublisher;
import com.learnrun.friends.push.FcmSender;
import com.learnrun.friends.push.FirebaseFcmTransport;
import com.learnrun.friends.push.PushDeviceService;
import java.time.Clock;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * push 구현 선택(T061). {@code learnrun.friends.push.provider=fcm}이고 service account가 있으면 FCM으로 보내고, 그
 * 밖에는 보내지 않고 로그로 남긴다. fcm인데 service account가 없으면 기동 때 경고한다(Firebase 프로젝트 발급 주체는 research R3 확인 필요).
 * 018 주간 리포트 알림도 같은 조건·credential로 고른다(018 research R12).
 */
@Slf4j
@Configuration
public class FriendPushConfig {
  @Bean
  public FriendPushPublisher friendPushPublisher(
      FriendsProperties properties,
      Clock clock,
      PushDeviceService devices,
      @Qualifier(FriendPushExecutorConfig.EXECUTOR) Executor executor) {
    FriendsProperties.Push push = properties.push();
    if (push.fcmReady()) {
      log.info("friend push provider=fcm");
      return new FcmFriendPushPublisher(fcmSender(push, devices, clock), executor);
    }
    if (push.provider() == PushProvider.FCM) {
      log.warn(
          "learnrun.friends.push.provider=fcm인데 LEARNRUN_FRIENDS_FCM_CREDENTIALS가 비어 있어 로그로만 남긴다");
    }
    return new LoggingFriendPushPublisher(clock);
  }

  @Bean
  public WeeklyReportPushPublisher weeklyReportPushPublisher(
      FriendsProperties properties,
      Clock clock,
      PushDeviceService devices,
      @Qualifier(FriendPushExecutorConfig.EXECUTOR) Executor executor) {
    FriendsProperties.Push push = properties.push();
    if (push.fcmReady()) {
      log.info("weekly report push provider=fcm");
      return new FcmWeeklyReportPushPublisher(fcmSender(push, devices, clock), executor);
    }
    return new LoggingWeeklyReportPushPublisher(clock);
  }

  // FirebaseFcmTransport.create는 같은 이름의 FirebaseApp을 다시 쓰므로 두 번 불러도 앱은 하나다.
  private static FcmSender fcmSender(
      FriendsProperties.Push push, PushDeviceService devices, Clock clock) {
    return new FcmSender(
        devices, FirebaseFcmTransport.create(push.credentials()), clock, FcmSender.Sleeper.REAL);
  }
}
