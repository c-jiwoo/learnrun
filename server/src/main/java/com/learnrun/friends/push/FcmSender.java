package com.learnrun.friends.push;

import com.learnrun.friends.notify.FriendPushMessage;
import com.learnrun.friends.push.FcmTransport.FcmError;
import com.learnrun.friends.push.FcmTransport.FcmRequest;
import com.learnrun.friends.push.FcmTransport.FcmSendException;
import com.learnrun.friends.push.PushDeviceService.PushDevice;
import java.time.Clock;
import java.time.Duration;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;

/**
 * 받는 사람의 기기마다 FCM data message를 한 번씩 보낸다(T073, contracts/fcm-messages.md "전송 규칙"). token이
 * 무효면({@code UNREGISTERED}·{@code INVALID_ARGUMENT}) 그 기기 행을 지우고, 일시 오류({@code UNAVAILABLE}·{@code
 * INTERNAL})는 지수 backoff로 최대 3회 다시 보낸다. 그 밖의 오류는 로그만 남긴다. 로그에는 token·닉네임·accountHint 원문이 없다.
 */
@Slf4j
public class FcmSender {
  static final int MAX_RETRIES = 3;
  static final Duration FIRST_BACKOFF = Duration.ofSeconds(1);

  private static final Set<FcmError> DROP_DEVICE =
      Set.of(FcmError.UNREGISTERED, FcmError.INVALID_ARGUMENT);
  private static final Set<FcmError> RETRY = Set.of(FcmError.UNAVAILABLE, FcmError.INTERNAL);

  /** backoff 대기. 테스트는 기다리지 않고 기록만 한다. */
  public interface Sleeper {
    void sleep(Duration duration) throws InterruptedException;

    Sleeper REAL = duration -> Thread.sleep(duration.toMillis());
  }

  private final PushDeviceService devices;
  private final FcmTransport transport;
  private final Clock clock;
  private final Sleeper sleeper;

  public FcmSender(
      PushDeviceService devices, FcmTransport transport, Clock clock, Sleeper sleeper) {
    this.devices = devices;
    this.transport = transport;
    this.clock = clock;
    this.sleeper = sleeper;
  }

  public void send(FriendPushMessage message) {
    for (PushDevice device : devices.devicesOf(message.recipientId())) {
      FcmRequest request =
          new FcmRequest(
              device.fcmToken(),
              message.data(clock.instant()),
              message.priority(),
              message.ttl(),
              message.collapseKey());
      sendToDevice(device, request, message);
    }
  }

  private void sendToDevice(PushDevice device, FcmRequest request, FriendPushMessage message) {
    Duration backoff = FIRST_BACKOFF;
    for (int attempt = 0; ; attempt++) {
      try {
        long started = System.nanoTime();
        transport.send(request);
        // SC-002 측정(T068): FCM 응답까지 걸린 시간. 판정 지연(lagMs)은 FriendRunNotifier가 남긴다.
        log.info(
            "friend push sent {} attempt={} fcmMs={}",
            message,
            attempt + 1,
            (System.nanoTime() - started) / 1_000_000);
        return;
      } catch (FcmSendException e) {
        FcmError error = e.error();
        if (DROP_DEVICE.contains(error)) {
          devices.forget(device);
          log.info("friend push token dropped {} error={}", message, error);
          return;
        }
        if (!RETRY.contains(error) || attempt >= MAX_RETRIES) {
          log.warn("friend push failed {} error={} attempt={}", message, error, attempt + 1);
          return;
        }
        try {
          sleeper.sleep(backoff);
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          return;
        }
        backoff = backoff.multipliedBy(2);
      }
    }
  }
}
