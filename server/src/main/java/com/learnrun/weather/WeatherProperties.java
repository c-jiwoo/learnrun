package com.learnrun.weather;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 바람 예보 설정(research §3).
 *
 * @param provider {@code kma}면 기상청 초단기예보를, {@code fake}면 고정 표본을 쓴다. kma인데 서비스 키가 비어 있으면 가짜 값을 내보내지
 *     않고 모든 요청을 503으로 응답한다. 개발 서버는 서비스 키만 넣으면 기상청을 쓴다.
 * @param attribution 응답 {@code attribution}. 날씨 칸에 작게 표시하는 출처 문구다.
 * @param cacheTtl 격자·발표 시각별 서버 캐시 유지 시간. 초단기예보는 매시 발표되므로 최대 65분이다.
 * @param kma 기상청 연결 값. 서비스 키는 환경 변수로만 받는다.
 */
@ConfigurationProperties("learnrun.weather")
public record WeatherProperties(
    @DefaultValue("KMA") Provider provider,
    @DefaultValue("기상청") String attribution,
    @DefaultValue("65m") Duration cacheTtl,
    @DefaultValue Kma kma) {
  public WeatherProperties {
    if (cacheTtl == null
        || cacheTtl.isNegative()
        || cacheTtl.compareTo(Duration.ofMinutes(65)) > 0) {
      throw new IllegalArgumentException("learnrun.weather.cache-ttl must be between 0 and 65m");
    }
  }

  public enum Provider {
    FAKE,
    KMA
  }

  /**
   * @param baseUrl 단기예보 조회서비스 주소. {@code /getUltraSrtFcst}를 붙여 부른다.
   * @param serviceKey 공공데이터포털 일반 인증키(Decoding). 비어 있으면 KMA를 쓰지 않는다.
   * @param connectTimeout 연결 대기 시간(research §10 서버→기상청 3초).
   * @param readTimeout 응답 대기 시간(research §10 서버→기상청 3초).
   */
  public record Kma(
      @DefaultValue("https://apis.data.go.kr/1360000/VilageFcstInfoService_2.0") String baseUrl,
      @DefaultValue("") String serviceKey,
      @DefaultValue("3s") Duration connectTimeout,
      @DefaultValue("3s") Duration readTimeout) {}
}
