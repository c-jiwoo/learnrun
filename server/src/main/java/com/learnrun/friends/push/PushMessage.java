package com.learnrun.friends.push;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * {@link FcmSender}가 보내는 data message 하나(018 research R12). 014 친구 알림과 018 주간 리포트 알림이 같은 token
 * 관리·무효 token 삭제·재시도를 쓰도록 둘이 이 interface를 구현한다. {@link #toString()}은 로그에 그대로 남으므로 token·닉네임·
 * accountHint·userId 원문을 넣지 않는다.
 */
public interface PushMessage {
  /** 받는 사용자. FCM token을 찾는 데만 쓰고 data에 넣지 않는다. */
  UUID recipientId();

  /** FCM {@code data} 문자열 map. */
  Map<String, String> data(Instant sentAt);

  /** FCM Android priority({@code high}·{@code normal}). */
  String priority();

  Duration ttl();

  String collapseKey();
}
