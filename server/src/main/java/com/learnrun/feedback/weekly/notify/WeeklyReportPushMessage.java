package com.learnrun.feedback.weekly.notify;

import com.learnrun.friends.notify.FriendPushMessage;
import com.learnrun.friends.push.PushMessage;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 주간 리포트 알림 {@code WEEKLY_REPORT_READY} data message(018 contracts/android-interfaces.md "푸시"). 문구는
 * 앱이 {@code phraseKey}로 고른다. 수치 요약·통증·심박·피로 같은 건강 정보와 숫자는 넣지 않고 소속 주만 보낸다(FR-031).
 *
 * @param recipientId 받는 사용자. FCM token을 찾는 데만 쓰고 data에 넣지 않는다.
 * @param accountHint 받는 계정 대조 값(014와 같음). 앱이 로그인 계정과 다르면 버린다.
 * @param weekStart 소속 주 월요일. 앱이 이 주의 상세를 연다.
 */
public record WeeklyReportPushMessage(UUID recipientId, String accountHint, LocalDate weekStart)
    implements PushMessage {
  /** payload 계약 major 버전(012 공통 규칙). */
  public static final String SCHEMA = "1";

  public static final String TYPE = "WEEKLY_REPORT_READY";
  public static final String PHRASE_KEY = "weekly_report.ready";
  public static final String COLLAPSE_KEY = "weekly_report";

  /** 그날 마지막 발송 시각(21:00) 뒤에 뜨지 않게 12시간이다. */
  public static final Duration TTL = Duration.ofHours(12);

  @Override
  public Map<String, String> data(Instant sentAt) {
    Map<String, String> data = new LinkedHashMap<>();
    data.put("schema", SCHEMA);
    data.put("type", TYPE);
    data.put("sentAt", sentAt.toString());
    data.put("accountHint", accountHint);
    data.put("phraseKey", PHRASE_KEY);
    data.put("weekStart", weekStart.toString());
    return data;
  }

  /** 사용자에게 보이는 알림이라 high다. */
  @Override
  public String priority() {
    return "high";
  }

  @Override
  public Duration ttl() {
    return TTL;
  }

  @Override
  public String collapseKey() {
    return COLLAPSE_KEY;
  }

  /** 로그용. accountHint·받는 사람 id 원문을 남기지 않는다. */
  @Override
  public String toString() {
    return "WeeklyReportPushMessage[weekStart="
        + weekStart
        + ", recipient="
        + FriendPushMessage.shortHash(recipientId)
        + "]";
  }
}
