package com.learnrun.push;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.firebase.messaging.MessagingErrorCode;
import com.learnrun.feedback.weekly.notify.WeeklyReportPushMessage;
import com.learnrun.push.FcmTransport.FcmError;
import com.learnrun.push.FcmTransport.FcmRequest;
import com.learnrun.push.FcmTransport.FcmSendException;
import com.learnrun.push.PushDeviceService.PushDevice;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * FCM 전송 규칙. data-only·high·ttl·collapse, 받는 사람 기기마다 한 번, 무효 token 행 삭제, 일시 오류 최대 3회 backoff, 그 밖은
 * 로그만, 로그에 token·닉네임 없음. 018 T066: 주간 리포트 알림도 {@link PushMessage}로 같은 규칙을 탄다.
 */
@ExtendWith(OutputCaptureExtension.class)
class FcmSenderTest {
  private static final Instant NOW = Instant.parse("2026-10-27T09:00:00Z");
  private final UUID recipient = UUID.randomUUID();
  private final PushDevice phone =
      new PushDevice(recipient, UUID.randomUUID(), "token-phone-secret");
  private final PushDevice tablet =
      new PushDevice(recipient, UUID.randomUUID(), "token-tablet-secret");
  private final PushDeviceService devices = mock(PushDeviceService.class);
  private final FakeTransport transport = new FakeTransport();
  private final List<Duration> sleeps = new ArrayList<>();
  private final FcmSender sender =
      new FcmSender(devices, transport, Clock.fixed(NOW, ZoneOffset.UTC), sleeps::add);
  private final PushMessage message = new HighPriorityMessage(recipient);
  private final WeeklyReportPushMessage weekly =
      new WeeklyReportPushMessage(recipient, "9c1e0b7a42d3f6e8", LocalDate.parse("2026-11-02"));

  @Test
  void 기기마다_data_only_high_ttl_collapse로_한_번씩_보낸다() {
    when(devices.devicesOf(recipient)).thenReturn(List.of(phone, tablet));

    sender.send(message);

    assertEquals(
        List.of("token-phone-secret", "token-tablet-secret"),
        transport.sent.stream().map(FcmRequest::token).toList());
    FcmRequest request = transport.sent.getFirst();
    assertEquals(message.data(NOW), request.data());
    assertEquals("high", request.priority());
    assertEquals(Duration.ofHours(6), request.ttl());
    assertEquals(message.collapseKey(), request.collapseKey());
    assertEquals(List.of(), sleeps);
  }

  @Test
  void 무효_token이면_그_기기_행을_지우고_다시_보내지_않는다() {
    when(devices.devicesOf(recipient)).thenReturn(List.of(phone, tablet));
    transport.fail(FcmError.UNREGISTERED);
    transport.fail(FcmError.INVALID_ARGUMENT);

    sender.send(message);

    verify(devices).forget(phone);
    verify(devices).forget(tablet);
    assertEquals(2, transport.sent.size());
  }

  @Test
  void 일시_오류는_지수_backoff로_최대_3회_다시_보낸다() {
    when(devices.devicesOf(recipient)).thenReturn(List.of(phone));
    transport.fail(FcmError.UNAVAILABLE);
    transport.fail(FcmError.INTERNAL);
    transport.fail(FcmError.UNAVAILABLE);
    transport.fail(FcmError.UNAVAILABLE);

    sender.send(message);

    assertEquals(4, transport.sent.size());
    assertEquals(
        List.of(Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(4)), sleeps);
    verify(devices, never()).forget(any());
  }

  @Test
  void 일시_오류_뒤_성공하면_멈춘다() {
    when(devices.devicesOf(recipient)).thenReturn(List.of(phone));
    transport.fail(FcmError.UNAVAILABLE);

    sender.send(message);

    assertEquals(2, transport.sent.size());
    assertEquals(List.of(Duration.ofSeconds(1)), sleeps);
  }

  @Test
  void 그_밖의_오류는_로그만_남기고_로그에_token_닉네임이_없다(CapturedOutput output) {
    when(devices.devicesOf(recipient)).thenReturn(List.of(phone));
    transport.fail(FcmError.QUOTA_EXCEEDED);

    sender.send(message);

    assertEquals(1, transport.sent.size());
    verify(devices, never()).forget(any());
    assertTrue(output.getAll().contains("QUOTA_EXCEEDED"));
    assertFalse(output.getAll().contains("token-phone-secret"));
    assertFalse(output.getAll().contains("민지"));
    assertFalse(output.getAll().contains("9c1e0b7a42d3f6e8"));
  }

  @Test
  void 주간_리포트_알림도_기기마다_같은_규칙으로_보낸다() {
    when(devices.devicesOf(recipient)).thenReturn(List.of(phone, tablet));

    sender.send(weekly);

    assertEquals(
        List.of("token-phone-secret", "token-tablet-secret"),
        transport.sent.stream().map(FcmRequest::token).toList());
    FcmRequest request = transport.sent.getFirst();
    assertEquals(weekly.data(NOW), request.data());
    assertEquals("WEEKLY_REPORT_READY", request.data().get("type"));
    assertEquals("high", request.priority());
    assertEquals(Duration.ofHours(12), request.ttl());
    assertEquals("weekly_report", request.collapseKey());
  }

  @Test
  void 주간_리포트_알림도_무효_token은_지우고_일시_오류는_다시_보낸다(CapturedOutput output) {
    when(devices.devicesOf(recipient)).thenReturn(List.of(phone, tablet));
    transport.fail(FcmError.UNREGISTERED);
    transport.fail(FcmError.UNAVAILABLE);

    sender.send(weekly);

    verify(devices).forget(phone);
    verify(devices, never()).forget(tablet);
    assertEquals(3, transport.sent.size());
    assertEquals(List.of(Duration.ofSeconds(1)), sleeps);
    assertFalse(output.getAll().contains("token-tablet-secret"));
    assertFalse(output.getAll().contains("9c1e0b7a42d3f6e8"));
    assertFalse(output.getAll().contains(recipient.toString()));
  }

  @Test
  void Firebase_오류_code를_전송_규칙_값으로_옮긴다() {
    assertEquals(FcmError.UNREGISTERED, FirebaseFcmTransport.map(MessagingErrorCode.UNREGISTERED));
    assertEquals(FcmError.INTERNAL, FirebaseFcmTransport.map(MessagingErrorCode.INTERNAL));
    assertEquals(
        FcmError.OTHER, FirebaseFcmTransport.map(MessagingErrorCode.THIRD_PARTY_AUTH_ERROR));
    assertEquals(FcmError.OTHER, FirebaseFcmTransport.map(null));
  }

  private static class FakeTransport implements FcmTransport {
    final List<FcmRequest> sent = new ArrayList<>();
    private final Deque<FcmError> failures = new ArrayDeque<>();

    void fail(FcmError error) {
      failures.add(error);
    }

    @Override
    public void send(FcmRequest request) throws FcmSendException {
      sent.add(request);
      FcmError error = failures.poll();
      if (error != null) {
        throw new FcmSendException(error, null);
      }
    }
  }

  /** 닉네임·accountHint가 data에만 있고 로그 문자열에는 없는 high 메시지. */
  private record HighPriorityMessage(UUID recipientId) implements PushMessage {
    @Override
    public Map<String, String> data(Instant sentAt) {
      return Map.of(
          "type",
          "TEST",
          "nickname",
          "민지",
          "accountHint",
          "9c1e0b7a42d3f6e8",
          "sentAt",
          sentAt.toString());
    }

    @Override
    public String priority() {
      return "high";
    }

    @Override
    public Duration ttl() {
      return Duration.ofHours(6);
    }

    @Override
    public String collapseKey() {
      return "test_collapse";
    }

    @Override
    public String toString() {
      return "HighPriorityMessage";
    }
  }
}
