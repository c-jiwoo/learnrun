package com.learnrun.friends.notify;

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
 * 친구 push 구현 선택(T061). {@code learnrun.friends.push.provider=fcm}이고 service account가 있으면 FCM으로 보내고,
 * 그 밖에는 보내지 않고 로그로 남긴다. fcm인데 service account가 없으면 기동 때 경고한다(Firebase 프로젝트 발급 주체는 research R3 확인
 * 필요).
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
      FcmSender sender =
          new FcmSender(
              devices,
              FirebaseFcmTransport.create(push.credentials()),
              clock,
              FcmSender.Sleeper.REAL);
      return new FcmFriendPushPublisher(sender, executor);
    }
    if (push.provider() == PushProvider.FCM) {
      log.warn(
          "learnrun.friends.push.provider=fcm인데 LEARNRUN_FRIENDS_FCM_CREDENTIALS가 비어 있어 로그로만 남긴다");
    }
    return new LoggingFriendPushPublisher(clock);
  }
}
