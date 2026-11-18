package com.learnrun.feedback;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code learnrun.feedback.*} 설정(application.yml). 시간·횟수는 spec·research의 초안 값이며 설정으로만 바꾼다(research
 * R14). 값이 범위를 벗어나면 바인딩 때 실패해 서버가 뜨지 않는다.
 *
 * @param provider fake | gms. gms는 {@link Gms#configured()}일 때만 켜진다.
 * @param promptVersion 활성 프롬프트 템플릿({@code feedback/prompts/{버전}/}). 요청마다 이 값을 남긴다(research R5).
 * @param displayDeadline 서버 생성 지연 기준. 보조 지표 displayOnResult에만 쓴다. 결과 화면 표시 한도는 앱이 센다.
 * @param maxAttempts 외부 호출 시도 수(재시도 1회면 2). V24 {@code attempts} 범위에 맞춰 1~2다.
 * @param report 018 세 칸 러닝 리포트 설정.
 */
@ConfigurationProperties("learnrun.feedback")
public record FeedbackProperties(
    @DefaultValue("fake") Provider provider,
    @DefaultValue("feedback-v1") String promptVersion,
    @DefaultValue("15s") Duration displayDeadline,
    @DefaultValue("2") int maxAttempts,
    @DefaultValue Worker worker,
    @DefaultValue Retention retention,
    @DefaultValue Fake fake,
    @DefaultValue Gms gms,
    @DefaultValue Report report) {

  public FeedbackProperties {
    positive(displayDeadline, "display-deadline");
    if (promptVersion.isBlank()) {
      throw new IllegalArgumentException("learnrun.feedback.prompt-version이 비어 있다");
    }
    between(maxAttempts, 1, 2, "max-attempts");
  }

  /** 설정 값 fake·gms. 대소문자는 가리지 않는다. 목록 밖 값은 바인딩 때 실패한다. */
  public enum Provider {
    FAKE,
    GMS
  }

  /**
   * @param enabled 끄면 worker가 스스로 돌지 않는다. 테스트는 끄고 {@code runOnce}를 직접 부른다.
   */
  public record Worker(
      @DefaultValue("true") boolean enabled,
      @DefaultValue("60s") Duration lease,
      @DefaultValue("1s") Duration pollInterval,
      @DefaultValue("2") int concurrency) {
    public Worker {
      positive(lease, "worker.lease");
      positive(pollInterval, "worker.poll-interval");
      between(concurrency, 1, Integer.MAX_VALUE, "worker.concurrency");
    }
  }

  /**
   * @param period 입력 요약·응답 원문 보관 기간. 동의 철회 정리는 이 기간과 관계없다.
   * @param cron 정리 실행 주기(Spring cron). 철회 후 24시간 안을 지키도록 매시 실행이 기본이다.
   */
  public record Retention(
      @DefaultValue("90d") Duration period, @DefaultValue("0 0 * * * *") String cron) {
    public Retention {
      positive(period, "retention.period");
      if (cron.isBlank()) {
        throw new IllegalArgumentException("learnrun.feedback.retention.cron이 비어 있다");
      }
    }
  }

  /**
   * @param script 수동 검증용 응답 script(YAML 목록) 경로. 비우면 기본 OK 응답.
   * @param recordPrompts 받은 prompt를 메모리에 남길지. 입력 요약이 들어 있으므로 테스트에서만 켠다.
   */
  public record Fake(
      @DefaultValue("") String script, @DefaultValue("false") boolean recordPrompts) {}

  /**
   * 018 세 칸 러닝 리포트(specs/018-ai-report research R2·R14).
   *
   * @param maxSectionLength 칸당 최대 길이(code point). 지연이 길면 60으로 줄인다(research R14).
   */
  public record Report(@DefaultValue("90") int maxSectionLength) {
    public Report {
      between(maxSectionLength, 1, Integer.MAX_VALUE, "report.max-section-length");
    }
  }

  /**
   * GMS 연결 값. baseUrl은 전체 POST endpoint이고 기본값은 GMS의 OpenAI Responses API 주소다(research R10). model은
   * 서버 환경 변수로 정하므로 비어 있는 것이 기본이다. apiKey는 환경 변수로만 받고 로그에 남기지 않는다.
   *
   * @param reasoningEffort 비어 있지 않으면 요청에 {@code reasoning.effort}로 넣는다(018 research R14, 예: low).
   *     기본은 비워 모델 기본값을 쓴다.
   */
  public record Gms(
      @DefaultValue("https://gms.ssafy.io/gmsapi/api.openai.com/v1/responses") String baseUrl,
      @DefaultValue("") String model,
      @DefaultValue("") String apiKey,
      @DefaultValue("20s") Duration timeout,
      @DefaultValue("2") int concurrency,
      @DefaultValue("1") int requestsPerSecond,
      @DefaultValue("") String reasoningEffort) {

    public Gms {
      reasoningEffort = reasoningEffort.strip();
      positive(timeout, "gms.timeout");
      between(concurrency, 1, Integer.MAX_VALUE, "gms.concurrency");
      between(requestsPerSecond, 1, Integer.MAX_VALUE, "gms.requests-per-second");
    }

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
          + ", reasoningEffort="
          + reasoningEffort
          + "]";
    }
  }

  private static void positive(Duration value, String key) {
    if (value.isZero() || value.isNegative()) {
      throw new IllegalArgumentException("learnrun.feedback." + key + "는 0보다 커야 한다: " + value);
    }
  }

  private static void between(int value, int min, int max, String key) {
    if (value < min || value > max) {
      throw new IllegalArgumentException(
          "learnrun.feedback." + key + "는 " + min + " 이상 " + max + " 이하여야 한다: " + value);
    }
  }
}
