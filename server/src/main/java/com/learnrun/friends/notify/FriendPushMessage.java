package com.learnrun.friends.notify;

import com.learnrun.friends.push.PushMessage;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.lang.Nullable;

/**
 * 받는 사람 한 명에게 보내는 014 data message(contracts/fcm-messages.md). 문구는 보내지 않고 {@code phraseKey}만 보내며,
 * 앱이 001 코치 규칙을 통과한 원형에 닉네임·분을 채운다(research R3·R13).
 *
 * <p>data에 넣는 값은 {@link #data(Instant)}가 만드는 key뿐이다. 거리·페이스·위치·userId·runId·peerId는 넣지 않는다(spec
 * FR-012, FR-023). 닉네임과 분은 알림 본문 자체라 012 규칙의 예외로 넣는다.
 *
 * @param recipientId 받는 사용자. FCM token을 찾는 데만 쓰고 data에 넣지 않는다.
 * @param accountHint 받는 사람 계정의 대조 값(001 계약 1.1.0). 앱이 로그인 계정과 다르면 버린다.
 * @param minutes {@link Type#FRIEND_RUN_FINISHED}일 때만 있다.
 */
public record FriendPushMessage(
    UUID recipientId,
    String accountHint,
    Type type,
    String phraseKey,
    String nickname,
    @Nullable Integer minutes,
    String collapseKey,
    Duration ttl)
    implements PushMessage {

  /** payload 계약 major 버전(012 공통 규칙). */
  public static final String SCHEMA = "1";

  public static final String RUN_FINISHED_TODAY = "friend.run_finished.today";
  public static final String RUN_FINISHED = "friend.run_finished";
  public static final String REQUEST_RECEIVED = "friend.request_received";
  public static final String REQUEST_ACCEPTED = "friend.request_accepted";

  public enum Type {
    FRIEND_RUN_FINISHED,
    FRIEND_REQUEST_RECEIVED,
    FRIEND_REQUEST_ACCEPTED
  }

  /** 모두 사용자에게 보이는 알림이라 high priority다(fcm-messages.md "012와 다른 점"). */
  @Override
  public String priority() {
    return "high";
  }

  /** 친구가 달리기를 끝냈다. ttl 6시간은 지난 "오늘" 알림이 다음 날 뜨지 않게 하는 값이다. */
  public static FriendPushMessage runFinished(
      UUID recipientId,
      String accountHint,
      UUID runnerId,
      String runnerNickname,
      int minutes,
      boolean today) {
    return new FriendPushMessage(
        recipientId,
        accountHint,
        Type.FRIEND_RUN_FINISHED,
        today ? RUN_FINISHED_TODAY : RUN_FINISHED,
        runnerNickname,
        minutes,
        "friend_run_" + shortHash(runnerId),
        Duration.ofHours(6));
  }

  /** 친구 요청을 받았다. */
  public static FriendPushMessage requestReceived(
      UUID recipientId, String accountHint, String requesterNickname) {
    return new FriendPushMessage(
        recipientId,
        accountHint,
        Type.FRIEND_REQUEST_RECEIVED,
        REQUEST_RECEIVED,
        requesterNickname,
        null,
        "friend_request",
        Duration.ofDays(1));
  }

  /** 내가 보낸 요청이 수락됐다. */
  public static FriendPushMessage requestAccepted(
      UUID recipientId, String accountHint, String accepterNickname) {
    return new FriendPushMessage(
        recipientId,
        accountHint,
        Type.FRIEND_REQUEST_ACCEPTED,
        REQUEST_ACCEPTED,
        accepterNickname,
        null,
        "friend_accepted",
        Duration.ofDays(1));
  }

  /** FCM {@code data} 문자열 map. 이 key 말고는 넣지 않는다. */
  @Override
  public Map<String, String> data(Instant sentAt) {
    Map<String, String> data = new LinkedHashMap<>();
    data.put("schema", SCHEMA);
    data.put("type", type.name());
    data.put("sentAt", sentAt.toString());
    data.put("accountHint", accountHint);
    data.put("phraseKey", phraseKey);
    data.put("nickname", nickname);
    if (minutes != null) {
      data.put("minutes", minutes.toString());
    }
    return data;
  }

  /** 로그용. 닉네임·accountHint·받는 사람 id 원문을 남기지 않는다. */
  @Override
  public String toString() {
    return "FriendPushMessage[type="
        + type
        + ", phraseKey="
        + phraseKey
        + ", recipient="
        + shortHash(recipientId)
        + ", collapseKey="
        + collapseKey
        + "]";
  }

  /** userId 원문 대신 쓰는 SHA-256 앞 12자(fcm-messages.md collapse key). */
  public static String shortHash(UUID id) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256")
              .digest(id.toString().getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest).substring(0, 12);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
