package com.learnrun.feedback;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code learnrun.feedback.*} 설정(application.yml). 시간·횟수는 spec·research의 초안 값이며 설정으로만 바꾼다(research
 * R14).
 *
 * @param provider fake | gms. gms는 {@link Gms#configured()}일 때만 켜진다.
 * @param displayDeadline 서버 생성 지연 기준. 보조 지표 displayOnResult에만 쓴다. 결과 화면 표시 한도는 앱이 센다.
 * @param maxAttempts 외부 호출 시도 수(재시도 1회면 2)
 */
@ConfigurationProperties("learnrun.feedback")
public record FeedbackProperties(
    @DefaultValue("fake") String provider,
    @DefaultValue("8s") Duration displayDeadline,
    @DefaultValue("2") int maxAttempts,
    @DefaultValue Worker worker,
    @DefaultValue Retention retention,
    @DefaultValue Fake fake,
    @DefaultValue Gms gms) {

  public record Worker(
      @DefaultValue("60s") Duration lease,
      @DefaultValue("1s") Duration pollInterval,
      @DefaultValue("2") int concurrency) {}

  /**
   * @param period 입력 요약·응답 원문 보관 기간. 동의 철회 정리는 이 기간과 관계없다.
   * @param cron 정리 실행 주기(Spring cron). 철회 후 24시간 안을 지키도록 매시 실행이 기본이다.
   */
  public record Retention(
      @DefaultValue("90d") Duration period, @DefaultValue("0 0 * * * *") String cron) {}

  /**
   * @param script 수동 검증용 응답 script(YAML 목록) 경로. 비우면 기본 OK 응답.
   */
  public record Fake(@DefaultValue("") String script) {}

  /**
   * GMS 연결 값. 모델·endpoint·인증·rate limit은 확인 필요(research R10)라 비어 있는 것이 기본이다. apiKey는 환경 변수로만 받고 로그에
   * 남기지 않는다.
   */
  public record Gms(
      @DefaultValue("") String baseUrl,
      @DefaultValue("") String model,
      @DefaultValue("") String apiKey,
      @DefaultValue("20s") Duration timeout,
      @DefaultValue("2") int concurrency,
      @DefaultValue("1") int requestsPerSecond) {

    /** endpoint·모델·credential이 모두 있을 때만 GMS를 켤 수 있다. */
    public boolean configured() {
      return !baseUrl.isBlank() && !model.isBlank() && !apiKey.isBlank();
    }

    @Override
    public String toString() {
      return "Gms[baseUrl="
          + baseUrl
          + ", model="
          + model
          + ", apiKey=***, timeout="
          + timeout
          + "]";
    }
  }
}
