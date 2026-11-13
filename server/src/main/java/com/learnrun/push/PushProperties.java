package com.learnrun.push;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code learnrun.push.*} 설정. 018 주간 리포트 알림을 FCM으로 보낼지 정한다. 환경 변수는 {@code
 * LEARNRUN_PUSH_PROVIDER}·{@code LEARNRUN_PUSH_FCM_CREDENTIALS}이고, 운영 env 호환을 위해 예전 이름 {@code
 * LEARNRUN_FRIENDS_PUSH_PROVIDER}·{@code LEARNRUN_FRIENDS_FCM_CREDENTIALS}도 읽는다(application.yml).
 *
 * @param provider {@code log} 또는 {@code fcm}
 * @param credentials Firebase service account JSON 파일 경로 또는 JSON을 base64로 인코딩한 값. 환경 변수로만 넣고 레포·로그에
 *     남기지 않는다.
 */
@ConfigurationProperties("learnrun.push")
public record PushProperties(
    @DefaultValue("log") Provider provider, @DefaultValue("") String credentials) {

  /** push를 보내는 방식. */
  public enum Provider {
    // 보내지 않고 같은 data를 로그·메모리에만 남긴다.
    LOG,
    // Firebase Admin SDK HTTP v1로 보낸다. service account가 없으면 기동 때 경고하고 LOG로 돈다.
    FCM
  }

  /** fcm을 골랐고 service account 값이 있다. */
  public boolean fcmReady() {
    return provider == Provider.FCM && !credentials.isBlank();
  }

  @Override
  public String toString() {
    return "PushProperties[provider="
        + provider
        + ", credentials="
        + (credentials.isBlank() ? "" : "***")
        + "]";
  }
}
