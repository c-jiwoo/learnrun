package com.learnrun.friends;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code learnrun.friends.*} 설정(application.yml). 숫자는 spec·research의 초안 값이며 설정으로만 바꾼다. 값이 범위를 벗어나면
 * 바인딩 때 실패해 서버가 뜨지 않는다.
 *
 * @param friendLimit 사용자당 친구 수 상한(spec FR-006). 보낸·받은 요청은 세지 않는다(research R7).
 * @param requestExpiry 응답 없는 요청과 거절된 요청이 보낸 사람에게 "요청 보냄"으로 보이는 기간(spec FR-008).
 * @param minMoving 친구 러닝 알림 대상이 되는 최소 이동 시간(spec FR-014).
 * @param lateWindow 달리기 종료 뒤 서버 반영까지 알림을 보내는 기한(spec FR-015).
 * @param requestRate 사용자당 친구 요청 생성 한도(research R12).
 * @param codeMissRate 사용자당 없는 코드 조회 한도(research R12).
 * @param shareBaseUrl 공유 링크 앞부분. 코드를 바로 붙인다(research R5). 운영 도메인이 정해지면 바꾼다.
 * @param expiryJob 끝난 요청 행 정리 job(data-model 3절).
 */
@ConfigurationProperties("learnrun.friends")
public record FriendsProperties(
    @DefaultValue("50") int friendLimit,
    @DefaultValue("30d") Duration requestExpiry,
    @DefaultValue("5m") Duration minMoving,
    @DefaultValue("6h") Duration lateWindow,
    @DefaultValue RequestRate requestRate,
    @DefaultValue CodeMissRate codeMissRate,
    @DefaultValue("https://k15e104.p.ssafy.io/f/") String shareBaseUrl,
    @DefaultValue ExpiryJob expiryJob,
    @DefaultValue Push push) {

  public FriendsProperties {
    between(friendLimit, 1, Integer.MAX_VALUE, "friend-limit");
    positive(requestExpiry, "request-expiry");
    positive(minMoving, "min-moving");
    positive(lateWindow, "late-window");
    if (!(shareBaseUrl.startsWith("https://") || shareBaseUrl.startsWith("http://"))
        || !shareBaseUrl.endsWith("/")) {
      throw new IllegalArgumentException(
          "learnrun.friends.share-base-url은 http(s)://로 시작하고 /로 끝나야 한다: " + shareBaseUrl);
    }
  }

  /** 코드를 붙인 공유 링크. 코드는 이미 정규화된 대문자 8자라고 본다. */
  public String shareUrl(String code) {
    return shareBaseUrl + code;
  }

  /** 기간({@code window}) 안에 허용하는 건수({@code limit}). */
  public interface Rate {
    int limit();

    Duration window();
  }

  /** 친구 요청 생성 한도. 요청마다 상대에게 push가 가므로 남발을 막는다. */
  public record RequestRate(@DefaultValue("20") int limit, @DefaultValue("24h") Duration window)
      implements Rate {
    public RequestRate {
      between(limit, 1, Integer.MAX_VALUE, "request-rate.limit");
      positive(window, "request-rate.window");
    }
  }

  /** 없는 코드 조회 한도. 남의 코드를 추측해 찾는 것을 막는다. */
  public record CodeMissRate(@DefaultValue("10") int limit, @DefaultValue("1h") Duration window)
      implements Rate {
    public CodeMissRate {
      between(limit, 1, Integer.MAX_VALUE, "code-miss-rate.limit");
      positive(window, "code-miss-rate.window");
    }
  }

  /**
   * @param cron 실행 주기(Spring cron, UTC). 하루 한 번이 기본이다.
   * @param retention 만료·취소·거절된 요청 행을 만료 시각 뒤 얼마나 남길지.
   */
  public record ExpiryJob(
      @DefaultValue("0 0 4 * * *") String cron, @DefaultValue("30d") Duration retention) {
    public ExpiryJob {
      if (cron.isBlank()) {
        throw new IllegalArgumentException("learnrun.friends.expiry-job.cron이 비어 있다");
      }
      positive(retention, "expiry-job.retention");
    }
  }

  /** 친구 push를 보내는 방식. */
  public enum PushProvider {
    // 보내지 않고 같은 data를 로그·메모리에만 남긴다(LoggingFriendPushPublisher).
    LOG,
    // Firebase Admin SDK HTTP v1로 보낸다. service account가 없으면 기동 때 경고하고 LOG로 돈다.
    FCM
  }

  /**
   * @param provider {@code log} 또는 {@code fcm}
   * @param credentials Firebase service account JSON 파일 경로 또는 JSON을 base64로 인코딩한 값. 환경 변수 {@code
   *     LEARNRUN_FRIENDS_FCM_CREDENTIALS}로만 넣고 레포·로그에 남기지 않는다.
   */
  public record Push(
      @DefaultValue("log") PushProvider provider, @DefaultValue("") String credentials) {
    /** fcm을 골랐고 service account 값이 있다. */
    public boolean fcmReady() {
      return provider == PushProvider.FCM && !credentials.isBlank();
    }

    @Override
    public String toString() {
      return "Push[provider="
          + provider
          + ", credentials="
          + (credentials.isBlank() ? "" : "***")
          + "]";
    }
  }

  private static void positive(Duration value, String key) {
    if (value.isZero() || value.isNegative()) {
      throw new IllegalArgumentException("learnrun.friends." + key + "는 0보다 커야 한다: " + value);
    }
  }

  private static void between(int value, int min, int max, String key) {
    if (value < min || value > max) {
      throw new IllegalArgumentException(
          "learnrun.friends." + key + "는 " + min + " 이상 " + max + " 이하여야 한다: " + value);
    }
  }
}
